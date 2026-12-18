// Automatic Bijoy / SutonnyMJ (ANSI) -> Unicode Bengali converter for Web Companion

const BIJOY_SIGNATURE_CHARS = new Set([
  "†", "‡", "‰", "Š", "Ö", "×", "¨", "©", "ª", "«", "¬", "®", "¯",
  "š", "›", "¤", "§", "Í", "Î", "Ï", "Ð", "Ñ", "Ò", "Ó", "Ô", "Õ",
  "Ø", "Ù", "Ú", "Û", "Ü", "Ý", "Þ", "ß", "à", "á", "â", "ã", "ä",
  "å", "æ", "ç", "è", "é", "ê", "ë", "ì", "í", "î", "ï", "ñ", "ò",
  "ó", "ô", "õ", "ö", "÷", "ø", "ù", "ú", "û", "ü", "ý", "þ", "ÿ",
  "°", "±", "²", "³", "´", "µ", "¶", "·", "¸", "¹", "º", "»", "¼",
  "½", "¾", "¿", "À", "Á", "Â", "Ã", "Ä", "Æ", "Ç", "È", "É", "Ê",
  "Ë", "Ì", "¢", "£", "¡", "¦", "‹", "Œ", "œ", "„", "…", "”", "‘", "’"
]);

const STRONG_BIJOY_CHARS = new Set([
  "†", "‡", "‰", "Š", "Ö", "¨", "ª", "«", "¬", "¯",
  "š", "›", "¤", "§", "Í", "Î", "Ï", "Ð", "Ñ", "Ò", "Ó", "Ô", "Õ",
  "Ø", "Ù", "Ú", "Û", "Ü", "Ý", "ß", "à", "æ", "ç", "è", "é", "ê",
  "ÿ", "¶", "µ", "±", "³", "¼", "½", "¿", "À", "Á", "Ë", "Ì", "ú",
  "¢", "‹", "Œ", "œ", "÷", "ü", "„", "…"
]);

