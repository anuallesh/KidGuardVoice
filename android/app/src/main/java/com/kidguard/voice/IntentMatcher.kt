package com.kidguard.voice

enum class IntentType {
    USAGE,
    SET_TIMER,
    SET_BREAK,
    CONTINUE,
    BREAK,
    STOP,
    UNDO,
    REPEAT,
    YES,
    NO,
    UNKNOWN
}

data class IntentMatchResult(
    val intent: IntentType,
    val score: Int,
    val number: Int?
)

data class LangDetectResult(
    val lang: String,
    val isLatinUnmatched: Boolean
)

object IntentMatcher {
    private val devanagariRegex = Regex("[\\u0900-\\u097F]")
    private val teluguRegex = Regex("[\\u0C00-\\u0C7F]")
    private val asciiWordRegex = Regex("^[a-z0-9]+$", RegexOption.IGNORE_CASE)

    private val digitMap = mapOf(
        '०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4',
        '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9',
        '౦' to '0', '౧' to '1', '౨' to '2', '౩' to '3', '౪' to '4',
        '౫' to '5', '౬' to '6', '౭' to '7', '౮' to '8', '౯' to '9'
    )

    private val numberWords = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
        // Hindi romanized
        "ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "paanch" to 5, "panch" to 5,
        "chhah" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10,
        "gyarah" to 11, "barah" to 12, "pandrah" to 15, "bees" to 20,
        "pachees" to 25, "pachchis" to 25, "tees" to 30, "chalis" to 40,
        "paintalis" to 45, "pachaas" to 50, "pachas" to 50, "saath" to 60,
        "sattar" to 70, "assi" to 80, "nabbe" to 90,
        // Hindi Devanagari
        "एक" to 1, "दो" to 2, "तीन" to 3, "चार" to 4, "पांच" to 5, "पाँच" to 5,
        "दस" to 10, "पंद्रह" to 15, "बीस" to 20, "पच्चीस" to 25, "तीस" to 30,
        "चालीस" to 40, "पैंतालीस" to 45, "पचास" to 50, "साठ" to 60, "नब्बे" to 90,
        // Telugu romanized
        "okati" to 1, "rendu" to 2, "moodu" to 3, "nalugu" to 4, "aidu" to 5,
        "aaru" to 6, "eedu" to 7, "enimidi" to 8, "tommidi" to 9, "padi" to 10,
        "padahidu" to 15, "padihenu" to 15, "iravai" to 20, "muppai" to 30,
        "nalabhai" to 40, "yaabhai" to 50, "yabhai" to 50, "aravai" to 60,
        "debbhai" to 70, "enabhai" to 80, "tombhai" to 90,
        // Telugu script
        "ఒకటి" to 1, "రెండు" to 2, "మూడు" to 3, "నాలుగు" to 4, "ఐదు" to 5,
        "పది" to 10, "పదిహేను" to 15, "ఇరవై" to 20, "ముప్పై" to 30,
        "నలభై" to 40, "యాభై" to 50, "అరవై" to 60, "తొంభై" to 90
    )

    private val hiMarkers = listOf(
        "aaj", "kitni", "der", "chalaya", "karo", "kardo", "kar do", "haan", "ha",
        "nahin", "nahi", "mat", "jaari", "rok", "roko", "band",
        "aaram", "aur", "samay", "wapas", "dobara", "batao", "rakho", "lagao"
    )

    private val teMarkers = listOf(
        "entha", "sepu", "vaadadu", "vadadu", "chesadu", "pettu", "cheyi", "cheyyi",
        "avunu", "avnu", "vaddu", "oddu", "aagu", "aapu", "konasaginchu",
        "inka", "eeroju", "malli", "cheppu", "venakki", "emi", "emiti", "viramam", "nimishalu"
    )

    private val enMarkers = listOf(
        "how", "long", "did", "use", "phone", "today", "set", "timer", "minutes", "minute",
        "continue", "extend", "break", "stop", "unlock",
        "undo", "repeat", "again", "yes", "no", "please", "limit"
    )

    private data class Rule(val kw: String, val weight: Int)

    private val intentRules: Map<IntentType, List<Rule>> = mapOf(
        IntentType.USAGE to listOf(
            Rule("how long", 4), Rule("use the phone", 3), Rule("screen time", 3),
            Rule("usage", 3), Rule("today", 1), Rule("kitni der", 4), Rule("chalaya", 4),
            Rule("kitna time", 3), Rule("कितनी देर", 4), Rule("चलाया", 4), Rule("उपयोग", 3),
            Rule("entha sepu", 4), Rule("vaadadu", 4), Rule("vadadu", 3),
            Rule("ఎంత సేపు", 4), Rule("వాడాడు", 4), Rule("వాడకం", 3)
        ),
        IntentType.SET_TIMER to listOf(
            Rule("session timer", 5), Rule("screen timer", 5), Rule("set timer", 5), Rule("timer set", 5),
            Rule("timer", 3), Rule("limit", 3), Rule("kar do", 2), Rule("kardo", 2),
            Rule("lagao", 2), Rule("सेशन टाइमर", 5), Rule("टाइमर", 4), Rule("सीमा", 3),
            Rule("పెట్టు", 3), Rule("సెషన్ టైమర్", 5), Rule("టైమర్", 4), Rule("pettu", 3)
        ),
        IntentType.SET_BREAK to listOf(
            Rule("break length", 5), Rule("break time", 4), Rule("set break", 4),
            Rule("ब्रेक का समय", 5), Rule("విరామ సమయం", 5)
        ),
        IntentType.CONTINUE to listOf(
            Rule("continue", 4), Rule("extend", 4), Rule("more minutes", 3),
            Rule("jaari", 4), Rule("jari", 4), Rule("जारी", 4), Rule("बढ़ाओ", 3),
            Rule("konasaginchu", 4), Rule("కొనసాగించు", 4), Rule("inka", 2)
        ),
        IntentType.BREAK to listOf(
            Rule("break", 3), Rule("rest", 3), Rule("aaram", 4),
            Rule("ब्रेक", 4), Rule("आराम", 3), Rule("viramam", 4),
            Rule("విరామం", 4), Rule("బ్రేక్", 4)
        ),
        IntentType.STOP to listOf(
            Rule("stop", 4), Rule("unlock", 4), Rule("end session", 4),
            Rule("band", 3), Rule("roko", 4), Rule("बंद", 4), Rule("रोको", 4),
            Rule("स्टॉप", 4), Rule("aagu", 4), Rule("aapu", 4),
            Rule("ఆపు", 4), Rule("ఆగు", 4)
        ),
        IntentType.UNDO to listOf(
            Rule("undo", 5), Rule("wapas", 3), Rule("revert", 4),
            Rule("वापस", 4), Rule("రద్దు", 3), Rule("venakki", 4), Rule("వెనక్కి", 4)
        ),
        IntentType.REPEAT to listOf(
            Rule("say that again", 5), Rule("repeat", 4), Rule("dobara", 4),
            Rule("फिर से बोलो", 4), Rule("दोबारा", 4),
            Rule("malli cheppu", 5), Rule("మళ్ళీ చెప్పు", 5), Rule("మరోసారి", 3)
        ),
        IntentType.YES to listOf(
            Rule("yes", 4), Rule("yeah", 4), Rule("yep", 3), Rule("okay", 3), Rule("ok", 3),
            Rule("approve", 4), Rule("haan", 4), Rule("ha", 3), Rule("theek hai", 3),
            Rule("हाँ", 4), Rule("हां", 4), Rule("avunu", 4), Rule("avnu", 4),
            Rule("sare", 3), Rule("అవును", 4), Rule("సరే", 3)
        ),
        IntentType.NO to listOf(
            Rule("no", 4), Rule("nope", 4), Rule("cancel", 3), Rule("decline", 4),
            Rule("nahin", 4), Rule("nahi", 4), Rule("mat", 3), Rule("नहीं", 4),
            Rule("ना", 3), Rule("vaddu", 4), Rule("oddu", 4), Rule("ledu", 3),
            Rule("వద్దు", 4), Rule("కాదు", 4)
        )
    )

    fun normalizeDigits(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(digitMap[ch] ?: ch)
        }
        return sb.toString()
    }

    fun extractNumber(transcript: String): Int? {
        val normalized = normalizeDigits(transcript).lowercase()
        val digitMatch = Regex("\\b(\\d{1,3})\\b").find(normalized)
        if (digitMatch != null) {
            return digitMatch.groupValues[1].toIntOrNull()
        }
        val tokens = normalized.replace(Regex("[.,?!:;'\"()]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        for (i in tokens.indices) {
            val valNum = numberWords[tokens[i]]
            if (valNum != null) {
                if (valNum >= 20 && valNum % 10 == 0 && i + 1 < tokens.size) {
                    val nextVal = numberWords[tokens[i + 1]]
                    if (nextVal != null && nextVal in 1..9) {
                        return valNum + nextVal
                    }
                }
                return valNum
            }
        }
        return null
    }

    fun detectLanguageFromTranscript(transcript: String, fallbackLang: String = I18nStrings.LANG_EN): LangDetectResult {
        val text = transcript.trim()
        if (text.isEmpty()) return LangDetectResult(fallbackLang, false)
        if (teluguRegex.containsMatchIn(text)) return LangDetectResult(I18nStrings.LANG_TE, false)
        if (devanagariRegex.containsMatchIn(text)) return LangDetectResult(I18nStrings.LANG_HI, false)

        val lower = text.lowercase()
        fun countMarkers(markers: List<String>): Int = markers.count { marker ->
            val escaped = Regex.escape(marker)
            Regex("(^|\\s)$escaped(\\s|$|[.,?!])", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        }

        val hiScore = countMarkers(hiMarkers)
        val teScore = countMarkers(teMarkers)
        val enScore = countMarkers(enMarkers)

        if (teScore > hiScore && teScore > enScore) return LangDetectResult(I18nStrings.LANG_TE, false)
        if (hiScore > teScore && hiScore > enScore) return LangDetectResult(I18nStrings.LANG_HI, false)
        if (enScore > 0) return LangDetectResult(I18nStrings.LANG_EN, false)

        val looksLatin = Regex("[a-z]", RegexOption.IGNORE_CASE).containsMatchIn(text)
        return LangDetectResult(fallbackLang, looksLatin)
    }

    fun matchIntent(transcript: String, awaitingDuration: Boolean = false): IntentMatchResult {
        val lower = normalizeDigits(transcript.trim()).lowercase()
        val number = extractNumber(lower)
        if (lower.isEmpty()) return IntentMatchResult(IntentType.UNKNOWN, 0, null)

        val scores = mutableMapOf<IntentType, Int>()
        for ((intent, rules) in intentRules) {
            var score = 0
            for (rule in rules) {
                val escaped = Regex.escape(rule.kw)
                val regex = if (asciiWordRegex.matches(rule.kw)) {
                    Regex("(^|\\s|[^a-z0-9])$escaped($|\\s|[^a-z0-9])", RegexOption.IGNORE_CASE)
                } else {
                    Regex(escaped, RegexOption.IGNORE_CASE)
                }
                if (regex.containsMatchIn(lower)) {
                    score += rule.weight
                }
            }
            scores[intent] = score
        }

        if (awaitingDuration && number != null &&
            (scores[IntentType.SET_TIMER] ?: 0) == 0 &&
            (scores[IntentType.SET_BREAK] ?: 0) == 0
        ) {
            scores[IntentType.CONTINUE] = maxOf(scores[IntentType.CONTINUE] ?: 0, 5)
        }

        if ((scores[IntentType.SET_TIMER] ?: 0) >= 3 &&
            (scores[IntentType.BREAK] ?: 0) > 0 &&
            Regex("limit|timer|minute|min|నిమిష|मिनट", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            scores[IntentType.BREAK] = maxOf(0, (scores[IntentType.BREAK] ?: 0) - 4)
        }

        var bestIntent = IntentType.UNKNOWN
        var bestScore = 0
        for ((intent, sc) in scores) {
            if (sc > bestScore) {
                bestScore = sc
                bestIntent = intent
            }
        }

        if (bestIntent == IntentType.UNKNOWN && number != null &&
            Regex("\\b(min|minute|minutes|మినిట్|నిమిష|मिनट)\\b", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        ) {
            bestIntent = IntentType.SET_TIMER
            bestScore = 3
        }

        return IntentMatchResult(
            intent = if (bestScore > 0) bestIntent else IntentType.UNKNOWN,
            score = bestScore,
            number = number
        )
    }
}
