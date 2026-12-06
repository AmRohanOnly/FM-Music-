export type LyricsLanguageMode = 'original' | 'hinglish' | 'hindi' | 'english';

export interface TimedLine {
  time: number;
  text: string;
}

const HAS_DEVANAGARI_RE = /[\u0900-\u097F]/;
const HAS_GURMUKHI_RE = /[\u0A00-\u0A7F]/;

const DEVA_CONSONANTS: Record<string, string> = {
  'क': 'k', 'ख': 'kh', 'ग': 'g', 'घ': 'gh', 'ङ': 'ng',
  'च': 'ch', 'छ': 'chh', 'ज': 'j', 'झ': 'jh', 'ञ': 'ny',
  'ट': 't', 'ठ': 'th', 'ड': 'd', 'ढ': 'dh', 'ण': 'n',
  'त': 't', 'थ': 'th', 'द': 'd', 'ध': 'dh', 'न': 'n', 'ऩ': 'n',
  'प': 'p', 'फ': 'ph', 'ब': 'b', 'भ': 'bh', 'म': 'm',
  'य': 'y', 'र': 'r', 'ऱ': 'r', 'ल': 'l', 'ळ': 'l', 'ऴ': 'zh',
  'व': 'v', 'श': 'sh', 'ष': 'sh', 'स': 's', 'ह': 'h',
  'क़': 'q', 'ख़': 'kh', 'ग़': 'gh', 'ज़': 'z', 'ड़': 'd', 'ढ़': 'dh', 'फ़': 'f', 'य़': 'y',
};

const DEVA_INDEP_VOWELS: Record<string, string> = {
  'अ': 'a', 'आ': 'aa', 'इ': 'i', 'ई': 'ee', 'उ': 'u', 'ऊ': 'oo',
  'ऋ': 'ri', 'ए': 'e', 'ऐ': 'ai', 'ओ': 'o', 'औ': 'au', 'ऑ': 'o', 'ऍ': 'e',
};

const DEVA_MATRAS: Record<string, string> = {
  'ा': 'aa', 'ि': 'i', 'ी': 'ee', 'ु': 'u', 'ू': 'oo',
  'ृ': 'ri', 'े': 'e', 'ै': 'ai', 'ो': 'o', 'ौ': 'au', 'ॉ': 'o', 'ॅ': 'e',
};

const DEVA_DIGITS: Record<string, string> = {
  '०': '0', '१': '1', '२': '2', '३': '3', '४': '4',
  '५': '5', '६': '6', '७': '7', '८': '8', '९': '9',
};

const GUR_CONSONANTS: Record<string, string> = {
  'ਕ': 'k', 'ਖ': 'kh', 'ਗ': 'g', 'ਘ': 'gh', 'ਙ': 'ng',
  'ਚ': 'ch', 'ਛ': 'chh', 'ਜ': 'j', 'ਝ': 'jh', 'ਞ': 'ny',
  'ਟ': 't', 'ਠ': 'th', 'ਡ': 'd', 'ਢ': 'dh', 'ਣ': 'n',
  'ਤ': 't', 'ਥ': 'th', 'ਦ': 'd', 'ਧ': 'dh', 'ਨ': 'n',
  'ਪ': 'p', 'ਫ': 'ph', 'ਬ': 'b', 'ਭ': 'bh', 'ਮ': 'm',
  'ਯ': 'y', 'ਰ': 'r', 'ਲ': 'l', 'ਲ਼': 'l', 'ਵ': 'v',
  'ਸ਼': 'sh', 'ਸ': 's', 'ਹ': 'h',
  'ਖ਼': 'kh', 'ਗ਼': 'gh', 'ਜ਼': 'z', 'ੜ': 'r', 'ਫ਼': 'f',
  'ਸ\u0A3C': 'sh', 'ਖ\u0A3C': 'kh', 'ਗ\u0A3C': 'gh', 'ਜ\u0A3C': 'z', 'ਫ\u0A3C': 'f', 'ਲ\u0A3C': 'l',
};

const GUR_VOWELS: Record<string, string> = {
  'ਅ': 'a', 'ਆ': 'aa', 'ਇ': 'i', 'ਈ': 'ee', 'ਉ': 'u', 'ਊ': 'oo',
  'ਏ': 'e', 'ਐ': 'ai', 'ਓ': 'o', 'ਔ': 'au',
};

const GUR_MATRAS: Record<string, string> = {
  'ਾ': 'aa', 'ਿ': 'i', 'ੀ': 'ee', 'ੁ': 'u', 'ੂ': 'oo',
  'ੇ': 'e', 'ੈ': 'ai', 'ੋ': 'o', 'ੌ': 'au',
};

/**
 * Deterministic Devanagari / Gurmukhi to Romanized Hinglish phonetic transliterator.
 * Used cleanly offline or alongside Google Romanization so Hinglish preserves all lines.
 */