const MULTI_CHAR_MAP = [
  ["¯úó", "স্পষ্ট"],
  ["¯’v", "স্থা"],
  ["¯’i", "স্থর"],
  ["¯‹z", "স্কু"],
  ["”Q¡", "চ্ছ্ব"],
  ["š¿x", "ন্ত্রী"],
  ["¤¢z", "ম্ভু"],
  ["¤ú¨", "ম্প্য"],
  ["¯Í¨", "স্ত্য"],
  ["šÍ¨", "ন্ত্য"],
  ["cÖv", "প্রা"],
  ["¯’", "স্থ"],
  ["¯Í", "স্ত"],
  ["¯—", "স্ত"],
  ["¯^", "স্ব"],
  ["¯‹", "স্ক"],
  ["¯Œ", "স্ক্র"],
  ["¯ú", "স্প"],
  ["¯§", "স্ম"],
  ["¯ø", "স্ল"],
  ["¯ª", "স্র"],
  ["¯Ö", "স্র"],
  ["šÍ", "ন্ত"],
  ["š—", "ন্ত"],
  ["š’", "ন্থ"],
  ["š‘", "ন্তু"],
  ["š¿", "ন্ত্র"],
  ["š^", "ন্ব"],
  ["š§", "ন্ম"],
  ["šœ", "ন্ন"],
  ["›`", "ন্দ"],
  ["›a", "ন্ধ"],
  ["›W", "ন্ড"],
  ["›U", "ন্ট"],
  ["›V", "ন্ঠ"],
  ["›Z", "ন্ত"],
  ["›¯", "ন্স"],
  ["¤ú", "ম্প"],
  ["¤¢", "ম্ভ"],
  ["¤£", "ম্ভ্র"],
  ["¤^", "ম্ব"],
  ["¤§", "ম্ম"],
  ["¤—", "ম্ত"],
  ["¤Í", "ম্ত"],
  ["¤ø", "ম্ল"],
  ["”Q", "চ্ছ"],
  ["”P", "চ্চ"],
  ["”T", "চঞ"],
  ["”^", "চ্ব"],
  ["Av", "আ"],
  ["A¨", "অ্যা"],
  ["e¨", "ব্য"],
  ["K¬", "ক্ল"],
  ["g¨", "ম্য"],
  ["k¨", "শ্য"],
  ["Z¨", "ত্য"],
  ["b¨", "ন্য"],
  ["m¨", "স্য"],
  ["c¨", "প্য"],
  ["d¨", "ফ্য"],
  ["i¨", "র্য"],
  ["j¨", "ল্য"],
  ["n¨", "হ্য"],
  ["f¨", "ভ্য"],
  ["M¨", "গ্য"],
  ["R¨", "জ্য"],
  ["D¨", "ড্য"],
  ["q¨", "য়্য"],
  ["kœ", "শ্ন"],
  ["mœ", "স্ন"],
  ["cœ", "প্ন"],
  ["eœ", "ব্ন"],
  ["gœ", "ম্ন"],
  ["bœ", "ন্ন"],
  ["Aœ", "অন্ন"],
  ["MÖ", "গ্র"],
  ["cÖ", "প্র"],
  ["eÖ", "ব্র"],
  ["fÖ", "ভ্র"],
  ["kÖ", "শ্র"],
  ["mÖ", "স্র"],
  ["KÖ", "ক্র"],
  ["NÖ", "ঘ্র"],
  ["QÖ", "ছ্র"],
  ["RÖ", "জ্র"],
  ["UÖ", "ট্র"],
  ["WÖ", "ড্র"],
  ["ZÖ", "ত্র"],
  ["`Ö", "দ্র"],
  ["aÖ", "ধ্র"],
  ["nÖ", "হ্র"],
  ["gÖ", "ম্র"],
  ["Kª", "ক্র"],
  ["Mª", "গ্র"],
  ["cª", "প্র"],
  ["eª", "ব্র"],
  ["kª", "শ্র"],
  ["mª", "স্র"],
  ["Uª", "ট্র"],
  ["Wª", "ড্র"],
  ["`ª", "দ্র"],
  ["Zª", "ত্র"],
  ["nª", "হ্র"],
  ["gª", "ম্র"]
].sort((a, b) => b[0].length - a[0].length);

const REF_MARKER = "\uE001";
const HASANTA = "\u09CD";

