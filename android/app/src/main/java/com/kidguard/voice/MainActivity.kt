package com.kidguard.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil

class MainActivity : ComponentActivity(), SessionController.Listener {

    private var prefsState by mutableStateOf(AppPrefsData())
    private var sessionState by mutableStateOf(SessionState())
    private var selectedTab by mutableIntStateOf(0) // 0=Parent, 1=Child, 2=Settings

    private var showPermissionsScreen by mutableStateOf(false)
    private var micPermissionDenied by mutableStateOf(false)
    private var hasOverlayPermission by mutableStateOf(false)

    private var isListening by mutableStateOf(false)
    private var transcriptText by mutableStateOf("")
    private var replyText by mutableStateOf("")
    private var isEnrollingVoice by mutableStateOf(false)

    private var availableVoices by mutableStateOf<List<Voice>>(emptyList())
    private var showPinSetupModal by mutableStateOf(false)
    private var pinSetupCancelable by mutableStateOf(false)
    private var pinVerifyRequest by mutableStateOf<PinVerifyRequest?>(null)
    private var showResetConfirmDialog by mutableStateOf(false)
    private var consecutiveFailures by mutableIntStateOf(0)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var pendingAutoRetryLangIndex = 0
    private var pendingEchoCommand: String? = null
    private var undoSnapshot: UndoSnapshot? = null

    private val handler = Handler(Looper.getMainLooper())
    private var fallbackLastTickMs = System.currentTimeMillis()
    private val fallbackTickRunnable = object : Runnable {
        override fun run() {
            val st = SessionController.state
            val phase = st.phase
            if (((phase != SessionPhase.IDLE && phase != SessionPhase.STOPPED) || st.isReversingBlur) &&
                !GuardianOverlayService.isServiceRunning
            ) {
                val now = System.currentTimeMillis()
                val dt = ((now - fallbackLastTickMs).coerceIn(30L, 500L)) / 1000.0
                fallbackLastTickMs = now
                SessionController.tick(dt, prefsState.demoSpeed)
            } else {
                fallbackLastTickMs = System.currentTimeMillis()
            }
            handler.postDelayed(this, 100L)
        }
    }

    data class PinVerifyRequest(
        val reason: String,
        val onSuccess: () -> Unit
    )

    private data class UndoSnapshot(
        val desc: String,
        val timerMinutes: Int,
        val breakMinutes: Int
    )

