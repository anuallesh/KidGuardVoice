package com.kidguard.voice

data class LangBundle(
    val code: String,
    val displayName: String,
    val appSubtitle: String,
    val tabParent: String,
    val tabChild: String,
    val tabSettings: String,
    val tapToSpeak: String,
    val listening: String,
    val speaking: String,
    val transcriptLabel: String,
    val transcriptEmpty: String,
    val commandHint: String,
    val send: String,
    val replyLabel: String,
    val initialReply: String,
    val setupHeading: String,
    val timerLabel: String,
    val customMinHint: String,
    val breakLabel: String,
    val extensionLabel: String,
    val youtubeLinkLabel: String,
    val youtubeLinkHint: String,
    val loadYoutubeBtn: String,
    val startSessionBtn: String,
    val statusIdle: String,
    val statusStopped: String,
    val btnContinue: String,
    val btnBreak: String,
    val btnStop: String,
    val btnYes: String,
    val btnNo: String,
    val btnSet: String,
    val btnVerify: String,
    val btnCancel: String,
    val gentleChildBlurLine: String,
    val firstApprovalPrompt: String,
    val askContinueMinutes: String,
    val askContinueMinutesVoice: String,
    val secondApprovalPrompt: String,
    val extensionCapReached: String,
    val breakEndedPrompt: String,
    val childRequestTitle: String,
    val childRequestSpoken: String,
    val childRequestApproved: String,
    val childRequestDeclined: String,
    val rangeError: String,
    val stoppedReply: String,
    val lowConfidenceError: String,
    val overlayLowConfidence: String,
    val silenceTimeoutError: String,
    val unknownIntentError: String,
    val echoCancelled: String,
    val repeatFallback: String,
    val listeningForParent: String,
    val waitingForParent: String,
    val pleaseAskParent: String,
    val pleaseEnterPinToUnlock: String,
    val micUnavailablePinHint: String,
    val tryExamplesTitle: String,
    val exampleCommands: List<String>,
    val statusHeading: String,
    val statUsageLabel: String,
    val statBreaksLabel: String,
    val childWatchingBadge: String,
    val childBreakTitle: String,
    val childBreakHint: String,
    val childBlurHint: String,
    val childLockedTitle: String,
    val childLockedHint: String,
    val childAskFiveBtn: String,
    val childAskSent: String,
    val childFastForwardBtn: String,
    val pinSetupTitle: String,
    val pinSetupDesc: String,
    val pinPlaceholder: String,
    val pinSaveBtn: String,
    val pinModalTitle: String,
    val pinModalReasonDefault: String,
    val pinForgotBtn: String,
    val permScreenTitle: String,
    val permScreenDesc: String,
    val permOverlayTitle: String,
    val permOverlayDesc: String,
    val permMicTitle: String,
    val permMicDesc: String,
    val permGrantedBadge: String,
    val permContinueBtn: String,
    val micDeniedTitle: String,
    val micDeniedDesc: String,
    val micRetryBtn: String,
    val overlayPermTitle: String,
    val overlayPermGranted: String,
    val overlayPermMissing: String,
    val grantOverlayBtn: String,
    val voiceSettingsHeading: String,
    val voicePickerLabel: String,
    val voiceDefaultOption: String,
    val noVoiceNotice: String,
    val testVoiceBtn: String,
    val testVoiceSample: String,
    val rulesHeading: String,
    val autoRestartLabel: String,
    val simNoiseLabel: String,
    val pinDataHeading: String,
    val changePinBtn: String,
    val micPermissionNeeded: String,
    val voiceprintBadge: String,
    val enrollVoiceBtn: String,
    val clearVoiceBtn: String
)

object I18nStrings {
    const val LANG_AUTO = "auto"
    const val LANG_EN = "en-IN"
    const val LANG_HI = "hi-IN"
    const val LANG_TE = "te-IN"