export function romanizeIndicToHinglish(input: string): string {
  if (!input || (!HAS_DEVANAGARI_RE.test(input) && !HAS_GURMUKHI_RE.test(input))) {
    return input;
  }

  const chars = Array.from(input);
  let out = '';
  let i = 0;

  while (i < chars.length) {
    const ch = chars[i];
    const next = chars[i + 1] || '';

    // Check Devanagari Nukta pairs (consonant + \u093C)
    if (next === '\u093C' && (DEVA_CONSONANTS[ch + next] || DEVA_CONSONANTS[ch])) {
      const base = DEVA_CONSONANTS[ch + next] || DEVA_CONSONANTS[ch];
      i += 2;
      const after = chars[i] || '';
      if (after === '्') {
        out += base;
        i++;
      } else if (DEVA_MATRAS[after]) {
        out += base + DEVA_MATRAS[after];
        i++;
      } else {
        const atWordEnd = !after || /\s|[.,!?।॥"'()\-]/.test(after);
        out += base + (atWordEnd ? '' : 'a');
      }
      continue;
    }

    // Check Gurmukhi Nukta (Pairi Bindi) pairs (consonant + \u0A3C)
    if (next === '\u0A3C') {
      const gurBase = GUR_CONSONANTS[ch + next] || GUR_CONSONANTS[ch];
      if (gurBase) {
        i += 2;
        const after = chars[i] || '';
        if (after === '੍' || after === 'ੱ') {
          out += gurBase;
          i++;
        } else if (GUR_MATRAS[after]) {
          out += gurBase + GUR_MATRAS[after];
          i++;
        } else {
          const atWordEnd =
            !after ||
            /\s|[.,!?।॥"'()\-]/.test(after) ||
            (!GUR_CONSONANTS[after] && !DEVA_CONSONANTS[after] && after !== 'ਂ' && after !== 'ੰ');
          out += gurBase + (atWordEnd ? '' : 'a');
        }
        continue;
      }
    }

    if (ch === '\u093C' || ch === '\u0A3C') {
      i++;
      continue;
    }

    if (DEVA_INDEP_VOWELS[ch]) {
      out += DEVA_INDEP_VOWELS[ch];
      i++;
      continue;
    }

    if (GUR_VOWELS[ch]) {
      out += GUR_VOWELS[ch];
      i++;
      continue;
    }

    if (DEVA_DIGITS[ch]) {
      out += DEVA_DIGITS[ch];
      i++;
      continue;
    }

    if (DEVA_CONSONANTS[ch] || GUR_CONSONANTS[ch]) {
      const isDeva = Boolean(DEVA_CONSONANTS[ch]);
      const base = DEVA_CONSONANTS[ch] || GUR_CONSONANTS[ch];
      i++;
      const after = chars[i] || '';
      if (after === '्' || after === '੍') {
        out += base;
        i++;
      } else if (after === 'ੱ') {
        // Gurmukhi Addak doubles next consonant sound subtly; keep clean single/double flow
        out += base;
        i++;
      } else if ((isDeva && DEVA_MATRAS[after]) || (!isDeva && GUR_MATRAS[after])) {
        out += base + (DEVA_MATRAS[after] || GUR_MATRAS[after]);
        i++;
      } else {
        const atWordEnd =
          !after ||
          /\s|[.,!?।॥"'()\-]/.test(after) ||
          (!DEVA_CONSONANTS[after] && !GUR_CONSONANTS[after] && after !== 'ं' && after !== 'ँ' && after !== 'ਂ' && after !== 'ੰ');
        out += base + (atWordEnd ? '' : 'a');
      }
      continue;
    }

    if (ch === 'ं' || ch === 'ँ' || ch === 'ਂ' || ch === 'ੰ') {
      const nextC = chars[i + 1] || '';
      out += /[पफबभम]/.test(nextC) ? 'm' : 'n';
      i++;
      continue;
    }
    if (ch === 'ः') {
      out += 'h';
      i++;
      continue;
    }
    if (ch === '।') {
      out += '.';
      i++;
      continue;
    }
    if (ch === '॥') {
      i++;
      continue;
    }

    out += ch;
    i++;
  }

  return out.replace(/\s+/g, ' ').trim();
}

async function googleGtxBatch(lines: string[], targetLang: string, wantRoman: boolean): Promise<string[] | null> {
  if (lines.length === 0) return [];
  const results: string[] = [];
  const maxLinesPerChunk = 24;
  const maxEncodedQueryChars = 1400;

  const chunks: string[][] = [];
  let currentChunk: string[] = [];
  let currentPayload = '';

  for (const rawLine of lines) {
    const cleaned = rawLine.replace(/\r?\n/g, ' ').trim();
    const candidatePayload = currentChunk.length === 0 ? cleaned : `${currentPayload}\n${cleaned}`;
    if (
      currentChunk.length > 0 &&
      (currentChunk.length >= maxLinesPerChunk || encodeURIComponent(candidatePayload).length > maxEncodedQueryChars)
    ) {
      chunks.push(currentChunk);
      currentChunk = [cleaned];
      currentPayload = cleaned;
    } else {
      currentChunk.push(cleaned);
      currentPayload = candidatePayload;
    }
  }
  if (currentChunk.length > 0) {
    chunks.push(currentChunk);
  }

  for (const chunk of chunks) {
    const payload = chunk.join('\n');
    try {
      const url = `https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${encodeURIComponent(
        targetLang
      )}&dt=t${wantRoman ? '&dt=rm' : ''}&q=${encodeURIComponent(payload)}`;
      const res = await fetch(url, {
        headers: {
          'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36',
        },
        signal: AbortSignal.timeout(5500),
      });
      if (!res.ok) return null;
      const data = await res.json();
      if (!Array.isArray(data) || !Array.isArray(data[0])) return null;

      let combined = '';
      if (wantRoman) {
        // Google returns romanized text in segments with element[3] or final tuple [null, null, null, romanText]
        const romanSegments = data[0]
          .map((seg: any) => (typeof seg?.[3] === 'string' ? seg[3] : ''))
          .filter(Boolean);
        if (romanSegments.length > 0) {
          combined = romanSegments.join('');
        }
      }
      if (!combined) {
        combined = data[0]
          .map((seg: any) => (typeof seg?.[0] === 'string' ? seg[0] : ''))
          .join('');
      }

      const splitLines = combined.split(/\r?\n/).map((l) => l.trim());
      if (splitLines.length !== chunk.length) {
        // Fallback: preserve exact index via per-line clean recovery only if small discrepancy
        for (let idx = 0; idx < chunk.length; idx++) {
          results.push(splitLines[idx] || chunk[idx]);
        }
      } else {
        results.push(...splitLines);
      }
    } catch {
      return null;
    }
  }

  return results;
}

export async function transformLyricsLanguage(params: {
  syncedLines: TimedLine[];
  plainLines: string[];
  lang: LyricsLanguageMode;
}): Promise<{ syncedLines: TimedLine[]; plainLines: string[]; appliedLang: LyricsLanguageMode }> {
  const { syncedLines, plainLines, lang } = params;
  if (lang === 'original') {
    return { syncedLines, plainLines, appliedLang: 'original' };
  }

  const baseTexts = syncedLines.length > 0 ? syncedLines.map((l) => l.text) : plainLines;
  if (baseTexts.length === 0) {
    return { syncedLines, plainLines, appliedLang: lang };
  }

  let transformed: string[] | null = null;

  if (lang === 'hinglish') {
    const hasIndic = baseTexts.some((t) => HAS_DEVANAGARI_RE.test(t) || HAS_GURMUKHI_RE.test(t));
    if (hasIndic) {
      // Google source romanization (dt=rm) + deterministic phonetic fallback
      const gtxRoman = await googleGtxBatch(baseTexts, 'hi', true);
      if (gtxRoman && gtxRoman.some((t) => !HAS_DEVANAGARI_RE.test(t) && !HAS_GURMUKHI_RE.test(t))) {
        transformed = gtxRoman.map((line, i) =>
          HAS_DEVANAGARI_RE.test(line) || HAS_GURMUKHI_RE.test(line)
            ? romanizeIndicToHinglish(baseTexts[i])
            : line
        );
      } else {
        transformed = baseTexts.map(romanizeIndicToHinglish);
      }
    } else {
      // If text isn't Indic (e.g. English/foreign script or already Romanized Hinglish), transliterate to Hindi then Romanize cleanly only if non-Latin, else preserve Romanized Hinglish
      const hasNonAscii = baseTexts.some((t) => /[^\x00-\x7F]/.test(t));
      if (hasNonAscii) {
        const gtx = await googleGtxBatch(baseTexts, 'hi', true);
        transformed = gtx ? gtx.map(romanizeIndicToHinglish) : baseTexts;
      } else {
        transformed = baseTexts;
      }
    }
  } else if (lang === 'hindi') {
    const allAlreadyHindi = baseTexts.every((t) => HAS_DEVANAGARI_RE.test(t));
    if (allAlreadyHindi) {
      transformed = baseTexts;
    } else {
      transformed = (await googleGtxBatch(baseTexts, 'hi', false)) || baseTexts;
    }
  } else if (lang === 'english') {
    transformed = (await googleGtxBatch(baseTexts, 'en', false)) || baseTexts;
  }

  const finalTexts = transformed || baseTexts;
  const outSynced = syncedLines.map((l, idx) => ({
    time: l.time,
    text: finalTexts[idx] || l.text,
  }));
  const outPlain =
    syncedLines.length > 0
      ? outSynced.map((l) => l.text)
      : plainLines.map((l, idx) => finalTexts[idx] || l);

  return {
    syncedLines: outSynced,
    plainLines: outPlain,
    appliedLang: lang,
  };
}