    private val requestMicPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionDenied = !granted
        if (granted) {
            startVoiceListening()
        } else {
            val b = I18nStrings.bundle(prefsState.effectiveLang)
            setReplyAndSpeak(b.micPermissionNeeded)
        }
    }

    private val requestNotifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        beginChildSessionInternal()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefsState = PinSecurity.load(this)
        refreshPermissionFlags()
        showPermissionsScreen = !prefsState.permissionsReviewed && (!hasOverlayPermission || !hasMicPermission())

        tts = TextToSpeech(this) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            refreshFilteredVoices()
        }

        SessionController.addListener(this)
        handler.post(fallbackTickRunnable)

        if (!PinSecurity.hasPin(this)) {
            showPinSetupModal = true
            pinSetupCancelable = false
        }

        setContent {
            KidGuardVoiceTheme {
                KidGuardRootUi()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        prefsState = PinSecurity.load(this)
        refreshPermissionFlags()
        refreshFilteredVoices()
    }

    override fun onDestroy() {
        handler.removeCallbacks(fallbackTickRunnable)
        SessionController.removeListener(this)
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onSessionUpdated(state: SessionState, events: List<SessionEvent>) {
        runOnUiThread {
            sessionState = state
            if (events.isNotEmpty()) {
                val b = I18nStrings.bundle(prefsState.effectiveLang)
                val serviceOwnsAudio = GuardianOverlayService.isServiceRunning
                for (ev in events) {
                    when (ev) {
                        SessionEvent.PROMPT_FIRST_APPROVAL -> {
                            val line = "${b.gentleChildBlurLine} ${b.firstApprovalPrompt}"
                            if (serviceOwnsAudio) replyText = line else setReplyAndSpeak(line)
                        }
                        SessionEvent.PROMPT_FULL_APPROVAL -> {
                            val line = "${b.gentleChildBlurLine} ${b.secondApprovalPrompt}"
                            if (serviceOwnsAudio) replyText = line else setReplyAndSpeak(line)
                        }
                        SessionEvent.BLUR_COMPLETED_LOCKED -> {
                            prefsState = PinSecurity.load(this)
                        }
                        SessionEvent.BREAK_ENDED -> {
                            if (prefsState.autoRestartAfterBreak) {
                                beginChildSessionInternal()
                            } else {
                                if (serviceOwnsAudio) replyText = b.breakEndedPrompt else setReplyAndSpeak(b.breakEndedPrompt)
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    private fun hasMicPermission(): Boolean = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun refreshPermissionFlags() {
        hasOverlayPermission = Settings.canDrawOverlays(this)
        val granted = hasMicPermission()
        if (granted) micPermissionDenied = false
    }

    private fun refreshFilteredVoices() {
        if (!ttsReady) return
        val targetLangPrefix = Locale.forLanguageTag(prefsState.effectiveLang).language
        val all = tts?.voices?.toList().orEmpty()
        availableVoices = all.filter { it.locale?.language.equals(targetLangPrefix, ignoreCase = true) }
            .sortedBy { it.name }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun onMicButtonClick() {
        if (!hasMicPermission()) {
            requestMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (isListening) {
            speechRecognizer?.stopListening()
            isListening = false
        } else {
            startVoiceListening()
        }
    }

    private fun startVoiceListening(langOverride: String? = null) {
        val b = I18nStrings.bundle(prefsState.effectiveLang)
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setReplyAndSpeak("Speech recognition service unavailable on this emulator image. Use tap buttons or type commands below.")
            return
        }
        isListening = true
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                isListening = false
            }

            override fun onError(error: Int) {
                isListening = false
                val msg = if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH) {
                    b.silenceTimeoutError
                } else {
                    b.lowConfidenceError
                }
                setReplyAndSpeak(msg)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                val topTranscript = matches?.firstOrNull()?.trim().orEmpty()
                val rawConfidence = if (scores != null && scores.isNotEmpty() && scores[0] >= 0f) scores[0] else 0.85f
                val confidence = if (prefsState.simulateNoise) 0.4f else rawConfidence

                if (topTranscript.isEmpty()) {
                    setReplyAndSpeak(b.silenceTimeoutError)
                    return
                }
                transcriptText = topTranscript

                if (prefsState.langMode == I18nStrings.LANG_AUTO) {
                    val detected = IntentMatcher.detectLanguageFromTranscript(topTranscript, prefsState.effectiveLang)
                    if (detected.isLatinUnmatched && pendingAutoRetryLangIndex == 0 && langOverride == null) {
                        pendingAutoRetryLangIndex = 1
                        startVoiceListening(I18nStrings.LANG_HI)
                        return
                    }
                    pendingAutoRetryLangIndex = 0
                    updateEffectiveLanguage(detected.lang)
                }

                if (confidence < 0.6f) {
                    consecutiveFailures += 1
                    setReplyAndSpeak(I18nStrings.bundle(prefsState.effectiveLang).lowConfidenceError)
                    return
                }

                processParentCommand(topTranscript, confidence = confidence)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!partial.isNullOrBlank()) {
                    transcriptText = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val listenLang = langOverride ?: if (prefsState.langMode == I18nStrings.LANG_AUTO) {
            prefsState.effectiveLang
        } else {
            prefsState.langMode
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, listenLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        speechRecognizer?.startListening(intent)
    }

    private fun updateLanguageSelection(mode: String) {
        val nextPrefs = prefsState.copy(
            langMode = mode,
            effectiveLang = if (mode == I18nStrings.LANG_AUTO) prefsState.effectiveLang else mode
        )
        prefsState = nextPrefs
        PinSecurity.save(this, nextPrefs)
        refreshFilteredVoices()
        setReplyAndSpeak(I18nStrings.bundle(nextPrefs.effectiveLang).initialReply)
    }

    private fun updateEffectiveLanguage(lang: String) {
        val nextPrefs = prefsState.copy(effectiveLang = lang)
        prefsState = nextPrefs
        PinSecurity.save(this, nextPrefs)
        refreshFilteredVoices()
    }

    private fun processParentCommand(
        transcript: String,
        bypassConfidenceGate: Boolean = false,
        confidence: Float? = null
    ) {
        transcriptText = transcript
        if (prefsState.langMode == I18nStrings.LANG_AUTO) {
            val detected = IntentMatcher.detectLanguageFromTranscript(transcript, prefsState.effectiveLang)
            if (!detected.isLatinUnmatched) {
                updateEffectiveLanguage(detected.lang)
            }
        }
        val b = I18nStrings.bundle(prefsState.effectiveLang)
        val effectiveConfidence = if (prefsState.simulateNoise && !bypassConfidenceGate) 0.4f else (confidence ?: 0.92f)

        if (!bypassConfidenceGate && effectiveConfidence < 0.6f) {
            consecutiveFailures += 1
            setReplyAndSpeak(b.lowConfidenceError)
            return
        }

        val awaitingDuration = sessionState.phase == SessionPhase.AWAITING_EXTENSION_DURATION
        val match = IntentMatcher.matchIntent(transcript, awaitingDuration)

        if (pendingEchoCommand != null && !bypassConfidenceGate) {
            val saved = pendingEchoCommand!!
            pendingEchoCommand = null
            return when (match.intent) {
                IntentType.YES -> processParentCommand(saved, bypassConfidenceGate = true)
                IntentType.NO -> setReplyAndSpeak(b.echoCancelled)
                else -> processParentCommand(transcript, bypassConfidenceGate = true, confidence = effectiveConfidence)
            }
        }

        if (!bypassConfidenceGate && effectiveConfidence in 0.6f..0.8f && match.intent != IntentType.UNKNOWN) {
            pendingEchoCommand = transcript
            setReplyAndSpeak(I18nStrings.echoConfirmPrompt(prefsState.effectiveLang, transcript))
            return
        }

        if (match.intent != IntentType.UNKNOWN) {
            consecutiveFailures = 0
        }

        when (match.intent) {
            IntentType.USAGE -> setReplyAndSpeak(
                I18nStrings.usageReply(
                    prefsState.effectiveLang,
                    prefsState.usageMinutesToday,
                    prefsState.breaksToday
                )
            )
            IntentType.SET_TIMER -> {
                val mins = match.number ?: prefsState.timerMinutes
                if (!SessionController.isTimerMinutesValid(mins)) {
                    setReplyAndSpeak(b.rangeError)
                    return
                }
                applyTimerSetting(mins)
            }
            IntentType.SET_BREAK -> {
                val mins = (match.number ?: prefsState.breakMinutes).coerceIn(5, 30)
                applyBreakSetting(mins)
            }
            IntentType.CONTINUE -> handleContinueAction(match.number ?: prefsState.extensionMinutes)
            IntentType.BREAK -> handleBreakAction()
            IntentType.STOP -> requestPinUnlockForStop()
            IntentType.UNDO -> {
                val snap = undoSnapshot
                if (snap == null) {
                    setReplyAndSpeak(I18nStrings.undoReply(prefsState.effectiveLang, null))
                } else {
                    undoSnapshot = null
                    val restored = prefsState.copy(
                        timerMinutes = snap.timerMinutes,
                        breakMinutes = snap.breakMinutes
                    )
                    prefsState = restored
                    PinSecurity.save(this, restored)
                    setReplyAndSpeak(I18nStrings.undoReply(prefsState.effectiveLang, snap.desc))
                }
            }
            IntentType.REPEAT -> setReplyAndSpeak(replyText.ifBlank { b.repeatFallback })
            IntentType.YES -> {
                if (sessionState.pendingChildRequest) {
                    approveChildFiveMinutes()
                } else if (sessionState.phase == SessionPhase.AWAITING_FIRST_APPROVAL) {
                    SessionController.setAwaitingDuration()
                    setReplyAndSpeak(b.askContinueMinutes)
                } else {
                    setReplyAndSpeak(b.unknownIntentError)
                }
            }
            IntentType.NO -> {
                if (sessionState.pendingChildRequest) {
                    declineChildFiveMinutes()
                } else {
                    setReplyAndSpeak(b.echoCancelled)
                }
            }
            IntentType.UNKNOWN -> setReplyAndSpeak(b.unknownIntentError)
        }
    }

    private fun applyTimerSetting(mins: Int) {
        val guardNeeded = sessionState.requiresPinToRestart ||
            (sessionState.phase != SessionPhase.IDLE && sessionState.phase != SessionPhase.STOPPED)
        if (guardNeeded) {
            pinVerifyRequest = PinVerifyRequest(I18nStrings.bundle(prefsState.effectiveLang).pinModalReasonDefault) {
                SessionController.clearRestartPinRequirement()
                saveTimerMinutes(mins)
            }
        } else {
            saveTimerMinutes(mins)
        }
    }

    private fun saveTimerMinutes(mins: Int) {
        undoSnapshot = UndoSnapshot("Timer ${prefsState.timerMinutes}m", prefsState.timerMinutes, prefsState.breakMinutes)
        val updated = prefsState.copy(timerMinutes = mins)
        prefsState = updated
        PinSecurity.save(this, updated)
        setReplyAndSpeak(I18nStrings.timerSetReply(prefsState.effectiveLang, mins))
    }

    private fun applyBreakSetting(mins: Int) {
        val guardNeeded = sessionState.requiresPinToRestart ||
            (sessionState.phase != SessionPhase.IDLE && sessionState.phase != SessionPhase.STOPPED)
        if (guardNeeded) {
            pinVerifyRequest = PinVerifyRequest(I18nStrings.bundle(prefsState.effectiveLang).pinModalReasonDefault) {
                SessionController.clearRestartPinRequirement()
                saveBreakMinutes(mins)
            }
        } else {
            saveBreakMinutes(mins)
        }
    }

    private fun saveBreakMinutes(mins: Int) {
        undoSnapshot = UndoSnapshot("Break ${prefsState.breakMinutes}m", prefsState.timerMinutes, prefsState.breakMinutes)
        val updated = prefsState.copy(breakMinutes = mins)
        prefsState = updated
        PinSecurity.save(this, updated)
        setReplyAndSpeak(I18nStrings.breakSetReply(prefsState.effectiveLang, mins))
    }

    private fun startSessionClicked() {
        if (sessionState.requiresPinToRestart) {
            pinVerifyRequest = PinVerifyRequest(I18nStrings.bundle(prefsState.effectiveLang).pinModalReasonDefault) {
                SessionController.clearRestartPinRequirement()
                checkNotifAndBeginSession()
            }
        } else {
            checkNotifAndBeginSession()
        }
    }

    private fun checkNotifAndBeginSession() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        beginChildSessionInternal()
    }

    private fun beginChildSessionInternal() {
        SessionController.startSession(prefsState.timerMinutes, prefsState.maxExtensions)
        GuardianOverlayService.start(this)
        selectedTab = 1
    }

    private fun handleContinueAction(minutes: Int) {
        val b = I18nStrings.bundle(prefsState.effectiveLang)
        if (!SessionController.canExtend()) {
            setReplyAndSpeak(b.extensionCapReached)
            return
        }
        val clamped = minutes.coerceIn(5, 60)
        SessionController.startExtension(clamped)
        GuardianOverlayService.start(this)
        setReplyAndSpeak(I18nStrings.extensionStartedReply(prefsState.effectiveLang, clamped))
    }

    private fun handleBreakAction() {
        val updated = prefsState.copy(breaksToday = prefsState.breaksToday + 1)
        prefsState = updated
        PinSecurity.save(this, updated)
        SessionController.startBreak(prefsState.breakMinutes)
        GuardianOverlayService.start(this)
        setReplyAndSpeak(I18nStrings.breakStartedReply(prefsState.effectiveLang, prefsState.breakMinutes))
    }

    private fun requestPinUnlockForStop() {
        val b = I18nStrings.bundle(prefsState.effectiveLang)
        pinVerifyRequest = PinVerifyRequest(b.btnStop) {
            SessionController.stopSession()
            GuardianOverlayService.stop(this)
            setReplyAndSpeak(b.stoppedReply)
        }
    }

    private fun approveChildFiveMinutes() {
        SessionController.setPendingChildRequest(false)
        if (sessionState.phase == SessionPhase.RUNNING) {
            val mins = ceil(sessionState.remainingSeconds / 60.0).toInt() + 5
            SessionController.startSession(mins.coerceIn(5, 95), prefsState.maxExtensions)
        } else {
            SessionController.startExtension(5)
        }
        setReplyAndSpeak(I18nStrings.bundle(prefsState.effectiveLang).childRequestApproved)
    }

    private fun declineChildFiveMinutes() {
        SessionController.setPendingChildRequest(false)
        setReplyAndSpeak(I18nStrings.bundle(prefsState.effectiveLang).childRequestDeclined)
    }

    private fun setReplyAndSpeak(text: String) {
        replyText = text
        speakOutLoud(text)
    }

    private fun speakOutLoud(text: String) {
        if (!ttsReady) return
        val locale = Locale.forLanguageTag(prefsState.effectiveLang)
        tts?.language = locale
        if (prefsState.selectedVoiceName.isNotBlank()) {
            availableVoices.firstOrNull { it.name == prefsState.selectedVoiceName }?.let { v ->
                tts?.voice = v
            }
        }
        tts?.setSpeechRate(prefsState.speechRate.coerceIn(0.6f, 1.5f))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kg_compose_tts")
    }

    @Composable
    private fun KidGuardRootUi() {
        val b = I18nStrings.bundle(prefsState.effectiveLang)

        if (showPermissionsScreen) {
            PermissionRequestScreen(
                b = b,
                hasOverlay = hasOverlayPermission,
                hasMic = hasMicPermission(),
                onGrantOverlay = { openOverlayPermissionSettings() },
                onGrantMic = { requestMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                onContinue = {
                    val updated = prefsState.copy(permissionsReviewed = true)
                    prefsState = updated
                    PinSecurity.save(this, updated)
                    showPermissionsScreen = false
                }
            )
        } else {
            Scaffold(
                containerColor = KidGuardColors.OffWhite,
                topBar = { TopLanguageHeader(b) },
                bottomBar = {
                    NavigationBar(containerColor = KidGuardColors.SurfaceWhite) {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = { Icon(Icons.Filled.Mic, contentDescription = b.tabParent) },
                            label = { Text(b.tabParent, fontSize = 18.sp, maxLines = 1) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = { Icon(Icons.Filled.PlayArrow, contentDescription = b.tabChild) },
                            label = { Text(b.tabChild, fontSize = 18.sp, maxLines = 1) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = { Icon(Icons.Filled.Settings, contentDescription = b.tabSettings) },
                            label = { Text(b.tabSettings, fontSize = 18.sp, maxLines = 1) }
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (selectedTab) {
                        0 -> ParentTabScreen(b)
                        1 -> ChildTabScreen(b)
                        2 -> SettingsTabScreen(b)
                    }
                }
            }
        }

        if (showPinSetupModal) {
            PinSetupDialog(
                b = b,
                cancelable = pinSetupCancelable,
                onSave = { rawPin ->
                    if (PinSecurity.setPin(this, rawPin)) {
                        prefsState = PinSecurity.load(this)
                        showPinSetupModal = false
                        true
                    } else false
                },
                onDismiss = { if (pinSetupCancelable) showPinSetupModal = false }
            )
        }

        pinVerifyRequest?.let { req ->
            PinVerifyDialog(
                b = b,
                lang = prefsState.effectiveLang,
                reason = req.reason,
                onVerifyAttempt = { entered ->
                    SessionController.recordPinResult(PinSecurity.verifyPin(this, entered))
                },
                onSuccess = {
                    pinVerifyRequest = null
                    req.onSuccess()
                },
                onDismiss = { pinVerifyRequest = null },
                onForgotPin = {
                    pinVerifyRequest = null
                    showResetConfirmDialog = true
                }
            )
        }

        if (showResetConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showResetConfirmDialog = false },
                title = { Text(b.pinForgotBtn, fontSize = 20.sp, fontWeight = FontWeight.Bold) },
                text = { Text("Reset PIN, active session, and local stats?", fontSize = 18.sp) },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Danger),
                        onClick = {
                            SessionController.resetToIdle()
                            GuardianOverlayService.stop(this)
                            PinSecurity.resetAll(this)
                            prefsState = PinSecurity.load(this)
                            showResetConfirmDialog = false
                            showPinSetupModal = true
                            pinSetupCancelable = false
                        }
                    ) { Text(b.btnYes, fontSize = 18.sp) }
                },
                dismissButton = {
                    TextButton(onClick = { showResetConfirmDialog = false }) {
                        Text(b.btnCancel, fontSize = 18.sp)
                    }
                }
            )
        }
    }

    @Composable
    private fun TopLanguageHeader(b: LangBundle) {
        var langMenuOpen by androidx.compose.runtime.remember { mutableStateOf(false) }
        val currentLabel = when (prefsState.langMode) {
            I18nStrings.LANG_EN -> "English"
            I18nStrings.LANG_HI -> "हिन्दी"
            I18nStrings.LANG_TE -> "తెలుగు"
            else -> "Auto (${I18nStrings.bundle(prefsState.effectiveLang).displayName})"
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(KidGuardColors.Navy)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = "KidGuard Voice",
                tint = KidGuardColors.Coral,
                modifier = Modifier.size(34.dp)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text("KidGuard Voice", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(b.appSubtitle, color = Color(0xFFBFD0EC), fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                OutlinedButton(
                    onClick = { langMenuOpen = true },
                    border = BorderStroke(1.dp, Color(0xFF8FA7CC))
                ) {
                    Text(currentLabel, color = Color.White, fontSize = 18.sp)
                }
                DropdownMenu(expanded = langMenuOpen, onDismissRequest = { langMenuOpen = false }) {
                    listOf(
                        I18nStrings.LANG_AUTO to "Auto",
                        I18nStrings.LANG_EN to "English",
                        I18nStrings.LANG_HI to "हिन्दी",
                        I18nStrings.LANG_TE to "తెలుగు"
                    ).forEach { (code, label) ->
                        DropdownMenuItem(
                            text = { Text(label, fontSize = 18.sp) },
                            onClick = {
                                langMenuOpen = false
                                updateLanguageSelection(code)
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun ParentTabScreen(b: LangBundle) {
        var commandInput by androidx.compose.runtime.remember { mutableStateOf("") }
        var customMinInput by androidx.compose.runtime.remember { mutableStateOf("") }
        var youtubeInput by androidx.compose.runtime.remember(prefsState.youtubeUrl) { mutableStateOf(prefsState.youtubeUrl) }

        val secs = ceil(sessionState.remainingSeconds).toInt().coerceAtLeast(0)
        val statusText = when (sessionState.phase) {
            SessionPhase.IDLE -> b.statusIdle
            SessionPhase.STOPPED -> b.statusStopped
            SessionPhase.RUNNING -> I18nStrings.statusRunning(
                prefsState.effectiveLang, secs / 60, secs % 60, sessionState.extensionsUsed, sessionState.maxExtensions
            )
            SessionPhase.BLURRING -> I18nStrings.statusBlurring(prefsState.effectiveLang, sessionState.blurPercent)
            SessionPhase.BREAK -> I18nStrings.statusBreak(prefsState.effectiveLang, secs / 60, secs % 60)
            SessionPhase.AWAITING_FIRST_APPROVAL -> b.firstApprovalPrompt
            SessionPhase.AWAITING_EXTENSION_DURATION -> b.askContinueMinutes
            SessionPhase.AWAITING_FULL_APPROVAL -> b.secondApprovalPrompt
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Session status banner
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Text(
                    text = statusText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = KidGuardColors.Navy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    textAlign = TextAlign.Center
                )
            }

            // Graceful RECORD_AUDIO denied card
            if (micPermissionDenied) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = KidGuardColors.CoralSoft),
                    border = BorderStroke(1.dp, KidGuardColors.Coral)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = KidGuardColors.Danger)
                            Spacer(Modifier.width(8.dp))
                            Text(b.micDeniedTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Danger)
                        }
                        Text(b.micDeniedDesc, fontSize = 18.sp, color = KidGuardColors.Navy)
                        Button(
                            onClick = { requestMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Navy)
                        ) {
                            Text(b.micRetryBtn, fontSize = 18.sp)
                        }
                    }
                }
            }

            // Voice Hero Card
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val infiniteTransition = rememberInfiniteTransition(label = "micPulse")
                    val pulseScale by infiniteTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = if (isListening) 1.24f else 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(650),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "micScale"
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(116.dp)
                            .clickable { onMicButtonClick() }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(112.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(
                                    if (isListening) KidGuardColors.Coral.copy(alpha = 0.28f)
                                    else KidGuardColors.Teal.copy(alpha = 0.2f)
                                )
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(if (isListening) KidGuardColors.Coral else KidGuardColors.Teal)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = b.tapToSpeak,
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }

                    Text(
                        text = if (isListening) b.listening else b.tapToSpeak,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = KidGuardColors.Navy
                    )

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(b.transcriptLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = transcriptText.ifBlank { b.transcriptEmpty },
                            fontSize = 18.sp,
                            color = KidGuardColors.Navy
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            placeholder = { Text(b.commandHint, fontSize = 18.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val cmd = commandInput.trim()
                                if (cmd.isNotEmpty()) {
                                    commandInput = ""
                                    processParentCommand(cmd)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Navy)
                        ) {
                            Text(b.send, fontSize = 18.sp)
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(KidGuardColors.TealSoft)
                            .padding(12.dp)
                    ) {
                        Text(b.replyLabel, fontSize = 18.sp, color = KidGuardColors.Teal, fontWeight = FontWeight.Bold)
                        Text(
                            text = replyText.ifBlank { b.initialReply },
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = KidGuardColors.Navy
                        )
                    }
                }
            }

            // Contextual Approval Card (First: Continue/Break; Second+: Continue/Break/Stop)
            val needsApproval = sessionState.phase == SessionPhase.BLURRING ||
                sessionState.phase == SessionPhase.AWAITING_FIRST_APPROVAL ||
                sessionState.phase == SessionPhase.AWAITING_EXTENSION_DURATION ||
                sessionState.phase == SessionPhase.AWAITING_FULL_APPROVAL

            if (needsApproval) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = KidGuardColors.CoralSoft),
                    border = BorderStroke(1.dp, KidGuardColors.Coral)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val promptText = when {
                            sessionState.phase == SessionPhase.AWAITING_EXTENSION_DURATION -> b.askContinueMinutes
                            !SessionController.canExtend() -> b.extensionCapReached
                            sessionState.extensionsUsed == 0 -> b.firstApprovalPrompt
                            else -> b.secondApprovalPrompt
                        }
                        Text(promptText, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (SessionController.canExtend()) {
                                Button(
                                    onClick = { handleContinueAction(prefsState.extensionMinutes) },
                                    colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("${b.btnContinue} +${prefsState.extensionMinutes}m", fontSize = 18.sp)
                                }
                            }
                            Button(
                                onClick = { handleBreakAction() },
                                colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Coral),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(b.btnBreak, fontSize = 18.sp)
                            }
                        }
                        if (sessionState.extensionsUsed > 0 || !SessionController.canExtend()) {
                            Button(
                                onClick = { requestPinUnlockForStop() },
                                colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Danger),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(b.btnStop, fontSize = 18.sp)
                            }
                        }
                    }
                }
            }

            // Child 5-minute Request Card
            if (sessionState.pendingChildRequest) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = KidGuardColors.TealSoft),
                    border = BorderStroke(1.dp, KidGuardColors.Teal)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(b.childRequestTitle, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { approveChildFiveMinutes() },
                                colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                                modifier = Modifier.weight(1f)
                            ) { Text(b.btnYes, fontSize = 18.sp) }
                            Button(
                                onClick = { declineChildFiveMinutes() },
                                colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Navy),
                                modifier = Modifier.weight(1f)
                            ) { Text(b.btnNo, fontSize = 18.sp) }
                        }
                    }
                }
            }

            // Parent Session Setup Card
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(b.setupHeading, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)

                    Text(b.timerLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(15, 30, 45, 60).forEach { mins ->
                            val selected = prefsState.timerMinutes == mins
                            OutlinedButton(
                                onClick = { applyTimerSetting(mins) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) KidGuardColors.Teal else Color.Transparent,
                                    contentColor = if (selected) Color.White else KidGuardColors.Navy
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("${mins}m", fontSize = 18.sp)
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customMinInput,
                            onValueChange = { customMinInput = it.filter(Char::isDigit).take(2) },
                            placeholder = { Text(b.customMinHint, fontSize = 18.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val num = customMinInput.toIntOrNull()
                                if (num == null || !SessionController.isTimerMinutesValid(num)) {
                                    setReplyAndSpeak(b.rangeError)
                                } else {
                                    customMinInput = ""
                                    applyTimerSetting(num)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal)
                        ) { Text(b.btnSet, fontSize = 18.sp) }
                    }

                    Text(b.breakLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5, 10, 15, 20).forEach { mins ->
                            val selected = prefsState.breakMinutes == mins
                            OutlinedButton(
                                onClick = { applyBreakSetting(mins) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) KidGuardColors.Teal else Color.Transparent,
                                    contentColor = if (selected) Color.White else KidGuardColors.Navy
                                ),
                                modifier = Modifier.weight(1f)
                            ) { Text("${mins}m", fontSize = 18.sp) }
                        }
                    }

                    Text(b.youtubeLinkLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = youtubeInput,
                            onValueChange = { youtubeInput = it },
                            placeholder = { Text(b.youtubeLinkHint, fontSize = 18.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                val updated = prefsState.copy(youtubeUrl = youtubeInput.trim())
                                prefsState = updated
                                PinSecurity.save(this@MainActivity, updated)
                            }
                        ) { Text(b.loadYoutubeBtn, fontSize = 18.sp) }
                    }

                    Button(
                        onClick = {
                            val updated = prefsState.copy(youtubeUrl = youtubeInput.trim())
                            prefsState = updated
                            PinSecurity.save(this@MainActivity, updated)
                            startSessionClicked()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    ) {
                        Text(b.startSessionBtn, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Today's Activity Card (Screen time & breaks only)
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(b.statusHeading, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(b.statUsageLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                            Text(
                                I18nStrings.formatDurationText(prefsState.usageMinutesToday, prefsState.effectiveLang),
                                fontSize = 19.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy
                            )
                        }
                        Column {
                            Text(b.statBreaksLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                            Text("${prefsState.breaksToday}", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                        }
                    }
                }
            }

            // Tappable Command Examples (highlighted prominently after 2 low-confidence failures)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (consecutiveFailures >= 2) KidGuardColors.CoralSoft else KidGuardColors.SurfaceWhite
                ),
                border = BorderStroke(
                    1.dp,
                    if (consecutiveFailures >= 2) KidGuardColors.Coral else KidGuardColors.BorderSubtle
                )
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        b.tryExamplesTitle,
                        fontSize = 18.sp,
                        color = if (consecutiveFailures >= 2) KidGuardColors.Navy else KidGuardColors.TextMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                    b.exampleCommands.forEach { cmd ->
                        OutlinedButton(
                            onClick = { processParentCommand(cmd, bypassConfidenceGate = true) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(cmd, fontSize = 18.sp, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ChildTabScreen(b: LangBundle) {
        val secs = ceil(sessionState.remainingSeconds).toInt().coerceAtLeast(0)
        val displaySecs = if (sessionState.phase == SessionPhase.IDLE || sessionState.phase == SessionPhase.STOPPED) {
            prefsState.timerMinutes * 60
        } else secs

        val showOverlayCard = sessionState.phase == SessionPhase.BLURRING ||
            sessionState.phase == SessionPhase.AWAITING_FIRST_APPROVAL ||
            sessionState.phase == SessionPhase.AWAITING_EXTENSION_DURATION ||
            sessionState.phase == SessionPhase.AWAITING_FULL_APPROVAL ||
            sessionState.phase == SessionPhase.BREAK

        Box(modifier = Modifier.fillMaxSize()) {
            // Layer 1: Child UI blurred gradually with Compose Modifier.blur (API 31+), keeps clearing after break ends
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(radius = sessionState.blurPx.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                    border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(b.childWatchingBadge, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Teal)
                            Text("Blur: ${sessionState.blurPercent}%", fontSize = 18.sp, color = KidGuardColors.TextMuted)
                        }
                        Text(
                            text = String.format(Locale.US, "%02d:%02d", displaySecs / 60, displaySecs % 60),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = KidGuardColors.Navy
                        )
                    }
                }

                // Embedded YouTube WebView player
                Card(
                    colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                    border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        YouTubeChildPlayer(youtubeUrl = prefsState.youtubeUrl)
                    }
                }

                // Child actions & demo speed fast-forward
                Card(
                    colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                    border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                SessionController.setPendingChildRequest(true)
                                setReplyAndSpeak(b.childRequestSpoken)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (sessionState.pendingChildRequest) b.childAskSent else b.childAskFiveBtn,
                                fontSize = 18.sp
                            )
                        }

                        Button(
                            onClick = {
                                if (sessionState.phase == SessionPhase.IDLE || sessionState.phase == SessionPhase.STOPPED) {
                                    beginChildSessionInternal()
                                }
                                val events = SessionController.fastForwardMinutes(10)
                                onSessionUpdated(SessionController.state, events)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Coral),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(b.childFastForwardBtn, fontSize = 18.sp)
                        }
                    }
                }
            }

            // Layer 2: Smooth frosted scrim + touch-locked voice-only approval / break card
            if (showOverlayCard) {
                val fraction = (sessionState.blurPx / SessionController.MAX_BLUR_PX).coerceIn(0f, 1f)
                val consumeTouchSource = remember { MutableInteractionSource() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(KidGuardColors.NavyDeep.copy(alpha = 0.25f + fraction * 0.65f))
                        .clickable(interactionSource = consumeTouchSource, indication = null) { }
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val isSecondStage = sessionState.extensionsUsed > 0 || !SessionController.canExtend()
                            val title = when (sessionState.phase) {
                                SessionPhase.BLURRING -> b.childBlurHint
                                SessionPhase.BREAK -> b.childBreakTitle
                                else -> b.childLockedTitle
                            }
                            val hint = when (sessionState.phase) {
                                SessionPhase.BLURRING -> if (!isSecondStage) b.firstApprovalPrompt else b.secondApprovalPrompt
                                SessionPhase.BREAK -> b.childBreakHint
                                SessionPhase.AWAITING_FIRST_APPROVAL -> b.firstApprovalPrompt
                                SessionPhase.AWAITING_EXTENSION_DURATION -> b.askContinueMinutesVoice
                                else -> b.secondApprovalPrompt
                            }
                            Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy, textAlign = TextAlign.Center)
                            Text(hint, fontSize = 18.sp, color = KidGuardColors.TextMuted, textAlign = TextAlign.Center)

                            if (sessionState.phase == SessionPhase.BREAK) {
                                val breakProgress = if (sessionState.totalPhaseSeconds > 0.0) {
                                    (sessionState.remainingSeconds / sessionState.totalPhaseSeconds).toFloat().coerceIn(0f, 1f)
                                } else 0f
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(124.dp)) {
                                    Canvas(modifier = Modifier.size(124.dp)) {
                                        drawArc(
                                            color = Color(0xFFE1E8F0),
                                            startAngle = 0f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            style = Stroke(width = 12f, cap = StrokeCap.Round)
                                        )
                                        drawArc(
                                            color = KidGuardColors.Teal,
                                            startAngle = -90f,
                                            sweepAngle = 360f * breakProgress,
                                            useCenter = false,
                                            style = Stroke(width = 12f, cap = StrokeCap.Round)
                                        )
                                    }
                                    Text(
                                        text = String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = KidGuardColors.Teal
                                    )
                                }
                            } else {
                                LinearProgressIndicator(
                                    progress = { (sessionState.blurPercent / 100f).coerceIn(0f, 1f) },
                                    color = KidGuardColors.Coral,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                )
                                Text(
                                    text = "${sessionState.blurPercent}%",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KidGuardColors.Teal
                                )
                                Text(
                                    text = b.listeningForParent,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = KidGuardColors.Coral,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = b.voiceprintBadge,
                                    fontSize = 16.sp,
                                    color = KidGuardColors.TextMuted,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingsTabScreen(b: LangBundle) {
        var voiceMenuOpen by androidx.compose.runtime.remember { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // System Overlay Permission Card
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(b.overlayPermTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                    Text(
                        if (hasOverlayPermission) b.overlayPermGranted else b.overlayPermMissing,
                        fontSize = 18.sp,
                        color = if (hasOverlayPermission) KidGuardColors.Teal else KidGuardColors.TextMuted
                    )
                    Button(
                        onClick = { openOverlayPermissionSettings() },
                        colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(b.grantOverlayBtn, fontSize = 18.sp) }
                }
            }

            // Voice Picker (filtered by language) + Speech Rate Slider
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(b.voiceSettingsHeading, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                    Text(b.voicePickerLabel, fontSize = 18.sp, color = KidGuardColors.TextMuted)

                    if (availableVoices.isEmpty()) {
                        Text(b.noVoiceNotice, fontSize = 18.sp, color = KidGuardColors.Coral)
                    } else {
                        Box {
                            val selectedLabel = availableVoices
                                .firstOrNull { it.name == prefsState.selectedVoiceName }
                                ?.name ?: b.voiceDefaultOption
                            OutlinedButton(
                                onClick = { voiceMenuOpen = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.VolumeUp, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(selectedLabel, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            DropdownMenu(expanded = voiceMenuOpen, onDismissRequest = { voiceMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(b.voiceDefaultOption, fontSize = 18.sp) },
                                    onClick = {
                                        voiceMenuOpen = false
                                        val updated = prefsState.copy(selectedVoiceName = "")
                                        prefsState = updated
                                        PinSecurity.save(this@MainActivity, updated)
                                    }
                                )
                                availableVoices.forEach { voice ->
                                    DropdownMenuItem(
                                        text = { Text("${voice.name} (${voice.locale})", fontSize = 18.sp) },
                                        onClick = {
                                            voiceMenuOpen = false
                                            val updated = prefsState.copy(selectedVoiceName = voice.name)
                                            prefsState = updated
                                            PinSecurity.save(this@MainActivity, updated)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = String.format(Locale.US, "Speech speed: %.1fx", prefsState.speechRate),
                        fontSize = 18.sp,
                        color = KidGuardColors.Navy
                    )
                    Slider(
                        value = prefsState.speechRate,
                        onValueChange = { rate ->
                            val updated = prefsState.copy(speechRate = rate)
                            prefsState = updated
                            PinSecurity.save(this@MainActivity, updated)
                        },
                        valueRange = 0.6f..1.5f,
                        colors = SliderDefaults.colors(thumbColor = KidGuardColors.Teal, activeTrackColor = KidGuardColors.Teal)
                    )

                    OutlinedButton(
                        onClick = { speakOutLoud(b.testVoiceSample) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(b.testVoiceBtn, fontSize = 18.sp) }
                }
            }

            // Demo Speed & Rules Card
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(b.rulesHeading, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)

                    Text("Demo speed", fontSize = 18.sp, color = KidGuardColors.TextMuted)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 10, 60).forEach { sp ->
                            val selected = prefsState.demoSpeed == sp
                            OutlinedButton(
                                onClick = {
                                    val updated = prefsState.copy(demoSpeed = sp)
                                    prefsState = updated
                                    PinSecurity.save(this@MainActivity, updated)
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) KidGuardColors.Coral else Color.Transparent,
                                    contentColor = if (selected) Color.White else KidGuardColors.Navy
                                ),
                                modifier = Modifier.weight(1f)
                            ) { Text("${sp}x", fontSize = 18.sp) }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(b.autoRestartLabel, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = prefsState.autoRestartAfterBreak,
                            onCheckedChange = { checked ->
                                val updated = prefsState.copy(autoRestartAfterBreak = checked)
                                prefsState = updated
                                PinSecurity.save(this@MainActivity, updated)
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(b.simNoiseLabel, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = prefsState.simulateNoise,
                            onCheckedChange = { checked ->
                                val updated = prefsState.copy(simulateNoise = checked)
                                prefsState = updated
                                PinSecurity.save(this@MainActivity, updated)
                            }
                        )
                    }
                }
            }

            // PIN & Experimental Parent Voice Check Card
            Card(
                colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
                border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(b.pinDataHeading, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                    Text(b.voiceprintBadge, fontSize = 18.sp, color = KidGuardColors.Coral, fontWeight = FontWeight.SemiBold)

                    if (prefsState.parentPitchHz > 0f) {
                        Text(
                            text = String.format(Locale.US, "Enrolled pitch: %.0f Hz", prefsState.parentPitchHz),
                            fontSize = 18.sp,
                            color = KidGuardColors.Teal
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !isEnrollingVoice,
                            onClick = {
                                if (!hasMicPermission()) {
                                    requestMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    return@OutlinedButton
                                }
                                isEnrollingVoice = true
                                Thread {
                                    val hz = VoicePitchCheck.captureParentBaselinePitchHz()
                                    runOnUiThread {
                                        isEnrollingVoice = false
                                        if (hz != null) {
                                            val updated = prefsState.copy(parentPitchHz = hz)
                                            prefsState = updated
                                            PinSecurity.save(this@MainActivity, updated)
                                        }
                                    }
                                }.start()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isEnrollingVoice) b.listening else b.enrollVoiceBtn, fontSize = 18.sp)
                        }

                        if (prefsState.parentPitchHz > 0f) {
                            OutlinedButton(
                                onClick = {
                                    val updated = prefsState.copy(parentPitchHz = 0f)
                                    prefsState = updated
                                    PinSecurity.save(this@MainActivity, updated)
                                }
                            ) { Text(b.clearVoiceBtn, fontSize = 18.sp) }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            pinVerifyRequest = PinVerifyRequest(b.pinModalReasonDefault) {
                                pinSetupCancelable = true
                                showPinSetupModal = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(b.changePinBtn, fontSize = 18.sp) }

                    Button(
                        onClick = { showResetConfirmDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Danger),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(b.pinForgotBtn, fontSize = 18.sp) }
                }
            }
        }
    }
}

@Composable
private fun PermissionRequestScreen(
    b: LangBundle,
    hasOverlay: Boolean,
    hasMic: Boolean,
    onGrantOverlay: () -> Unit,
    onGrantMic: () -> Unit,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KidGuardColors.OffWhite)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = KidGuardColors.Coral, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(12.dp))
            Text(b.permScreenTitle, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
        }

        Text(b.permScreenDesc, fontSize = 18.sp, color = KidGuardColors.TextMuted)

        Card(
            colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
            border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(b.permOverlayTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                Text(b.permOverlayDesc, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                if (hasOverlay) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = KidGuardColors.Teal)
                        Spacer(Modifier.width(6.dp))
                        Text(b.permGrantedBadge, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Teal)
                    }
                } else {
                    Button(
                        onClick = onGrantOverlay,
                        colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(b.grantOverlayBtn, fontSize = 18.sp) }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = KidGuardColors.SurfaceWhite),
            border = BorderStroke(1.dp, KidGuardColors.BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(b.permMicTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Navy)
                Text(b.permMicDesc, fontSize = 18.sp, color = KidGuardColors.TextMuted)
                if (hasMic) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = KidGuardColors.Teal)
                        Spacer(Modifier.width(6.dp))
                        Text(b.permGrantedBadge, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = KidGuardColors.Teal)
                    }
                } else {
                    Button(
                        onClick = onGrantMic,
                        colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Navy),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(b.micRetryBtn, fontSize = 18.sp) }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onContinue,
            colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Coral),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) { Text(b.permContinueBtn, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PinSetupDialog(
    b: LangBundle,
    cancelable: Boolean,
    onSave: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    var pinInput by androidx.compose.runtime.remember { mutableStateOf("") }
    var errorMsg by androidx.compose.runtime.remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (cancelable) onDismiss() },
        icon = { Icon(Icons.Filled.Lock, contentDescription = null, tint = KidGuardColors.Teal) },
        title = { Text(b.pinSetupTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(b.pinSetupDesc, fontSize = 18.sp)
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter(Char::isDigit).take(4) },
                    placeholder = { Text(b.pinPlaceholder, fontSize = 18.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, fontSize = 18.sp, color = KidGuardColors.Danger)
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                onClick = {
                    if (!onSave(pinInput)) {
                        errorMsg = b.pinPlaceholder
                    }
                }
            ) { Text(b.pinSaveBtn, fontSize = 18.sp) }
        },
        dismissButton = {
            if (cancelable) {
                TextButton(onClick = onDismiss) { Text(b.btnCancel, fontSize = 18.sp) }
            }
        }
    )
}

@Composable
private fun PinVerifyDialog(
    b: LangBundle,
    lang: String,
    reason: String,
    onVerifyAttempt: (String) -> PinAttemptOutcome,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit,
    onForgotPin: () -> Unit
) {
    var pinInput by androidx.compose.runtime.remember { mutableStateOf("") }
    var errorMsg by androidx.compose.runtime.remember { mutableStateOf("") }
    var lockSecondsLeft by androidx.compose.runtime.remember { mutableIntStateOf(0) }

    LaunchedEffect(lockSecondsLeft) {
        while (lockSecondsLeft > 0) {
            delay(1000L)
            val next = lockSecondsLeft - 1
            lockSecondsLeft = next
            errorMsg = if (next > 0) I18nStrings.pinLockedError(lang, next) else ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null, tint = KidGuardColors.Navy) },
        title = { Text(b.pinModalTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(reason, fontSize = 18.sp)
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter(Char::isDigit).take(4) },
                    placeholder = { Text(b.pinPlaceholder, fontSize = 18.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg.isNotBlank()) {
                    Text(errorMsg, fontSize = 18.sp, color = KidGuardColors.Danger)
                }
                TextButton(onClick = onForgotPin) {
                    Text(b.pinForgotBtn, fontSize = 18.sp, color = KidGuardColors.Danger)
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = KidGuardColors.Teal),
                enabled = lockSecondsLeft <= 0,
                onClick = {
                    val outcome = onVerifyAttempt(pinInput)
                    if (outcome.allowed) {
                        onSuccess()
                    } else {
                        lockSecondsLeft = outcome.lockedRemainingSeconds
                        errorMsg = if (outcome.lockedRemainingSeconds > 0) {
                            I18nStrings.pinLockedError(lang, outcome.lockedRemainingSeconds)
                        } else {
                            I18nStrings.pinWrongError(lang, outcome.attemptsLeft)
                        }
                    }
                }
            ) { Text(b.btnVerify, fontSize = 18.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(b.btnCancel, fontSize = 18.sp) }
        }
    )
}