    private val en = LangBundle(
        code = LANG_EN,
        displayName = "English",
        appSubtitle = "Voice-first screen time guardian",
        tabParent = "Parent",
        tabChild = "Child",
        tabSettings = "Settings",
        tapToSpeak = "Tap to Speak",
        listening = "Listening… speak now",
        speaking = "Speaking…",
        transcriptLabel = "You said",
        transcriptEmpty = "Tap the mic and ask naturally in English, Hindi, or Telugu.",
        commandHint = "Type a command (e.g. \"Set timer 30 minutes\")",
        send = "Send",
        replyLabel = "KidGuard Reply",
        initialReply = "Ready when you are. Set a timer or tap the mic to speak.",
        setupHeading = "Session Setup",
        timerLabel = "Session timer (10–90 min)",
        customMinHint = "Custom min (10–90)",
        breakLabel = "Break length",
        extensionLabel = "Extension (default 20 min, max 2)",
        youtubeLinkLabel = "Safe YouTube link for Aarav",
        youtubeLinkHint = "Paste YouTube link or leave safe default",
        loadYoutubeBtn = "Load Video",
        startSessionBtn = "Start session and hand phone to Aarav",
        statusIdle = "No active session · Ready to set session timer",
        statusStopped = "Session stopped · Phone unlocked",
        btnContinue = "Continue",
        btnBreak = "Break",
        btnStop = "Stop & Unlock",
        btnYes = "Yes",
        btnNo = "No",
        btnSet = "Set",
        btnVerify = "Verify",
        btnCancel = "Cancel",
        gentleChildBlurLine = "Time for a break soon, Aarav.",
        firstApprovalPrompt = "Continue or break?",
        askContinueMinutes = "How many minutes would you like to continue? Say a number or tap below.",
        askContinueMinutesVoice = "How many minutes?",
        secondApprovalPrompt = "Continue, break, or stop?",
        extensionCapReached = "Maximum extensions reached. Please choose break or stop.",
        breakEndedPrompt = "Break is over. Would you like to start a new session?",
        childRequestTitle = "Aarav is asking for 5 more minutes",
        childRequestSpoken = "Aarav is asking for 5 more minutes. Say yes or no.",
        childRequestApproved = "Approved. Added 5 minutes for Aarav.",
        childRequestDeclined = "Request declined. Keeping the current session timer.",
        rangeError = "Please choose between 10 and 90 minutes.",
        stoppedReply = "Session stopped and phone unlocked.",
        lowConfidenceError = "I didn't catch that. Please try again, a bit closer to the phone.",
        overlayLowConfidence = "I didn't catch that, please say continue or break",
        silenceTimeoutError = "I didn't hear anything. Tap the mic to try again.",
        unknownIntentError = "I can help with usage, timer, break length, continue, break, or stop.",
        echoCancelled = "Okay, cancelled. Nothing was changed.",
        repeatFallback = "No previous reply to repeat yet.",
        listeningForParent = "Listening for the parent...",
        waitingForParent = "Waiting for a parent",
        pleaseAskParent = "Please ask a parent",
        pleaseEnterPinToUnlock = "Please enter the PIN to unlock",
        micUnavailablePinHint = "Voice unavailable — enter PIN to choose Continue or Break",
        tryExamplesTitle = "Try tapping one of these commands:",
        exampleCommands = listOf(
            "Set timer 30 minutes",
            "How long did Aarav use the phone today?",
            "Set break length 15 minutes",
            "Continue 20 minutes"
        ),
        statusHeading = "Today's Activity",
        statUsageLabel = "Usage today",
        statBreaksLabel = "Breaks",
        childWatchingBadge = "Aarav is watching",
        childBreakTitle = "Break Time, Aarav",
        childBreakHint = "Look at something far away and stretch your arms.",
        childBlurHint = "Time is almost up — gently blurring screen…",
        childLockedTitle = "Waiting for Parent",
        childLockedHint = "Screen paused softly. Ask Amma or Nanna to speak to continue, take a break, or unlock.",
        childAskFiveBtn = "Ask for 5 more minutes",
        childAskSent = "Asked parent for 5 more min",
        childFastForwardBtn = "Fast-forward 10 min",
        pinSetupTitle = "Create 4-Digit Parent PIN",
        pinSetupDesc = "Stored on-device as a SHA-256 hash. Required to stop, restart, or change settings.",
        pinPlaceholder = "Enter 4 digits",
        pinSaveBtn = "Save PIN",
        pinModalTitle = "Enter Parent PIN",
        pinModalReasonDefault = "Enter Parent PIN to unlock, restart, or edit settings.",
        pinForgotBtn = "Forgot PIN: reset app data",
        permScreenTitle = "Guardian Permissions",
        permScreenDesc = "KidGuard Voice keeps all data on your device and needs two permissions to run voice controls and gradual screen blur.",
        permOverlayTitle = "Display Over Other Apps",
        permOverlayDesc = "Allows the 60-second gradual blur overlay to appear smoothly over YouTube or any open app.",
        permMicTitle = "Microphone (Voice Control)",
        permMicDesc = "Lets parents manage timers and approvals hands-free in English, Hindi, or Telugu.",
        permGrantedBadge = "Granted",
        permContinueBtn = "Continue to KidGuard Voice",
        micDeniedTitle = "Microphone Permission Denied",
        micDeniedDesc = "Voice input is disabled. You can grant Microphone access below, or use the command box and PIN fallback anytime.",
        micRetryBtn = "Grant Microphone",
        overlayPermTitle = "System Screen Blur (Over Other Apps)",
        overlayPermGranted = "Active: Gradual blur works over YouTube and all apps.",
        overlayPermMissing = "Grant Display Over Other Apps to blur over YouTube and other apps.",
        grantOverlayBtn = "Grant Overlay Permission",
        voiceSettingsHeading = "Voice & Speech Output",
        voicePickerLabel = "Voice (filtered by language)",
        voiceDefaultOption = "System default voice",
        noVoiceNotice = "No dedicated TTS voice installed on this device for this language; replies always display in large text.",
        testVoiceBtn = "Test voice",
        testVoiceSample = "Hello! KidGuard Voice is ready to help manage screen time calmly.",
        rulesHeading = "Demo Speed & Rules",
        autoRestartLabel = "Auto-start timer after break ends",
        simNoiseLabel = "Simulate low confidence (< 0.6)",
        pinDataHeading = "PIN & Security",
        changePinBtn = "Change 4-Digit Parent PIN",
        micPermissionNeeded = "Microphone permission was denied. Enter PIN fallback or grant mic access.",
        voiceprintBadge = "Experimental: not a security guarantee",
        enrollVoiceBtn = "Enroll parent voice (3s, Experimental)",
        clearVoiceBtn = "Clear voice"
    )

