/**
 * Multilingual keyword-scoring intent matcher, number extractor,
 * and Auto-mode language detector (zero LLM, 100% deterministic local logic).
 */

const DEVANAGARI_RE = /[\u0900-\u097F]/;
const TELUGU_RE = /[\u0C00-\u0C7F]/;

// Map Devanagari & Telugu numerals to ASCII digits
const DIGIT_MAP = {
  '०': '0', '१': '1', '२': '2', '३': '3', '४': '4',
  '५': '5', '६': '6', '७': '7', '८': '8', '९': '9',
  '౦': '0', '౧': '1', '౨': '2', '౩': '3', '౪': '4',
  '౫': '5', '౬': '6', '౭': '7', '౮': '8', '౯': '9'
};

const NUMBER_WORDS = {
  // English
  one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9,
  ten: 10, eleven: 11, twelve: 12, thirteen: 13, fourteen: 14, fifteen: 15,
  sixteen: 16, seventeen: 17, eighteen: 18, nineteen: 19,
  twenty: 20, thirty: 30, forty: 40, fifty: 50, sixty: 60, seventy: 70, eighty: 80, ninety: 90,
  // Hindi romanized
  ek: 1, do: 2, teen: 3, char: 4, paanch: 5, panch: 5, chhah: 6, saat: 7, aath: 8, nau: 9,
  das: 10, gyarah: 11, barah: 12, pandrah: 15, bees: 20, pachees: 25, pachchis: 25,
  tees: 30, chalis: 40, paintalis: 45, pachaas: 50, pachas: 50, saath: 60, sattar: 70, assi: 80, nabbe: 90,
  // Hindi Devanagari
  'एक': 1, 'दो': 2, 'तीन': 3, 'चार': 4, 'पांच': 5, 'पाँच': 5, 'दस': 10, 'पंद्रह': 15,
  'बीस': 20, 'पच्चीस': 25, 'तीस': 30, 'चालीस': 40, 'पैंतालीस': 45, 'पचास': 50, 'साठ': 60, 'नब्बे': 90,
  // Telugu romanized
  okati: 1, rendu: 2, moodu: 3, nalugu: 4, aidu: 5, aaru: 6, eedu: 7, enimidi: 8, tommidi: 9,
  padi: 10, padahidu: 15, padihenu: 15, iravai: 20, muppai: 30, nalabhai: 40,
  yaabhai: 50, yabhai: 50, aravai: 60, debbhai: 70, enabhai: 80, tombhai: 90,
  // Telugu script
  'ఒకటి': 1, 'రెండు': 2, 'మూడు': 3, 'నాలుగు': 4, 'ఐదు': 5, 'పది': 10, 'పదిహేను': 15,
  'ఇరవై': 20, 'ముప్పై': 30, 'నలభై': 40, 'యాభై': 50, 'అరవై': 60, 'తొంభై': 90
};

const ROMANIZED_HI_MARKERS = [
  'aaj', 'kitni', 'der', 'chalaya', 'karo', 'kardo', 'kar do', 'haan', 'ha', 'nahin', 'nahi',
  'mat', 'jaari', 'rok', 'roko', 'band', 'aaram', 'aur', 'samay', 'wapas',
  'dobara', 'batao', 'rakho', 'lagao', 'chalo'
];

const ROMANIZED_TE_MARKERS = [
  'entha', 'sepu', 'vaadadu', 'vadadu', 'chesadu', 'pettu', 'cheyi', 'cheyyi', 'avunu', 'avnu',
  'vaddu', 'oddu', 'aagu', 'aapu', 'konasaginchu', 'inka', 'ee roju', 'eeroju',
  'malli', 'cheppu', 'venakki', 'emi', 'emiti', 'viramam', 'nimishalu'
];

const ROMANIZED_EN_MARKERS = [
  'how', 'long', 'did', 'use', 'phone', 'today', 'set', 'timer', 'session', 'minutes', 'minute',
  'continue', 'extend', 'break', 'stop', 'unlock', 'undo', 'repeat', 'again', 'yes', 'no', 'please', 'limit'
];

/**
 * Intent keyword definitions across en, hi, te, and romanized variants.
 * Weight allows multi-word phrases like "session timer" or "kitni der" to disambiguate cleanly.
 */
