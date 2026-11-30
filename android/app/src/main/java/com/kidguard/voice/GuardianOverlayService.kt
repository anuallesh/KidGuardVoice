package com.kidguard.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

class GuardianOverlayService : Service(), SessionController.Listener {

    companion object {
        const val CHANNEL_ID = "kidguard_timer_channel"
        const val NOTIF_ID = 1001
        const val ACTION_START = "com.kidguard.voice.ACTION_START_SESSION"
        const val ACTION_STOP = "com.kidguard.voice.ACTION_STOP_SERVICE"

        private const val UTTERANCE_LISTEN_AFTER = "kg_overlay_listen_after"
        private const val UTTERANCE_INFO = "kg_overlay_info"

        private const val VOICE_ANSWER_TIMEOUT_MS = 10_000L
        private const val MAX_FAST_RETRIES = 3
        private const val WAITING_REPEAT_INTERVAL_MS = 60_000L

        @Volatile
        var isServiceRunning = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, GuardianOverlayService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GuardianOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private enum class OverlayPinMode {
        NONE,
        UNLOCK_STOP,
        MIC_FALLBACK_AUTH
    }

    private data class EchoAction(
        val intent: IntentType,
        val number: Int?
    )

    private val handler = Handler(Looper.getMainLooper())
    private var lastTickMs = 0L
    private var isTicking = false

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeakAfterInit: Pair<String, Boolean>? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private val pcmCaptureStream = ByteArrayOutputStream()
    private var isOverlayListening = false
    private var approvalVoiceStarted = false
    private var voiceRetryCount = 0
    private var waitingForParentMode = false
    private var transientErrorCount = 0
    private var pendingEchoAction: EchoAction? = null

    private var pinMode = OverlayPinMode.NONE
    private var micFallbackPinUnlocked = false

    private val listenTimeoutRunnable = Runnable {
        if (!isApprovalPhase(SessionController.state.phase) || pinMode == OverlayPinMode.UNLOCK_STOP) {
            return@Runnable
        }
        cancelOverlaySpeechRecognizer()
        isOverlayListening = false
        handleUnansweredAttempt(PinSecurity.load(this))
    }

    private val waitingRepeatRunnable = Runnable {
        val phase = SessionController.state.phase
        if (!isApprovalPhase(phase) || pinMode == OverlayPinMode.UNLOCK_STOP) return@Runnable
        val prefs = PinSecurity.load(this)
        if (canUseSpeechRecognition()) {
            speakPrompt(currentApprovalPrompt(prefs, includeChildLine = false), prefs, listenAfter = true)
        }
        scheduleWaitingRepeat()
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isTicking) return
            val now = System.currentTimeMillis()
            val dt = ((now - lastTickMs).coerceIn(20L, 500L)) / 1000.0
            lastTickMs = now

            val prefs = PinSecurity.load(this@GuardianOverlayService)
            val events = SessionController.tick(dt, prefs.demoSpeed)
            handleBackgroundEvents(events, prefs)

            val st = SessionController.state
            if ((st.phase == SessionPhase.IDLE || st.phase == SessionPhase.STOPPED) && !st.isReversingBlur) {
                exitApprovalVoiceMode()
                removeOverlay()
                isTicking = false
                isServiceRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }

            handler.postDelayed(this, 100L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == UTTERANCE_LISTEN_AFTER) {
                            handler.post { onTtsPromptCompleted() }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == UTTERANCE_LISTEN_AFTER) {
                            handler.post { onTtsPromptCompleted() }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == UTTERANCE_LISTEN_AFTER) {
                            handler.post { onTtsPromptCompleted() }
                        }
                    }
                })
                pendingSpeakAfterInit?.let { (txt, listenAfter) ->
                    pendingSpeakAfterInit = null
                    speakPrompt(txt, PinSecurity.load(this), listenAfter)
                }
            }
        }
        SessionController.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            exitApprovalVoiceMode()
            removeOverlay()
            isTicking = false
            isServiceRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startServiceForeground(buildNotification(SessionController.state))
        if (!isTicking) {
            isTicking = true
            isServiceRunning = true
            lastTickMs = System.currentTimeMillis()
            handler.post(tickRunnable)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isTicking = false
        isServiceRunning = false
        handler.removeCallbacks(tickRunnable)
        exitApprovalVoiceMode()
        SessionController.removeListener(this)
        removeOverlay()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onSessionUpdated(state: SessionState, events: List<SessionEvent>) {
        if (isTicking) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(state))
        }
        if (!isApprovalPhase(state.phase)) {
            exitApprovalVoiceMode()
        }
        updateSystemOverlay(state)
    }

    private fun startServiceForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (hasMicPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIF_ID, notification, fgsType)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun hasMicPermission(): Boolean = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun canUseSpeechRecognition(): Boolean =
        hasMicPermission() && SpeechRecognizer.isRecognitionAvailable(this)

    private fun isApprovalPhase(phase: SessionPhase): Boolean =
        phase == SessionPhase.BLURRING ||
            phase == SessionPhase.AWAITING_FIRST_APPROVAL ||
            phase == SessionPhase.AWAITING_EXTENSION_DURATION ||
            phase == SessionPhase.AWAITING_FULL_APPROVAL

    private fun currentApprovalPrompt(prefs: AppPrefsData, includeChildLine: Boolean): String {
        val b = I18nStrings.bundle(prefs.effectiveLang)
        val st = SessionController.state
        val question = when {
            st.phase == SessionPhase.AWAITING_EXTENSION_DURATION -> b.askContinueMinutesVoice
            st.extensionsUsed == 0 -> b.firstApprovalPrompt
            else -> b.secondApprovalPrompt
        }
        return if (includeChildLine) "${b.gentleChildBlurLine} $question" else question
    }

    private fun handleBackgroundEvents(events: List<SessionEvent>, prefs: AppPrefsData) {
        if (events.isEmpty()) return
        val b = I18nStrings.bundle(prefs.effectiveLang)
        for (ev in events) {
            when (ev) {
                SessionEvent.TIMER_EXPIRED_BLUR_START -> {
                    beginApprovalVoiceFlow(prefs)
                }
                SessionEvent.BREAK_ENDED -> {
                    exitApprovalVoiceMode()
                    if (prefs.autoRestartAfterBreak) {
                        SessionController.startSession(prefs.timerMinutes, prefs.maxExtensions)
                    } else {
                        speakPrompt(b.breakEndedPrompt, prefs, listenAfter = false)
                    }
                }
                else -> Unit
            }
        }
    }

    private fun beginApprovalVoiceFlow(prefs: AppPrefsData) {
        approvalVoiceStarted = true
        voiceRetryCount = 0
        transientErrorCount = 0
        waitingForParentMode = false
        pendingEchoAction = null
        micFallbackPinUnlocked = false
        handler.removeCallbacks(listenTimeoutRunnable)
        handler.removeCallbacks(waitingRepeatRunnable)

        val speechOk = canUseSpeechRecognition()
        pinMode = if (speechOk) OverlayPinMode.NONE else OverlayPinMode.MIC_FALLBACK_AUTH

        val prompt = currentApprovalPrompt(prefs, includeChildLine = true)
        speakPrompt(prompt, prefs, listenAfter = speechOk)
        updateSystemOverlay(SessionController.state)
    }

    private fun onTtsPromptCompleted() {
        val st = SessionController.state
        if (!isApprovalPhase(st.phase) || pinMode != OverlayPinMode.NONE) return
        if (!canUseSpeechRecognition()) {
            pinMode = OverlayPinMode.MIC_FALLBACK_AUTH
            updateSystemOverlay(st)
            return
        }
        startApprovalListening()
    }

    private fun startApprovalListening() {
        if (!isApprovalPhase(SessionController.state.phase) || pinMode != OverlayPinMode.NONE) return
        if (!canUseSpeechRecognition()) {
            pinMode = OverlayPinMode.MIC_FALLBACK_AUTH
            updateSystemOverlay(SessionController.state)
            return
        }

        cancelOverlaySpeechRecognizer()
        pcmCaptureStream.reset()

        val prefs = PinSecurity.load(this)
        val listenLang = if (prefs.langMode == I18nStrings.LANG_AUTO) {
            prefs.effectiveLang
        } else {
            prefs.langMode
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)?.apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit

                override fun onBufferReceived(buffer: ByteArray?) {
                    if (buffer != null && pcmCaptureStream.size() < 65536) {
                        pcmCaptureStream.write(buffer)
                    }
                }

                override fun onEndOfSpeech() {
                    isOverlayListening = false
                    updateSystemOverlay(SessionController.state)
                }

                override fun onError(error: Int) {
                    handler.removeCallbacks(listenTimeoutRunnable)
                    isOverlayListening = false
                    cancelOverlaySpeechRecognizer()

                    if (!isApprovalPhase(SessionController.state.phase) || pinMode != OverlayPinMode.NONE) {
                        return
                    }

                    when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_AUDIO -> {
                            transientErrorCount += 1
                            if (transientErrorCount <= 3) {
                                handler.postDelayed({ startApprovalListening() }, 400L)
                            } else {
                                transientErrorCount = 0
                                handleUnansweredAttempt(PinSecurity.load(this@GuardianOverlayService))
                            }
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            pinMode = OverlayPinMode.MIC_FALLBACK_AUTH
                            updateSystemOverlay(SessionController.state)
                        }
                        else -> {
                            // ERROR_NO_MATCH, ERROR_SPEECH_TIMEOUT, network/transient -> count retry
                            handleUnansweredAttempt(PinSecurity.load(this@GuardianOverlayService))
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    handler.removeCallbacks(listenTimeoutRunnable)
                    isOverlayListening = false
                    transientErrorCount = 0

                    val capturedPcm = pcmCaptureStream.toByteArray()
                    cancelOverlaySpeechRecognizer()

                    if (!isApprovalPhase(SessionController.state.phase) || pinMode != OverlayPinMode.NONE) {
                        return
                    }

                    val currentPrefs = PinSecurity.load(this@GuardianOverlayService)
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    val topTranscript = matches?.firstOrNull()?.trim().orEmpty()
                    val rawConfidence = if (scores != null && scores.isNotEmpty() && scores[0] >= 0f) scores[0] else 0.85f
                    val confidence = if (currentPrefs.simulateNoise) 0.4f else rawConfidence

                    handleOverlayVoiceResult(topTranscript, confidence, capturedPcm, currentPrefs)
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }

        val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, listenLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }

        try {
            isOverlayListening = true
            updateSystemOverlay(SessionController.state)
            handler.removeCallbacks(listenTimeoutRunnable)
            handler.postDelayed(listenTimeoutRunnable, VOICE_ANSWER_TIMEOUT_MS)
            speechRecognizer?.startListening(recIntent)
        } catch (_: Exception) {
            isOverlayListening = false
            handler.removeCallbacks(listenTimeoutRunnable)
            cancelOverlaySpeechRecognizer()
            handleUnansweredAttempt(prefs)
        }
    }

    private fun handleUnansweredAttempt(prefs: AppPrefsData) {
        if (!isApprovalPhase(SessionController.state.phase) || pinMode != OverlayPinMode.NONE) return
        if (waitingForParentMode) {
            // In 60s waiting mode, keep waiting silently until next 60s scheduled repeat
            updateSystemOverlay(SessionController.state)
            return
        }

        voiceRetryCount += 1
        if (voiceRetryCount <= MAX_FAST_RETRIES) {
            speakPrompt(currentApprovalPrompt(prefs, includeChildLine = false), prefs, listenAfter = true)
            updateSystemOverlay(SessionController.state)
        } else {
            waitingForParentMode = true
            isOverlayListening = false
            updateSystemOverlay(SessionController.state)
            scheduleWaitingRepeat()
        }
    }

    private fun scheduleWaitingRepeat() {
        handler.removeCallbacks(waitingRepeatRunnable)
        handler.postDelayed(waitingRepeatRunnable, WAITING_REPEAT_INTERVAL_MS)
    }

    private fun handleOverlayVoiceResult(
        transcript: String,
        confidence: Float,
        capturedPcm: ByteArray,
        initialPrefs: AppPrefsData
    ) {
        var prefs = initialPrefs
        if (prefs.langMode == I18nStrings.LANG_AUTO && transcript.isNotBlank()) {
            val det = IntentMatcher.detectLanguageFromTranscript(transcript, prefs.effectiveLang)
            if (!det.isLatinUnmatched && det.lang != prefs.effectiveLang) {
                prefs = prefs.copy(effectiveLang = det.lang)
                PinSecurity.save(this, prefs)
            }
        }
        val b = I18nStrings.bundle(prefs.effectiveLang)

        // Experimental parent voice pitch check
        val measuredPitch = VoicePitchCheck.estimatePitchFromPcm16(capturedPcm, 16000)
        val parentBaseline = prefs.parentPitchHz.takeIf { it > 0f }
        if (VoicePitchCheck.isLikelyChildVoice(measuredPitch, parentBaseline)) {
            speakPrompt(b.pleaseAskParent, prefs, listenAfter = true)
            updateSystemOverlay(SessionController.state)
            return
        }

        if (transcript.isBlank() || confidence < 0.6f) {
            speakPrompt(b.overlayLowConfidence, prefs, listenAfter = true)
            updateSystemOverlay(SessionController.state)
            return
        }

        // Answer arrived -> exit 60s waiting lock and reset fast retry budget
        waitingForParentMode = false
        voiceRetryCount = 0
        handler.removeCallbacks(waitingRepeatRunnable)

        val st = SessionController.state
        val awaitingDuration = st.phase == SessionPhase.AWAITING_EXTENSION_DURATION
        val match = IntentMatcher.matchIntent(transcript, awaitingDuration)

        // Check pending echo confirmation (0.6 - 0.8 confidence flow)
        pendingEchoAction?.let { saved ->
            pendingEchoAction = null
            when (match.intent) {
                IntentType.YES -> {
                    executeApprovalIntent(saved.intent, saved.number, prefs)
                    return
                }
                IntentType.NO -> {
                    speakPrompt("${b.echoCancelled} ${currentApprovalPrompt(prefs, includeChildLine = false)}", prefs, listenAfter = true)
                    return
                }
                else -> Unit
            }
        }

        // Normalize SET_TIMER while specifically asked "How many minutes?" to CONTINUE
        val normalizedIntent = if (awaitingDuration && match.intent == IntentType.SET_TIMER) {
            IntentType.CONTINUE
        } else {
            match.intent
        }

        val secondStageOrLater = st.extensionsUsed > 0 || !SessionController.canExtend()
        val isAllowedIntent = when (normalizedIntent) {
            IntentType.CONTINUE, IntentType.BREAK -> true
            IntentType.STOP -> secondStageOrLater
            IntentType.YES -> awaitingDuration
            else -> false
        }

        if (!isAllowedIntent) {
            speakPrompt(b.overlayLowConfidence, prefs, listenAfter = true)
            updateSystemOverlay(SessionController.state)
            return
        }

        if (confidence in 0.6f..0.8f) {
            pendingEchoAction = EchoAction(normalizedIntent, match.number)
            val desc = when (normalizedIntent) {
                IntentType.CONTINUE -> "${b.btnContinue} ${match.number ?: prefs.extensionMinutes}"
                IntentType.BREAK -> b.btnBreak
                IntentType.STOP -> b.btnStop
                else -> transcript
            }
            speakPrompt(I18nStrings.echoConfirmPrompt(prefs.effectiveLang, desc), prefs, listenAfter = true)
            updateSystemOverlay(SessionController.state)
            return
        }

        executeApprovalIntent(normalizedIntent, match.number, prefs)
    }

    private fun executeApprovalIntent(intent: IntentType, number: Int?, prefs: AppPrefsData) {
        val st = SessionController.state
        val b = I18nStrings.bundle(prefs.effectiveLang)

        when (intent) {
            IntentType.CONTINUE, IntentType.YES -> {
                if (!SessionController.canExtend()) {
                    speakPrompt(b.extensionCapReached, prefs, listenAfter = true)
                    return
                }
                if (st.phase != SessionPhase.AWAITING_EXTENSION_DURATION && number == null) {
                    SessionController.setAwaitingDuration()
                    speakPrompt(b.askContinueMinutesVoice, prefs, listenAfter = true)
                    updateSystemOverlay(SessionController.state)
                } else {
                    val mins = (number ?: prefs.extensionMinutes).coerceIn(5, 90)
                    exitApprovalVoiceMode()
                    SessionController.startExtension(mins)
                    speakPrompt(I18nStrings.extensionStartedReply(prefs.effectiveLang, mins), prefs, listenAfter = false)
                }
            }
            IntentType.BREAK -> {
                val updated = prefs.copy(breaksToday = prefs.breaksToday + 1)
                PinSecurity.save(this, updated)
                exitApprovalVoiceMode()
                SessionController.startBreak(updated.breakMinutes)
                speakPrompt(I18nStrings.breakStartedReply(updated.effectiveLang, updated.breakMinutes), updated, listenAfter = false)
            }
            IntentType.STOP -> {
                // Voice alone NEVER unlocks! Require PIN on the overlay.
                handler.removeCallbacks(listenTimeoutRunnable)
                handler.removeCallbacks(waitingRepeatRunnable)
                cancelOverlaySpeechRecognizer()
                isOverlayListening = false
                pinMode = OverlayPinMode.UNLOCK_STOP
                speakPrompt(b.pleaseEnterPinToUnlock, prefs, listenAfter = false)
                updateSystemOverlay(SessionController.state)
            }
            else -> {
                speakPrompt(b.overlayLowConfidence, prefs, listenAfter = true)
            }
        }
    }

    private fun cancelOverlaySpeechRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun exitApprovalVoiceMode() {
        approvalVoiceStarted = false
        waitingForParentMode = false
        voiceRetryCount = 0
        transientErrorCount = 0
        isOverlayListening = false
        pendingEchoAction = null
        pinMode = OverlayPinMode.NONE
        micFallbackPinUnlocked = false
        handler.removeCallbacks(listenTimeoutRunnable)
        handler.removeCallbacks(waitingRepeatRunnable)
        cancelOverlaySpeechRecognizer()
    }

    private fun speakPrompt(text: String, prefs: AppPrefsData, listenAfter: Boolean) {
        if (!ttsReady) {
            pendingSpeakAfterInit = text to listenAfter
            if (listenAfter) {
                // Ensure listening still triggers if TTS engine takes too long
                handler.postDelayed({
                    if (isApprovalPhase(SessionController.state.phase) &&
                        !isOverlayListening &&
                        pinMode == OverlayPinMode.NONE &&
                        !waitingForParentMode
                    ) {
                        startApprovalListening()
                    }
                }, 1200L)
            }
            return
        }

        val locale = Locale.forLanguageTag(prefs.effectiveLang)
        tts?.language = locale
        if (prefs.selectedVoiceName.isNotBlank()) {
            tts?.voices?.firstOrNull { it.name == prefs.selectedVoiceName }?.let { v ->
                tts?.voice = v
            }
        }
        tts?.setSpeechRate(prefs.speechRate.coerceIn(0.6f, 1.5f))
        val utteranceId = if (listenAfter) UTTERANCE_LISTEN_AFTER else UTTERANCE_INFO
        val speakRes = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (speakRes == TextToSpeech.ERROR && listenAfter) {
            handler.post { onTtsPromptCompleted() }
        }
    }

    private fun updateSystemOverlay(state: SessionState) {
        val shouldShowOverlay = state.phase == SessionPhase.BLURRING ||
            state.phase == SessionPhase.AWAITING_FIRST_APPROVAL ||
            state.phase == SessionPhase.AWAITING_EXTENSION_DURATION ||
            state.phase == SessionPhase.AWAITING_FULL_APPROVAL ||
            state.phase == SessionPhase.BREAK ||
            (state.isReversingBlur && state.blurPx > 0.1f)

        if (!shouldShowOverlay || !Settings.canDrawOverlays(this)) {
            removeOverlay()
            return
        }

        val prefs = PinSecurity.load(this)
        val b = I18nStrings.bundle(prefs.effectiveLang)

        if (isApprovalPhase(state.phase) && !approvalVoiceStarted) {
            beginApprovalVoiceFlow(prefs)
        }

        val root = ensureOverlayAttached() ?: return

        val viewScrim = root.findViewById<View>(R.id.viewOverlayScrim)
        val tvTitle = root.findViewById<TextView>(R.id.tvOverlayTitle)
        val tvSubtitle = root.findViewById<TextView>(R.id.tvOverlaySubtitle)
        val tvListening = root.findViewById<TextView>(R.id.tvOverlayListening)
        val tvVoiceNotice = root.findViewById<TextView>(R.id.tvOverlayVoiceNotice)
        val tvTimer = root.findViewById<TextView>(R.id.tvOverlayTimer)
        val progressBlur = root.findViewById<ProgressBar>(R.id.progressOverlayBlur)
        val actionButtons = root.findViewById<LinearLayout>(R.id.overlayActionButtons)
        val btnContinue = root.findViewById<Button>(R.id.btnOverlayContinue)
        val btnBreak = root.findViewById<Button>(R.id.btnOverlayBreak)
        val btnUnlock = root.findViewById<Button>(R.id.btnOverlayUnlock)
        val pinBox = root.findViewById<LinearLayout>(R.id.overlayPinBox)
        val tvPinHint = root.findViewById<TextView>(R.id.tvOverlayPinHint)
        val btnPinVerify = root.findViewById<Button>(R.id.btnOverlayPinVerify)
        val btnPinCancel = root.findViewById<Button>(R.id.btnOverlayPinCancel)

        val fraction = (state.blurPx / SessionController.MAX_BLUR_PX).coerceIn(0f, 1f)
        viewScrim.alpha = 0.25f + fraction * 0.65f
        progressBlur.progress = state.blurPercent.coerceIn(0, 100)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            overlayParams?.let { lp ->
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                lp.blurBehindRadius = (fraction * 80f).roundToInt().coerceAtLeast(1)
                try {
                    windowManager?.updateViewLayout(root, lp)
                } catch (_: Exception) {
                }
            }
        }

        when {
            state.phase == SessionPhase.BREAK -> {
                tvTitle.text = b.childBreakTitle
                tvSubtitle.text = b.childBreakHint
                val secs = ceil(state.remainingSeconds).toInt().coerceAtLeast(0)
                tvTimer.text = String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60)
                tvListening.visibility = View.GONE
                tvVoiceNotice.visibility = View.GONE
                actionButtons.visibility = View.GONE
                pinBox.visibility = View.GONE
            }
            isApprovalPhase(state.phase) -> {
                val prompt = currentApprovalPrompt(prefs, includeChildLine = false)
                tvTitle.text = if (waitingForParentMode) {
                    b.waitingForParent
                } else if (state.phase == SessionPhase.BLURRING) {
                    b.childBlurHint
                } else {
                    b.childLockedTitle
                }
                tvSubtitle.text = prompt
                tvTimer.text = "${state.blurPercent}%"

                if (pinMode == OverlayPinMode.UNLOCK_STOP) {
                    tvListening.visibility = View.GONE
                    tvVoiceNotice.visibility = View.GONE
                    actionButtons.visibility = View.GONE
                    pinBox.visibility = View.VISIBLE
                    tvPinHint.text = b.pleaseEnterPinToUnlock
                    btnPinCancel.visibility = View.VISIBLE
                } else if (pinMode == OverlayPinMode.MIC_FALLBACK_AUTH && !micFallbackPinUnlocked) {
                    tvListening.visibility = View.GONE
                    tvVoiceNotice.visibility = View.GONE
                    actionButtons.visibility = View.GONE
                    pinBox.visibility = View.VISIBLE
                    tvPinHint.text = b.micUnavailablePinHint
                    btnPinCancel.visibility = View.GONE
                } else if (micFallbackPinUnlocked) {
                    // Only reachable after PIN entry when microphone/recognizer is unavailable
                    tvListening.visibility = View.GONE
                    tvVoiceNotice.visibility = View.GONE
                    pinBox.visibility = View.GONE
                    actionButtons.visibility = View.VISIBLE
                    btnContinue.visibility = if (SessionController.canExtend()) View.VISIBLE else View.GONE
                    btnBreak.visibility = View.VISIBLE
                    btnUnlock.visibility = if (state.extensionsUsed > 0 || !SessionController.canExtend()) View.VISIBLE else View.GONE
                } else {
                    // Voice-only approval mode: NO tappable Continue / Break / Stop buttons
                    actionButtons.visibility = View.GONE
                    pinBox.visibility = View.GONE
                    tvListening.visibility = View.VISIBLE
                    tvListening.text = if (waitingForParentMode) b.waitingForParent else b.listeningForParent
                    tvVoiceNotice.visibility = View.VISIBLE
                    tvVoiceNotice.text = b.voiceprintBadge
                }
            }
            else -> {
                tvTitle.text = b.breakEndedPrompt
                tvSubtitle.text = b.statusIdle
                tvTimer.text = "${state.blurPercent}%"
                tvListening.visibility = View.GONE
                tvVoiceNotice.visibility = View.GONE
                actionButtons.visibility = View.GONE
                pinBox.visibility = View.GONE
            }
        }

        btnContinue.text = "${b.btnContinue} +${prefs.extensionMinutes}m"
        btnBreak.text = b.btnBreak
        btnUnlock.text = b.btnStop
        btnPinVerify.text = b.btnVerify
        btnPinCancel.text = b.btnCancel
    }

    private fun ensureOverlayAttached(): View? {
        overlayView?.let { return it }
        if (!Settings.canDrawOverlays(this)) return null

        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_guardian, null)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val btnContinue = view.findViewById<Button>(R.id.btnOverlayContinue)
        val btnBreak = view.findViewById<Button>(R.id.btnOverlayBreak)
        val btnUnlock = view.findViewById<Button>(R.id.btnOverlayUnlock)
        val pinBox = view.findViewById<LinearLayout>(R.id.overlayPinBox)
        val etPin = view.findViewById<EditText>(R.id.etOverlayPin)
        val tvPinError = view.findViewById<TextView>(R.id.tvOverlayPinError)
        val btnVerify = view.findViewById<Button>(R.id.btnOverlayPinVerify)
        val btnCancel = view.findViewById<Button>(R.id.btnOverlayPinCancel)

        btnContinue.setOnClickListener {
            if (!micFallbackPinUnlocked) return@setOnClickListener
            val prefs = PinSecurity.load(this)
            if (SessionController.canExtend()) {
                exitApprovalVoiceMode()
                SessionController.startExtension(prefs.extensionMinutes)
                speakPrompt(I18nStrings.extensionStartedReply(prefs.effectiveLang, prefs.extensionMinutes), prefs, listenAfter = false)
            }
        }

        btnBreak.setOnClickListener {
            if (!micFallbackPinUnlocked) return@setOnClickListener
            val prefs = PinSecurity.load(this)
            prefs.breaksToday += 1
            PinSecurity.save(this, prefs)
            exitApprovalVoiceMode()
            SessionController.startBreak(prefs.breakMinutes)
            speakPrompt(I18nStrings.breakStartedReply(prefs.effectiveLang, prefs.breakMinutes), prefs, listenAfter = false)
        }

        btnUnlock.setOnClickListener {
            if (!micFallbackPinUnlocked) return@setOnClickListener
            val prefs = PinSecurity.load(this)
            exitApprovalVoiceMode()
            SessionController.stopSession()
            speakPrompt(I18nStrings.bundle(prefs.effectiveLang).stoppedReply, prefs, listenAfter = false)
        }

        btnCancel.setOnClickListener {
            tvPinError.visibility = View.GONE
            etPin.setText("")
            pinMode = if (canUseSpeechRecognition()) OverlayPinMode.NONE else OverlayPinMode.MIC_FALLBACK_AUTH
            pinBox.visibility = View.GONE
            updateSystemOverlay(SessionController.state)
            if (pinMode == OverlayPinMode.NONE) {
                val prefs = PinSecurity.load(this)
                speakPrompt(currentApprovalPrompt(prefs, includeChildLine = false), prefs, listenAfter = true)
            }
        }

        btnVerify.setOnClickListener {
            val prefs = PinSecurity.load(this)
            val entered = etPin.text?.toString()?.trim().orEmpty()
            val outcome = SessionController.recordPinResult(PinSecurity.verifyPin(this, entered))
            if (outcome.allowed) {
                tvPinError.visibility = View.GONE
                etPin.setText("")
                if (pinMode == OverlayPinMode.MIC_FALLBACK_AUTH) {
                    micFallbackPinUnlocked = true
                    pinMode = OverlayPinMode.NONE
                    updateSystemOverlay(SessionController.state)
                } else {
                    exitApprovalVoiceMode()
                    SessionController.stopSession()
                    speakPrompt(I18nStrings.bundle(prefs.effectiveLang).stoppedReply, prefs, listenAfter = false)
                }
            } else {
                tvPinError.visibility = View.VISIBLE
                tvPinError.text = if (outcome.lockedRemainingSeconds > 0) {
                    I18nStrings.pinLockedError(prefs.effectiveLang, outcome.lockedRemainingSeconds)
                } else {
                    I18nStrings.pinWrongError(prefs.effectiveLang, outcome.attemptsLeft)
                }
            }
        }

        return try {
            windowManager?.addView(view, params)
            overlayView = view
            overlayParams = params
            view
        } catch (_: Exception) {
            null
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Exception) {
        }
        overlayView = null
        overlayParams = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KidGuard Countdown",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live screen time countdown and gentle wind-down status"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: SessionState): Notification {
        val prefs = PinSecurity.load(this)
        val secs = ceil(state.remainingSeconds).toInt().coerceAtLeast(0)
        val minsLeft = secs / 60
        val secsLeft = secs % 60
        val contentText = when (state.phase) {
            SessionPhase.RUNNING -> I18nStrings.statusRunning(
                prefs.effectiveLang, minsLeft, secsLeft, state.extensionsUsed, state.maxExtensions
            )
            SessionPhase.BLURRING -> I18nStrings.statusBlurring(prefs.effectiveLang, state.blurPercent)
            SessionPhase.BREAK -> I18nStrings.statusBreak(prefs.effectiveLang, minsLeft, secsLeft)
            SessionPhase.AWAITING_FIRST_APPROVAL,
            SessionPhase.AWAITING_EXTENSION_DURATION,
            SessionPhase.AWAITING_FULL_APPROVAL -> I18nStrings.bundle(prefs.effectiveLang).childLockedTitle
            else -> I18nStrings.bundle(prefs.effectiveLang).statusIdle
        }

        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_mic)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