    private val hi = LangBundle(
        code = LANG_HI,
        displayName = "हिन्दी",
        appSubtitle = "आवाज़ से चलने वाला स्क्रीन-टाइम रक्षक",
        tabParent = "पेरेंट",
        tabChild = "बच्चा",
        tabSettings = "सेटिंग्स",
        tapToSpeak = "बोलने के लिए दबाएं",
        listening = "सुन रहा हूँ… अब बोलें",
        speaking = "बोल रहा हूँ…",
        transcriptLabel = "आपने कहा",
        transcriptEmpty = "माइक दबाएं और हिंदी, तेलुगु या अंग्रेज़ी में बोलें।",
        commandHint = "कमांड लिखें (जैसे \"टाइमर 30 मिनट कर दो\")",
        send = "भेजें",
        replyLabel = "KidGuard का जवाब",
        initialReply = "मैं तैयार हूँ। टाइमर सेट करें या बोलने के लिए माइक दबाएं।",
        setupHeading = "सेशन सेटअप",
        timerLabel = "सेशन टाइमर (10–90 मिनट)",
        customMinHint = "अन्य मिनट (10–90)",
        breakLabel = "ब्रेक की अवधि",
        extensionLabel = "एक्सटेंशन (डिफ़ॉल्ट 20 मिनट, अधिकतम 2)",
        youtubeLinkLabel = "आरव के लिए सुरक्षित YouTube लिंक",
        youtubeLinkHint = "YouTube लिंक पेस्ट करें या डिफ़ॉल्ट रखें",
        loadYoutubeBtn = "वीडियो लोड करें",
        startSessionBtn = "सेशन शुरू करें और फोन आरव को दें",
        statusIdle = "कोई सक्रिय सेशन नहीं · सेशन टाइमर सेट करने के लिए तैयार",
        statusStopped = "सेशन बंद · फोन अनलॉक है",
        btnContinue = "जारी रखें",
        btnBreak = "ब्रेक",
        btnStop = "बंद और अनलॉक",
        btnYes = "हाँ",
        btnNo = "नहीं",
        btnSet = "सेट करें",
        btnVerify = "सत्यापित करें",
        btnCancel = "रद्द करें",
        gentleChildBlurLine = "आरव, अब थोड़ी देर में ब्रेक का समय होने वाला है।",
        firstApprovalPrompt = "जारी रखें या ब्रेक दें?",
        askContinueMinutes = "कितने मिनट और जारी रखना है? संख्या बोलें या नीचे चुनें।",
        askContinueMinutesVoice = "कितने मिनट?",
        secondApprovalPrompt = "जारी रखें, ब्रेक दें या बंद करें?",
        extensionCapReached = "अधिकतम एक्सटेंशन पूरे हो चुके हैं। कृपया ब्रेक या स्टॉप चुनें।",
        breakEndedPrompt = "ब्रेक पूरा हुआ। क्या नया सेशन शुरू करें?",
        childRequestTitle = "आरव 5 मिनट और मांग रहा है",
        childRequestSpoken = "आरव 5 मिनट और मांग रहा है। हाँ या नहीं बोलें।",
        childRequestApproved = "मंज़ूरी मिल गई। आरव को 5 मिनट और दिए गए।",
        childRequestDeclined = "अनुरोध अस्वीकार किया गया। मौजूदा सेशन टाइमर जारी है।",
        rangeError = "कृपया 10 से 90 मिनट के बीच चुनें।",
        stoppedReply = "सेशन बंद कर दिया गया और फोन अनलॉक हो गया।",
        lowConfidenceError = "मुझे ठीक से सुनाई नहीं दिया। कृपया फोन के थोड़ा पास आकर फिर से बोलें।",
        overlayLowConfidence = "ठीक से सुनाई नहीं दिया, कृपया जारी रखें या ब्रेक बोलें",
        silenceTimeoutError = "कुछ सुनाई नहीं दिया। फिर से बोलने के लिए माइक दबाएं।",
        unknownIntentError = "मैं उपयोग समय, टाइमर, ब्रेक, जारी रखने या बंद करने में मदद कर सकता हूँ।",
        echoCancelled = "ठीक है, रद्द कर दिया गया। कोई बदलाव नहीं हुआ।",
        repeatFallback = "दोहराने के लिए अभी कोई पिछला जवाब नहीं है।",
        listeningForParent = "पेरेंट की आवाज़ सुन रहा हूँ…",
        waitingForParent = "पेरेंट का इंतज़ार है",
        pleaseAskParent = "कृपया मम्मी या पापा से बोलने को कहें",
        pleaseEnterPinToUnlock = "अनलॉक करने के लिए कृपया पिन दर्ज करें",
        micUnavailablePinHint = "आवाज़ उपलब्ध नहीं — आगे चुनने के लिए पिन दर्ज करें",
        tryExamplesTitle = "इनमें से कोई कमांड दबाकर देखें:",
        exampleCommands = listOf(
            "टाइमर 30 मिनट कर दो",
            "आज आरव ने फोन कितनी देर चलाया?",
            "ब्रेक का समय 15 मिनट कर दो",
            "20 मिनट और जारी रखो"
        ),
        statusHeading = "आज की गतिविधि",
        statUsageLabel = "आज का उपयोग",
        statBreaksLabel = "ब्रेक",
        childWatchingBadge = "आरव देख रहा है",
        childBreakTitle = "ब्रेक का समय, आरव",
        childBreakHint = "थोड़ी देर दूर देखें और आंखों को आराम दें।",
        childBlurHint = "समय पूरा होने वाला है — स्क्रीन धीरे-धीरे धुंधली हो रही है…",
        childLockedTitle = "पेरेंट की अनुमति का इंतज़ार",
        childLockedHint = "स्क्रीन रोक दी गई है। मम्मी या पापा से बोलकर जारी रखने या ब्रेक देने को कहें।",
        childAskFiveBtn = "5 मिनट और मांगें",
        childAskSent = "5 मिनट और मांगने का अनुरोध भेजा गया",
        childFastForwardBtn = "10 मिनट आगे बढ़ाएं",
        pinSetupTitle = "4 अंकों का पेरेंट पिन बनाएं",
        pinSetupDesc = "यह केवल आपके फोन में SHA-256 हैश के रूप में सुरक्षित रहता है।",
        pinPlaceholder = "4 अंक लिखें",
        pinSaveBtn = "पिन सेव करें",
        pinModalTitle = "पेरेंट पिन दर्ज करें",
        pinModalReasonDefault = "रीस्टार्ट, अनलॉक या सेटिंग्स बदलने के लिए पेरेंट पिन डालें।",
        pinForgotBtn = "पिन भूल गए: ऐप डेटा रीसेट करें",
        permScreenTitle = "अनुमतियां (Permissions)",
        permScreenDesc = "KidGuard Voice सारा डेटा आपके फोन पर ही रखता है और स्क्रीन ब्लर व आवाज़ के लिए इन अनुमतियों की ज़रूरत है।",
        permOverlayTitle = "अन्य ऐप्स के ऊपर दिखाएं",
        permOverlayDesc = "समय समाप्त होने पर YouTube व अन्य ऐप्स के ऊपर 60 सेकंड में धीरे-धीरे स्क्रीन धुंधली करता है।",
        permMicTitle = "माइक्रोफ़ोन (आवाज़ नियंत्रण)",
        permMicDesc = "हिंदी, तेलुगु या अंग्रेज़ी में बिना छुए बोलकर टाइमर नियंत्रित करें।",
        permGrantedBadge = "स्वीकृत",
        permContinueBtn = "KidGuard Voice में जाएं",
        micDeniedTitle = "माइक्रोफ़ोन अनुमति अस्वीकृत",
        micDeniedDesc = "आवाज़ इनपुट बंद है। आप नीचे अनुमति दे सकते हैं या टेक्स्ट/पिन का उपयोग कर सकते हैं।",
        micRetryBtn = "माइक्रोफ़ोन चालू करें",
        overlayPermTitle = "सिस्टम स्क्रीन ब्लर (अन्य ऐप्स के ऊपर)",
        overlayPermGranted = "सक्रिय: YouTube व अन्य ऐप्स के ऊपर भी धीरे-धीरे ब्लर दिखेगा।",
        overlayPermMissing = "अन्य ऐप्स के ऊपर दिखाने की अनुमति दें।",
        grantOverlayBtn = "ओवरले अनुमति दें",
        voiceSettingsHeading = "आवाज़ और बोलने की सेटिंग",
        voicePickerLabel = "आवाज़ चुनें (भाषा अनुसार)",
        voiceDefaultOption = "सिस्टम डिफ़ॉल्ट आवाज़",
        noVoiceNotice = "इस भाषा के लिए डिवाइस में अलग आवाज़ नहीं मिली; जवाब बड़े अक्षरों में दिखेंगे।",
        testVoiceBtn = "आवाज़ जांचें",
        testVoiceSample = "नमस्ते! KidGuard Voice स्क्रीन समय को शांत तरीके से संभालने के लिए तैयार है।",
        rulesHeading = "डेमो स्पीड और नियम",
        autoRestartLabel = "ब्रेक खत्म होने पर टाइमर अपने आप शुरू करें",
        simNoiseLabel = "कम कॉन्फिडेंस (< 0.6) सिमुलेट करें",
        pinDataHeading = "पिन और सुरक्षा",
        changePinBtn = "4 अंकों का पेरेंट पिन बदलें",
        micPermissionNeeded = "माइक्रोफ़ोन अनुमति नहीं मिली। पिन दर्ज करें या अनुमति दें।",
        voiceprintBadge = "प्रायोगिक: यह सुरक्षा गारंटी नहीं है (Experimental)",
        enrollVoiceBtn = "पेरेंट आवाज़ रिकॉर्ड करें (3से, प्रायोगिक)",
        clearVoiceBtn = "आवाज़ हटाएं"
    )