const INTENT_RULES = {
  USAGE: [
    { kw: 'how long', w: 4 },
    { kw: 'use the phone', w: 3 },
    { kw: 'screen time', w: 3 },
    { kw: 'usage', w: 3 },
    { kw: 'today', w: 1 },
    { kw: 'kitni der', w: 4 },
    { kw: 'chalaya', w: 4 },
    { kw: 'kitna time', w: 3 },
    { kw: 'कितनी देर', w: 4 },
    { kw: 'चलाया', w: 4 },
    { kw: 'उपयोग', w: 3 },
    { kw: 'entha sepu', w: 4 },
    { kw: 'vaadadu', w: 4 },
    { kw: 'vadadu', w: 3 },
    { kw: 'ఎంత సేపు', w: 4 },
    { kw: 'వాడాడు', w: 4 },
    { kw: 'వాడకం', w: 3 }
  ],
  SET_TIMER: [
    { kw: 'session timer', w: 5 },
    { kw: 'screen timer', w: 5 },
    { kw: 'set timer', w: 5 },
    { kw: 'timer set', w: 5 },
    { kw: 'timer', w: 3 },
    { kw: 'kar do', w: 2 },
    { kw: 'kardo', w: 2 },
    { kw: 'lagao', w: 2 },
    { kw: 'टाइमर', w: 4 },
    { kw: 'सेशन टाइमर', w: 5 },
    { kw: 'పెట్టు', w: 3 },
    { kw: 'టైమర్', w: 4 },
    { kw: 'సెషన్ టైమర్', w: 5 },
    { kw: 'pettu', w: 3 }
  ],
  SET_BREAK: [
    { kw: 'break length', w: 5 },
    { kw: 'break time', w: 4 },
    { kw: 'set break', w: 4 },
    { kw: 'ब्रेक का समय', w: 5 },
    { kw: 'విరామ సమయం', w: 5 }
  ],
  CONTINUE: [
    { kw: 'continue', w: 4 },
    { kw: 'extend', w: 4 },
    { kw: 'more minutes', w: 3 },
    { kw: 'jaari', w: 4 },
    { kw: 'jari', w: 4 },
    { kw: 'जारी', w: 4 },
    { kw: 'बढ़ाओ', w: 3 },
    { kw: 'konasaginchu', w: 4 },
    { kw: 'కొనసాగించు', w: 4 },
    { kw: 'inka', w: 2 }
  ],
  BREAK: [
    { kw: 'break', w: 3 },
    { kw: 'rest', w: 3 },
    { kw: 'aaram', w: 4 },
    { kw: 'ब्रेक', w: 4 },
    { kw: 'आराम', w: 3 },
    { kw: 'viramam', w: 4 },
    { kw: 'విరామం', w: 4 },
    { kw: 'బ్రేక్', w: 4 }
  ],
  STOP: [
    { kw: 'stop', w: 4 },
    { kw: 'unlock', w: 4 },
    { kw: 'end session', w: 4 },
    { kw: 'band', w: 3 },
    { kw: 'roko', w: 4 },
    { kw: 'बंद', w: 4 },
    { kw: 'रोको', w: 4 },
    { kw: 'स्टॉप', w: 4 },
    { kw: 'aagu', w: 4 },
    { kw: 'aapu', w: 4 },
    { kw: 'ఆపు', w: 4 },
    { kw: 'ఆగు', w: 4 }
  ],
  UNDO: [
    { kw: 'undo', w: 5 },
    { kw: 'wapas', w: 3 },
    { kw: 'revert', w: 4 },
    { kw: 'वापस', w: 4 },
    { kw: 'రద్దు', w: 3 },
    { kw: 'venakki', w: 4 },
    { kw: 'వెనక్కి', w: 4 }
  ],
  REPEAT: [
    { kw: 'say that again', w: 5 },
    { kw: 'repeat', w: 4 },
    { kw: 'dobara', w: 4 },
    { kw: 'फिर से बोलो', w: 4 },
    { kw: 'दोबारा', w: 4 },
    { kw: 'malli cheppu', w: 5 },
    { kw: 'మళ్ళీ చెప్పు', w: 5 },
    { kw: 'మరోసారి', w: 3 }
  ],
  YES: [
    { kw: 'yes', w: 4 },
    { kw: 'yeah', w: 4 },
    { kw: 'yep', w: 3 },
    { kw: 'okay', w: 3 },
    { kw: 'ok', w: 3 },
    { kw: 'approve', w: 4 },
    { kw: 'haan', w: 4 },
    { kw: 'ha', w: 3 },
    { kw: 'theek hai', w: 3 },
    { kw: 'हाँ', w: 4 },
    { kw: 'हां', w: 4 },
    { kw: 'avunu', w: 4 },
    { kw: 'avnu', w: 4 },
    { kw: 'sare', w: 3 },
    { kw: 'అవును', w: 4 },
    { kw: 'సరే', w: 3 }
  ],
  NO: [
    { kw: 'no', w: 4 },
    { kw: 'nope', w: 4 },
    { kw: 'cancel', w: 3 },
    { kw: 'decline', w: 4 },
    { kw: 'nahin', w: 4 },
    { kw: 'nahi', w: 4 },
    { kw: 'mat', w: 3 },
    { kw: 'नहीं', w: 4 },
    { kw: 'ना', w: 3 },
    { kw: 'vaddu', w: 4 },
    { kw: 'oddu', w: 4 },
    { kw: 'ledu', w: 3 },
    { kw: 'వద్దు', w: 4 },
    { kw: 'కాదు', w: 4 }
  ]
};

export function normalizeDigits(text) {
  return String(text || '').replace(/[०-९౦-౯]/g, (ch) => DIGIT_MAP[ch] || ch);
}

/**
 * Extracts numeric duration/value from digits and English/Hindi/Telugu number words.
 * Supports simple compounds like "twenty five" -> 25 or "iravai aidu" -> 25.
 */