const SINGLE_CHAR_MAP = {
  A: "অ", B: "ই", C: "ঈ", D: "উ", E: "ঊ", F: "ঋ", G: "এ", H: "ঐ", I: "ও", J: "ঔ",
  K: "ক", L: "খ", M: "গ", N: "ঘ", O: "ঙ", P: "চ", Q: "ছ", R: "জ", S: "ঝ", T: "ঞ",
  U: "ট", V: "ঠ", W: "ড", X: "ঢ", Y: "ণ", Z: "ত", _: "থ", "`": "দ", a: "ধ", b: "ন",
  c: "প", d: "ফ", e: "ব", f: "ভ", g: "ম", h: "য", i: "র", j: "ল", k: "শ", l: "ষ",
  m: "স", n: "হ", o: "ড়", p: "ঢ়", q: "য়", r: "ৎ", s: "ং", t: "ঃ", u: "ঁ",
  v: "া", w: "ি", x: "ী", y: "ু", z: "ূ", "~": "ূ", "„": "ৃ", "…": "ৃ",
  "†": "ে", "‡": "ে", "‰": "ৈ", "Š": "ৗ",
  "¨": "্য", "©": REF_MARKER, "ª": "্র", "«": "্র", "¬": "্ল", "®": "্র",
  "Ö": "্র", "×": "্র", "^": "্ব", "¡": "্ব", "¦": "্ব",
  "°": "ক্ক", "±": "ক্ত", "²": "ক্ন", "³": "ক্ত", "´": "ঞ্চ", "µ": "ক্র", "¶": "ক্ষ",
  "·": "ক্স", "¸": "গু", "¹": "গ্গ", "º": "ঙ্গ", "»": "ঙ্গ", "¼": "ঙ্ক", "½": "ঙ্গ",
  "¾": "জ্জ", "¿": "ত্র", "À": "চ্ছ", "Á": "জ্ঞ", "Â": "ঞ্চ", "Ã": "ঞ্জ", "Ä": "ঞ্জ",
  "Æ": "ট্ট", "Ç": "ড্ড", "È": "ণ্ট", "É": "ণ্ঠ", "Ê": "ণ্ড", "Ë": "ত্ত", "Ì": "ত্থ",
  "Í": "ন্ত", "Î": "ত্র", "Ï": "দ্দ", "Ð": "দ্ধ", "Ñ": "দ্ব", "Ò": "দ্ম", "Ó": "ন্ধ",
  "Ô": "ন্ন", "Õ": "ন্ম", "Ø": "দ্ব", "Ù": "দ্ম", "Ú": "ত্ম", "Û": "ত্ত্ব", "Ü": "ন্ধ",
  "Ý": "ন্ড", "Þ": "প্ট", "ß": "প্ত", "à": "প্ন", "á": "প্প", "â": "প্ল", "ã": "প্স",
  "ä": "ফ্ল", "å": "ব্জ", "æ": "ব্দ", "ç": "ব্ধ", "è": "ব্ব", "é": "ব্ল", "ê": "ভ্র",
  "ë": "ম্ন", "ì": "ম্প", "í": "ম্ফ", "î": "ম্ব", "ï": "ম্ভ", "ñ": "ম্ম", "ò": "ম্ল",
  "ó": "ল্ক", "ô": "ল্গ", "õ": "ল্ট", "ö": "ল্ড", "÷": "ল্ল", "ø": "ল্প", "ù": "ল্ফ",
  "ú": "্প", "û": "ল্ম", "ü": "ল্ল", "ý": "ষ্ক", "þ": "ষ্ট্র", "ÿ": "ক্ষ",
  "¯": "স্", "š": "ন্", "›": "ন্", "¤": "ম্", "§": "ম", "’": "থ", "‘": "তু",
  "‹": "ক", "Œ": "ক্র", "œ": "্ন", "¢": "ভ", "£": "ভ্র", "”": "চ্",
  "|": "।", "\\": "॥",
  0: "০", 1: "১", 2: "২", 3: "৩", 4: "৪", 5: "৫", 6: "৬", 7: "৭", 8: "৮", 9: "৯"
};

const PRE_BASE_KARS = new Set(["ি", "ে", "ৈ"]);
const POST_KARS = new Set(["া", "ি", "ী", "ু", "ূ", "ৃ", "ে", "ৈ", "ো", "ৌ", "ৗ"]);
const ASCII_BIJOY_WORD_REGEX = /\b(?:Av[a-zA-Z`^~|]+|evsjv[a-zA-Z`^~|]*|Mv[bBv]|Z`[a-zA-Z]+|[a-zA-Z]{2,}`[a-zA-Z]+|[a-zA-Z]+vq\b)/g;

function isBanglaConsonant(ch) {
  if (!ch) return false;
  const code = ch.charCodeAt(0);
  return (code >= 0x0995 && code <= 0x09B9) || ch === "ড়" || ch === "ঢ়" || ch === "য়";
}

function isBanglaUnicode(ch) {
  const code = ch.charCodeAt(0);
  return code >= 0x0980 && code <= 0x09FF;
}