    private val te = LangBundle(
        code = LANG_TE,
        displayName = "తెలుగు",
        appSubtitle = "మాటతో నడిచే స్క్రీన్ టైమ్ సంరక్షకుడు",
        tabParent = "తల్లిదండ్రులు",
        tabChild = "పిల్లలు",
        tabSettings = "సెట్టింగ్స్",
        tapToSpeak = "మాట్లాడటానికి నొక్కండి",
        listening = "వింటున్నాను… ఇప్పుడు మాట్లాడండి",
        speaking = "చెబుతున్నాను…",
        transcriptLabel = "మీరు చెప్పింది",
        transcriptEmpty = "మైక్ నొక్కి తెలుగు, హిందీ లేదా ఇంగ్లీష్‌లో మాట్లాడండి.",
        commandHint = "ఆదేశం టైప్ చేయండి (ఉదా: \"టైమర్ 30 నిమిషాలు పెట్టు\")",
        send = "పంపండి",
        replyLabel = "KidGuard సమాధానం",
        initialReply = "నేను సిద్ధంగా ఉన్నాను. టైమర్ పెట్టండి లేదా మాట్లాడటానికి మైక్ నొక్కండి.",
        setupHeading = "సెషన్ సెటప్",
        timerLabel = "సెషన్ టైమర్ (10–90 నిమిషాలు)",
        customMinHint = "ఇతర నిమిషాలు (10–90)",
        breakLabel = "విరామ సమయం (బ్రేక్)",
        extensionLabel = "పొడిగింపు (సాధారణంగా 20 నిమిషాలు, గరిష్టంగా 2)",
        youtubeLinkLabel = "ఆరవ్ కోసం సురక్షిత YouTube లింక్",
        youtubeLinkHint = "YouTube లింక్ పేస్ట్ చేయండి లేదా డిఫాల్ట్ ఉంచండి",
        loadYoutubeBtn = "వీడియో లోడ్ చేయి",
        startSessionBtn = "సెషన్ ప్రారంభించి ఆరవ్‌కు ఫోన్ ఇవ్వండి",
        statusIdle = "సెషన్ నడవడం లేదు · సెషన్ టైమర్ పెట్టడానికి సిద్ధం",
        statusStopped = "సెషన్ ఆగింది · ఫోన్ అన్‌లాక్ అయింది",
        btnContinue = "కొనసాగించు",
        btnBreak = "బ్రేక్",
        btnStop = "ఆపు & అన్‌లాక్",
        btnYes = "అవును",
        btnNo = "కాదు",
        btnSet = "సెట్ చేయి",
        btnVerify = "నిర్ధారించు",
        btnCancel = "రద్దు చేయి",
        gentleChildBlurLine = "ఆరవ్, కాసేపట్లో బ్రేక్ సమయం అవుతుంది.",
        firstApprovalPrompt = "కొనసాగించాలా లేక బ్రేక్ ఇవ్వాలా?",
        askContinueMinutes = "ఎన్ని నిమిషాలు కొనసాగించాలి? సంఖ్య చెప్పండి లేదా కింద నొక్కండి.",
        askContinueMinutesVoice = "ఎన్ని నిమిషాలు?",
        secondApprovalPrompt = "కొనసాగించాలా, బ్రేక్ ఇవ్వాలా, ఆపాలా?",
        extensionCapReached = "గరిష్ట పొడిగింపులు పూర్తయ్యాయి. దయచేసి బ్రేక్ లేదా ఆపు ఎంచుకోండి.",
        breakEndedPrompt = "బ్రేక్ పూర్తయింది. కొత్త సెషన్ ప్రారంభించాలా?",
        childRequestTitle = "ఆరవ్ మరో 5 నిమిషాలు అడుగుతున్నాడు",
        childRequestSpoken = "ఆరవ్ మరో 5 నిమిషాలు అడుగుతున్నాడు. అవును లేదా కాదు చెప్పండి.",
        childRequestApproved = "అనుమతి ఇచ్చాము. ఆరవ్‌కు 5 నిమిషాలు జోడించబడ్డాయి.",
        childRequestDeclined = "అభ్యర్థన తిరస్కరించబడింది. ప్రస్తుత సెషన్ టైమర్ కొనసాగుతోంది.",
        rangeError = "దయచేసి 10 నుండి 90 నిమిషాల మధ్య ఎంచుకోండి.",
        stoppedReply = "సెషన్ ఆపబడింది మరియు ఫోన్ అన్‌లాక్ అయింది.",
        lowConfidenceError = "సరిగ్గా వినిపించలేదు. దయచేసి ఫోన్ దగ్గరగా మళ్ళీ చెప్పండి.",
        overlayLowConfidence = "సరిగ్గా వినిపించలేదు, కొనసాగించు లేదా బ్రేక్ అని చెప్పండి",
        silenceTimeoutError = "ఏమీ వినిపించలేదు. మళ్ళీ ప్రయత్నించడానికి మైక్ నొక్కండి.",
        unknownIntentError = "నేను వాడకం సమయం, టైమర్, బ్రేక్, కొనసాగింపు లేదా ఆపడంలో సహాయం చేయగలను.",
        echoCancelled = "సరే, రద్దు చేయబడింది. ఏ మార్పు చేయలేదు.",
        repeatFallback = "మళ్ళీ చెప్పడానికి మునుపటి సమాధానం లేదు.",
        listeningForParent = "తల్లిదండ్రుల మాట కోసం వింటున్నాను…",
        waitingForParent = "తల్లిదండ్రుల కోసం వేచి ఉంది",
        pleaseAskParent = "దయచేసి అమ్మ లేదా నాన్నను మాట్లాడమని చెప్పండి",
        pleaseEnterPinToUnlock = "అన్‌లాక్ చేయడానికి దయచేసి పిన్ నమోదు చేయండి",
        micUnavailablePinHint = "వాయిస్ అందుబాటులో లేదు — కొనసాగించాలా బ్రేక్ ఇవ్వాలా ఎంచుకోవడానికి పిన్ నమోదు చేయండి",
        tryExamplesTitle = "వీటిలో ఒక ఆదేశాన్ని నొక్కి ప్రయత్నించండి:",
        exampleCommands = listOf(
            "టైమర్ 30 నిమిషాలు పెట్టు",
            "ఈరోజు ఆరవ్ ఫోన్ ఎంత సేపు వాడాడు?",
            "విరామ సమయం 15 నిమిషాలు పెట్టు",
            "20 నిమిషాలు కొనసాగించు"
        ),
        statusHeading = "ఈరోజు వినియోగం",
        statUsageLabel = "ఈరోజు వాడకం",
        statBreaksLabel = "బ్రేకులు",
        childWatchingBadge = "ఆరవ్ చూస్తున్నాడు",
        childBreakTitle = "బ్రేక్ సమయం, ఆరవ్",
        childBreakHint = "కొద్దిసేపు దూరంగా చూసి కళ్ళకు విశ్రాంతి ఇవ్వు.",
        childBlurHint = "సమయం అయిపోతోంది — స్క్రీన్ మెల్లగా మసకబారుతోంది…",
        childLockedTitle = "తల్లిదండ్రుల కోసం వేచి ఉంది",
        childLockedHint = "స్క్రీన్ ఆగింది. మాట్లాడి కొనసాగించడానికి లేదా బ్రేక్ ఇవ్వడానికి అమ్మ లేదా నాన్నను అడగండి.",
        childAskFiveBtn = "మరో 5 నిమిషాలు అడగండి",
        childAskSent = "5 నిమిషాల అభ్యర్థన పంపబడింది",
        childFastForwardBtn = "10 నిమిషాలు ముందుకు జరుపు",
        pinSetupTitle = "4-అంకెల పేరెంట్ పిన్ సెట్ చేయండి",
        pinSetupDesc = "ఇది మీ ఫోన్‌లోనే SHA-256 హ్యాష్‌గా భద్రపరచబడుతుంది.",
        pinPlaceholder = "4 అంకెలు నమోదు చేయండి",
        pinSaveBtn = "పిన్ సేవ్ చేయి",
        pinModalTitle = "పేరెంట్ పిన్ నమోదు చేయండి",
        pinModalReasonDefault = "ఆపడానికి, మళ్ళీ ప్రారంభించడానికి లేదా సెట్టింగ్స్ మార్చడానికి పిన్ నమోదు చేయండి.",
        pinForgotBtn = "పిన్ మర్చిపోయారా: యాప్ డేటా రీసెట్ చేయండి",
        permScreenTitle = "అవసరమైన అనుమతులు",
        permScreenDesc = "KidGuard Voice డేటా మొత్తం మీ ఫోన్‌లోనే ఉంటుంది. వాయిస్ మరియు మెల్లగా స్క్రీన్ బ్లర్ కోసం ఈ రెండు అనుమతులు ఇవ్వండి.",
        permOverlayTitle = "ఇతర యాప్‌ల పైన చూపించు (Overlay)",
        permOverlayDesc = "సమయం ముగిసినప్పుడు YouTube పైన కూడా 60 సెకన్లలో మెల్లగా స్క్రీన్ బ్లర్ చేస్తుంది.",
        permMicTitle = "మైక్రోఫోన్ (వాయిస్ నియంత్రణ)",
        permMicDesc = "తెలుగు, హిందీ లేదా ఇంగ్లీష్‌లో మాటతో టైమర్ నిర్వహించండి.",
        permGrantedBadge = "అనుమతి ఉంది",
        permContinueBtn = "KidGuard Voice లోకి వెళ్ళండి",
        micDeniedTitle = "మైక్రోఫోన్ అనుమతి నిరాకరించబడింది",
        micDeniedDesc = "వాయిస్ ఇన్‌పుట్ ఆపబడింది. కింద మైక్ అనుమతి ఇవ్వండి లేదా టెక్స్ట్/పిన్ వాడండి.",
        micRetryBtn = "మైక్రోఫోన్ అనుమతి ఇవ్వు",
        overlayPermTitle = "సిస్టమ్ స్క్రీన్ బ్లర్ (ఇతర యాప్‌ల పైన)",
        overlayPermGranted = "సక్రియంగా ఉంది: YouTube పైన కూడా మెల్లగా స్క్రీన్ బ్లర్ అవుతుంది.",
        overlayPermMissing = "ఇతర యాప్‌ల పైన చూపడానికి అనుమతి ఇవ్వండి.",
        grantOverlayBtn = "ఓవర్‌లే అనుమతి ఇవ్వు",
        voiceSettingsHeading = "వాయిస్ మరియు స్పీచ్ సెట్టింగ్స్",
        voicePickerLabel = "వాయిస్ ఎంచుకోండి (భాష ప్రకారం)",
        voiceDefaultOption = "డిఫాల్ట్ సిస్టమ్ వాయిస్",
        noVoiceNotice = "ఈ భాషకు వాయిస్ అందుబాటులో లేదు; సమాధానాలు పెద్ద అక్షరాలలో కనిపిస్తాయి.",
        testVoiceBtn = "వాయిస్ పరీక్షించు",
        testVoiceSample = "నమస్కారం! KidGuard Voice స్క్రీన్ సమయాన్ని ప్రశాంతంగా నిర్వహించడానికి సిద్ధంగా ఉంది.",
        rulesHeading = "డెమో వేగం మరియు నియమాలు",
        autoRestartLabel = "బ్రేక్ తర్వాత టైమర్ స్వయంచాలకంగా ప్రారంభించు",
        simNoiseLabel = "తక్కువ కాన్ఫిడెన్స్ (< 0.6) సిమ్యులేట్ చేయి",
        pinDataHeading = "పిన్ & భద్రత",
        changePinBtn = "4-అంకెల పేరెంట్ పిన్ మార్చు",
        micPermissionNeeded = "మైక్రోఫోన్ అనుమతి లేదు. పిన్ వాడండి లేదా అనుమతి ఇవ్వండి.",
        voiceprintBadge = "ప్రయోగాత్మకం: ఇది భద్రతా హామీ కాదు (Experimental)",
        enrollVoiceBtn = "తల్లిదండ్రుల వాయిస్ సేవ్ చేయి (3సె, ప్రయోగాత్మకం)",
        clearVoiceBtn = "వాయిస్ తొలగించు"
    )