export function extractNumber(transcript) {
  const normalized = normalizeDigits(transcript).toLowerCase();
  const digitMatch = normalized.match(/\b(\d{1,3})\b/);
  if (digitMatch) {
    return parseInt(digitMatch[1], 10);
  }

  // Split by spaces and punctuation while preserving Unicode scripts
  const tokens = normalized
    .replace(/[.,?!:;'"()]/g, ' ')
    .split(/\s+/)
    .filter(Boolean);

  for (let i = 0; i < tokens.length; i++) {
    const val = NUMBER_WORDS[tokens[i]];
    if (typeof val === 'number') {
      // Check compound tens + units (e.g. twenty five, iravai aidu)
      if (val >= 20 && val % 10 === 0 && i + 1 < tokens.length) {
        const nextVal = NUMBER_WORDS[tokens[i + 1]];
        if (typeof nextVal === 'number' && nextVal >= 1 && nextVal <= 9) {
          return val + nextVal;
        }
      }
      return val;
    }
  }
  return null;
}

/**
 * Detects language from transcript Unicode script or romanized keywords.
 * Returns { lang: 'en-IN'|'hi-IN'|'te-IN', isLatinUnmatched: boolean }
 */
export function detectLanguageFromTranscript(transcript, fallbackLang = 'en-IN') {
  const text = String(transcript || '').trim();
  if (!text) return { lang: fallbackLang, isLatinUnmatched: false };

  if (TELUGU_RE.test(text)) {
    return { lang: 'te-IN', isLatinUnmatched: false };
  }
  if (DEVANAGARI_RE.test(text)) {
    return { lang: 'hi-IN', isLatinUnmatched: false };
  }

  const lower = text.toLowerCase();
  const countMatches = (list) =>
    list.reduce((acc, marker) => {
      const escaped = marker.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      const re = new RegExp(`(^|\\s)${escaped}(\\s|$|[.,?!])`, 'i');
      return acc + (re.test(lower) ? 1 : 0);
    }, 0);

  const hiScore = countMatches(ROMANIZED_HI_MARKERS);
  const teScore = countMatches(ROMANIZED_TE_MARKERS);
  const enScore = countMatches(ROMANIZED_EN_MARKERS);

  if (teScore > hiScore && teScore > enScore) {
    return { lang: 'te-IN', isLatinUnmatched: false };
  }
  if (hiScore > teScore && hiScore > enScore) {
    return { lang: 'hi-IN', isLatinUnmatched: false };
  }
  if (enScore > 0) {
    return { lang: 'en-IN', isLatinUnmatched: false };
  }

  // Looks like Latin script but matched zero keywords across all three lists
  const looksLatin = /[a-z]/i.test(text);
  return { lang: fallbackLang, isLatinUnmatched: looksLatin };
}

/**
 * Scores the transcript against all intent keyword lists regardless of active UI language,
 * so mixed Hinglish/Tenglish commands like "session timer thirty minute kar do" work seamlessly.
 */
export function matchIntent(transcript, context = {}) {
  const raw = String(transcript || '').trim();
  const lower = normalizeDigits(raw).toLowerCase();
  const number = extractNumber(lower);

  if (!lower) {
    return { intent: 'UNKNOWN', score: 0, number: null };
  }

  const scores = {};
  for (const [intent, rules] of Object.entries(INTENT_RULES)) {
    let score = 0;
    for (const { kw, w } of rules) {
      const escaped = kw.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      // Word-boundary aware matching for ASCII, substring for non-ASCII or multi-word
      const isAsciiSingle = /^[a-z0-9]+$/i.test(kw);
      const re = isAsciiSingle
        ? new RegExp(`(^|\\s|[^a-z0-9])${escaped}($|\\s|[^a-z0-9])`, 'i')
        : new RegExp(escaped, 'i');
      if (re.test(lower)) {
        score += w;
      }
    }
    scores[intent] = score;
  }

  // Context-aware disambiguation:
  // If awaiting extension duration and user only said a number ("20" or "20 minutes"), treat as CONTINUE
  if (context.awaitingDuration && number !== null && scores.SET_TIMER === 0 && scores.SET_BREAK === 0) {
    scores.CONTINUE = Math.max(scores.CONTINUE, 5);
  }

  // If timer/session cues and a number appear together, avoid matching standalone BREAK.
  if (scores.SET_TIMER >= 3 && scores.BREAK > 0 && /session|timer|minute|min|నిమిష|मिनट/i.test(lower)) {
    scores.BREAK = Math.max(0, scores.BREAK - 4);
  }

  let bestIntent = 'UNKNOWN';
  let bestScore = 0;
  for (const [intent, score] of Object.entries(scores)) {
    if (score > bestScore) {
      bestScore = score;
      bestIntent = intent;
    }
  }

  // If user just said a standalone number while not awaiting duration, default to SET_TIMER if > 0
  if (bestIntent === 'UNKNOWN' && number !== null && /\b(min|minute|minutes|మినిట్|నిమిష|मिनट)\b/i.test(lower)) {
    bestIntent = 'SET_TIMER';
    bestScore = 3;
  }

  return {
    intent: bestScore > 0 ? bestIntent : 'UNKNOWN',
    score: bestScore,
    number
  };
}