export function looksLikeBijoySutonny(text) {
  const sample = String(text || "").trim();
  if (sample.length < 2) return false;
  if (/^https?:\/\//i.test(sample) || sample.startsWith("![")) return false;

  let banglaCount = 0;
  let sigCount = 0;
  let strongHits = 0;
  let asciiLetters = 0;

  for (const ch of sample) {
    if (isBanglaUnicode(ch)) banglaCount++;
    if (BIJOY_SIGNATURE_CHARS.has(ch)) sigCount++;
    if (STRONG_BIJOY_CHARS.has(ch)) strongHits++;
    if ((ch >= "a" && ch <= "z") || (ch >= "A" && ch <= "Z")) asciiLetters++;
  }

  if (banglaCount > 0 && sigCount === 0) return false;
  if (strongHits >= 1 && (asciiLetters >= 1 || strongHits >= 2)) return true;
  if (/[a-zA-Z]©/.test(sample)) return true;

  const hasTrailingDari = /[a-zA-Z]{2,}\|/.test(sample);
  const asciiMatches = (sample.match(ASCII_BIJOY_WORD_REGEX) || []).length;
  if (hasTrailingDari && asciiMatches >= 1) return true;
  if (asciiMatches >= 2) return true;
  if (sample.includes("Avwg") || sample.includes("evsjv") || sample.includes("evsjvq")) return true;
  if (/[a-zA-Z]`[a-zA-Z]/.test(sample) && (sigCount >= 1 || hasTrailingDari || /[vxyz]/.test(sample))) {
    return true;
  }
  return false;
}

function reorderBanglaMarks(mapped) {
  // Step A: move pre-base vowel signs after consonant/conjunct cluster
  let stepA = "";
  let i = 0;
  while (i < mapped.length) {
    const ch = mapped[i];
    if (PRE_BASE_KARS.has(ch) && i + 1 < mapped.length && isBanglaConsonant(mapped[i + 1])) {
      let end = i + 2;
      while (end < mapped.length) {
        const cur = mapped[end];
        if (cur === HASANTA && end + 1 < mapped.length && isBanglaConsonant(mapped[end + 1])) {
          end += 2;
        } else if (cur === REF_MARKER) {
          end += 1;
        } else {
          break;
        }
      }
      const cluster = mapped.slice(i + 1, end);
      const hasRef = cluster.includes(REF_MARKER);
      const cleanCluster = cluster.replaceAll(REF_MARKER, "");
      if (hasRef) stepA += "র্";
      stepA += cleanCluster + ch;
      i = end;
    } else {
      stepA += ch;
      i++;
    }
  }

  // Step B: move remaining REF_MARKER before preceding consonant cluster
  const out = [];
  for (let j = 0; j < stepA.length; j++) {
    const ch = stepA[j];
    if (ch === REF_MARKER) {
      let k = out.length;
      while (k > 0 && POST_KARS.has(out[k - 1])) k--;
      if (k > 0 && isBanglaConsonant(out[k - 1])) {
        k--;
        while (k >= 2 && out[k - 1] === HASANTA && isBanglaConsonant(out[k - 2])) {
          k -= 2;
        }
        out.splice(k, 0, "র্");
      } else {
        out.push("র্");
      }
    } else {
      out.push(ch);
    }
  }

  return out
    .join("")
    .replaceAll("ো", "ো")
    .replaceAll("ৌ", "ৌ")
    .replaceAll("অা", "আ")
    .replaceAll("এি", "ঐ");
}

export function convertBijoyToUnicode(input) {
  const src = String(input || "");
  if (!src) return src;

  let rawMapped = "";
  let i = 0;
  while (i < src.length) {
    const ch = src[i];
    if (ch === "\n" || ch === "\r" || ch === "\t" || ch === " " || isBanglaUnicode(ch)) {
      rawMapped += ch;
      i++;
      continue;
    }
    let matched = false;
    for (const [key, val] of MULTI_CHAR_MAP) {
      if (src.startsWith(key, i)) {
        rawMapped += val;
        i += key.length;
        matched = true;
        break;
      }
    }
    if (matched) continue;
    rawMapped += Object.prototype.hasOwnProperty.call(SINGLE_CHAR_MAP, ch) ? SINGLE_CHAR_MAP[ch] : ch;
    i++;
  }
  return reorderBanglaMarks(rawMapped);
}

export function autoConvertIfBijoy(text) {
  if (!looksLikeBijoySutonny(text)) return { text, converted: false };
  const out = convertBijoyToUnicode(text);
  return { text: out, converted: out !== text };
}