    fun bundle(lang: String): LangBundle = when (lang) {
        LANG_HI -> hi
        LANG_TE -> te
        else -> en
    }

    fun statusRunning(lang: String, minsLeft: Int, secsLeft: Int, extUsed: Int, extMax: Int): String = when (lang) {
        LANG_HI -> "सेशन टाइमर चालू · ${minsLeft}मि ${secsLeft}से बाकी · एक्सटेंशन $extUsed/$extMax"
        LANG_TE -> "సెషన్ టైమర్ నడుస్తోంది · ${minsLeft}ని ${secsLeft}సె మిగిలింది · పొడిగింపులు $extUsed/$extMax"
        else -> "Session timer running · ${minsLeft}m ${secsLeft}s left · Extensions $extUsed/$extMax"
    }

    fun statusBlurring(lang: String, pct: Int): String = when (lang) {
        LANG_HI -> "स्क्रीन धीरे-धीरे धुंधली हो रही है ($pct%) · पेरेंट का इंतज़ार"
        LANG_TE -> "స్క్రీన్ మెల్లగా బ్లర్ అవుతోంది ($pct%) · తల్లిదండ్రుల కోసం వేచి ఉంది"
        else -> "Gradual blur active ($pct%) · Waiting for parent"
    }

    fun statusBreak(lang: String, minsLeft: Int, secsLeft: Int): String = when (lang) {
        LANG_HI -> "ब्रेक काउंटडाउन · ${minsLeft}मि ${secsLeft}से बाकी"
        LANG_TE -> "బ్రేక్ కౌంట్‌డౌన్ · ${minsLeft}ని ${secsLeft}సె మిగిలింది"
        else -> "Break countdown · ${minsLeft}m ${secsLeft}s left"
    }

    fun timerSetReply(lang: String, mins: Int): String = when (lang) {
        LANG_HI -> "सेशन टाइमर $mins मिनट पर सेट कर दिया गया है।"
        LANG_TE -> "సెషన్ టైమర్ $mins నిమిషాలకు సెట్ చేయబడింది."
        else -> "Session timer set to $mins minutes."
    }

    fun breakSetReply(lang: String, mins: Int): String = when (lang) {
        LANG_HI -> "ब्रेक का समय $mins मिनट सेट किया गया है।"
        LANG_TE -> "బ్రేక్ సమయం $mins నిమిషాలకు సెట్ చేయబడింది."
        else -> "Break length set to $mins minutes."
    }

    fun extensionStartedReply(lang: String, mins: Int): String = when (lang) {
        LANG_HI -> "$mins मिनट के लिए जारी रखा गया।"
        LANG_TE -> "$mins నిమిషాలు కొనసాగుతోంది."
        else -> "Continuing for $mins minutes."
    }

    fun breakStartedReply(lang: String, mins: Int): String = when (lang) {
        LANG_HI -> "$mins मिनट का ब्रेक शुरू हो रहा है।"
        LANG_TE -> "$mins నిమిషాల బ్రేక్ ప్రారంభమవుతోంది."
        else -> "Starting a $mins-minute break."
    }

    fun formatDurationText(minutes: Int, lang: String): String {
        val m = minutes.coerceAtLeast(0)
        val hrs = m / 60
        val rem = m % 60
        return when (lang) {
            LANG_HI -> when {
                hrs > 0 && rem > 0 -> "$hrs ${if (hrs == 1) "घंटा" else "घंटे"} $rem मिनट"
                hrs > 0 -> "$hrs ${if (hrs == 1) "घंटा" else "घंटे"}"
                else -> "$rem मिनट"
            }
            LANG_TE -> when {
                hrs > 0 && rem > 0 -> "$hrs ${if (hrs == 1) "గంట" else "గంటల"} $rem నిమిషాలు"
                hrs > 0 -> "$hrs ${if (hrs == 1) "గంట" else "గంటలు"}"
                else -> "$rem నిమిషాలు"
            }
            else -> when {
                hrs > 0 && rem > 0 -> "$hrs hr $rem min"
                hrs > 0 -> "$hrs hour${if (hrs > 1) "s" else ""}"
                else -> "$rem min"
            }
        }
    }

    fun formatBreaksCount(count: Int, lang: String): String = when (lang) {
        LANG_HI -> "$count ब्रेक"
        LANG_TE -> if (count == 1) "1 బ్రేక్" else "$count బ్రేకులు"
        else -> if (count == 1) "1 break" else "$count breaks"
    }

    fun usageReply(lang: String, usageMins: Int, breaks: Int): String {
        val useText = formatDurationText(usageMins, lang)
        val breaksText = formatBreaksCount(breaks, lang)
        return when (lang) {
            LANG_HI -> "आज आरव ने फोन $useText चलाया, $breaksText के साथ।"
            LANG_TE -> {
                val brSuffix = if (breaks == 1) "1 బ్రేక్‌తో" else "$breaks బ్రేకులతో"
                "ఈరోజు ఆరవ్ ఫోన్ $useText వాడాడు, $brSuffix."
            }
            else -> "Aarav used the phone for $useText today, with $breaksText."
        }
    }

    fun pinWrongError(lang: String, attemptsLeft: Int): String = when (lang) {
        LANG_HI -> "गलत पिन। $attemptsLeft प्रयास बाकी हैं।"
        LANG_TE -> "తప్పు పిన్. ఇంకా $attemptsLeft అవకాశాలు ఉన్నాయి."
        else -> "Incorrect PIN. $attemptsLeft attempt${if (attemptsLeft == 1) "" else "s"} left."
    }

    fun pinLockedError(lang: String, secs: Int): String = when (lang) {
        LANG_HI -> "कई गलत प्रयास। पिन पैड $secs सेकंड के लिए लॉक है।"
        LANG_TE -> "చాలా తప్పు ప్రయత్నాలు. పిన్ ప్యాడ్ $secs సెకన్లు లాక్ అయింది."
        else -> "Too many attempts. PIN pad locked for ${secs}s."
    }

    fun echoConfirmPrompt(lang: String, desc: String): String = when (lang) {
        LANG_HI -> "क्या आपने \"$desc\" कहा? हाँ या नहीं बोलें।"
        LANG_TE -> "మీరు \"$desc\" అని అన్నారా? అవును లేదా కాదు చెప్పండి."
        else -> "Did you say $desc? Say yes or no."
    }

    fun undoReply(lang: String, desc: String?): String = when (lang) {
        LANG_HI -> if (desc != null) "पिछला बदलाव वापस लिया गया: $desc।" else "वापस लेने के लिए कुछ नहीं है।"
        LANG_TE -> if (desc != null) "చివరి మార్పు రద్దు చేయబడింది: $desc." else "వెనక్కి తీసుకోవడానికి ఏమీ లేదు."
        else -> if (desc != null) "Undid the last change: $desc." else "Nothing to undo."
    }
}
