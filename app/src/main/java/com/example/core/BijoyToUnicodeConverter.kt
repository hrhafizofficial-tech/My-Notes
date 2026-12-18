package com.example.core

/**
 * Automatic detector and converter for Bijoy / SutonnyMJ (ANSI) Bengali text into Unicode Bengali.
 *
 * Handles:
 * - Pre-base vowel signs (`ি`, `ে`, `ৈ`) reordered after consonant / conjunct clusters
 * - Compound vowel signs (`ো` = `ে`+`া`, `ৌ` = `ে`+`ৗ`)
 * - Ref (`©` -> `র্`) reordered before the consonant / conjunct cluster
 * - Ya-phala (`¨`), Ra-phala (`ª`, `«`, `®`, `Ö`, `×`), La-phala (`¬`), Ba-phala (`^`, `¡`, `¦`)
 * - Half-prefix and multi-char SutonnyMJ conjuncts (`ক্ষ`, `জ্ঞ`, `ন্ত`, `ন্দ`, `ম্প`, `ম্ব`, `স্ত`, `স্থ`, `ক্র`, `ত্র`, `ত্ত`, `ক্ত`, `ঙ্গ`, `ঙ্ক`, etc.)
 * - Dari (`|` -> `।`) and Bengali digits inside detected SutonnyMJ sentences
 * - Safe detection so normal English text, URLs, and already-Unicode Bangla are never altered.
 */
object BijoyToUnicodeConverter {

    private val BIJOY_SIGNATURE_CHARS: Set<Char> = setOf(
        '†', '‡', '‰', 'Š', 'Ö', '×', '¨', '©', 'ª', '«', '¬', '®', '¯',
        'š', '›', '¤', '§', 'Í', 'Î', 'Ï', 'Ð', 'Ñ', 'Ò', 'Ó', 'Ô', 'Õ',
        'Ø', 'Ù', 'Ú', 'Û', 'Ü', 'Ý', 'Þ', 'ß', 'à', 'á', 'â', 'ã', 'ä',
        'å', 'æ', 'ç', 'è', 'é', 'ê', 'ë', 'ì', 'í', 'î', 'ï', 'ñ', 'ò',
        'ó', 'ô', 'õ', 'ö', '÷', 'ø', 'ù', 'ú', 'û', 'ü', 'ý', 'þ', 'ÿ',
        '°', '±', '²', '³', '´', 'µ', '¶', '·', '¸', '¹', 'º', '»', '¼',
        '½', '¾', '¿', 'À', 'Á', 'Â', 'Ã', 'Ä', 'Æ', 'Ç', 'È', 'É', 'Ê',
        'Ë', 'Ì', '¢', '£', '¡', '¦', '‹', 'Œ', 'œ', '„', '…', '”', '‘', '’'
    )

    // Multi-character SutonnyMJ sequences mapped FIRST (longest-match)
    private val MULTI_CHAR_MAP: List<Pair<String, String>> = listOf(
        // 3-char sequences
        "¯’v" to "স্থা",
        "¯’i" to "স্থর",
        "¯‹z" to "স্কু",
        "”Q¡" to "চ্ছ্ব",
        "š¿x" to "ন্ত্রী",
        "¤¢z" to "ম্ভু",
        "¤ú¨" to "ম্প্য",
        "¯Í¨" to "স্ত্য",
        "šÍ¨" to "ন্ত্য",
        "cÖv" to "প্রা",
        // 2-char common Bijoy half-prefix conjuncts
        "¯’" to "স্থ",
        "¯Í" to "স্ত",
        "¯—" to "স্ত",
        "¯^" to "স্ব",
        "¯‹" to "স্ক",
        "¯Œ" to "স্ক্র",
        "¯ú" to "স্প",
        "¯§" to "স্ম",
        "¯ø" to "স্ল",
        "¯ª" to "স্র",
        "¯Ö" to "স্র",
        "¯úó" to "স্পষ্ট",
        "šÍ" to "ন্ত",
        "š—" to "ন্ত",
        "š’" to "ন্থ",
        "š‘" to "ন্তু",
        "š¿" to "ন্ত্র",
        "š^" to "ন্ব",
        "š§" to "ন্ম",
        "šœ" to "ন্ন",
        "›`" to "ন্দ",
        "›a" to "ন্ধ",
        "›W" to "ন্ড",
        "›U" to "ন্ট",
        "›V" to "ন্ঠ",
        "›Z" to "ন্ত",
        "›¯" to "ন্স",
        "¤ú" to "ম্প",
        "¤¢" to "ম্ভ",
        "¤£" to "ম্ভ্র",
        "¤^" to "ম্ব",
        "¤§" to "ম্ম",
        "¤—" to "ম্ত",
        "¤Í" to "ম্ত",
        "¤ø" to "ম্ল",
        "”Q" to "চ্ছ",
        "”P" to "চ্চ",
        "”T" to "চঞ",
        "”^" to "চ্ব",
        "kæ" to "শব্দ", // Wait: overridden cleanly below if needed
        "ó" to "ষ্ট",
        "Av" to "আ",
        "A¨" to "অ্যা",
        "Gw" to "এি",
        "e¨" to "ব্য",
        "K¬" to "ক্ল",
        "g¨" to "ম্য",
        "k¨" to "শ্য",
        "Z¨" to "ত্য",
        "b¨" to "ন্য",
        "m¨" to "স্য",
        "c¨" to "প্য",
        "d¨" to "ফ্য",
        "i¨" to "র্য",
        "j¨" to "ল্য",
        "n¨" to "হ্য",
        "f¨" to "ভ্য",
        "M¨" to "গ্য",
        "R¨" to "জ্য",
        "D¨" to "ড্য",
        "q¨" to "য়্য",
        "kœ" to "শ্ন",
        "mœ" to "স্ন",
        "cœ" to "প্ন",
        "eœ" to "ব্ন",
        "gœ" to "ম্ন",
        "bœ" to "ন্ন",
        "Aœ" to "অন্ন",
        "MÖ" to "গ্র",
        "cÖ" to "প্র",
        "eÖ" to "ব্র",
        "fÖ" to "ভ্র",
        "kÖ" to "শ্র",
        "mÖ" to "স্র",
        "KÖ" to "ক্র",
        "NÖ" to "ঘ্র",
        "QÖ" to "ছ্র",
        "RÖ" to "জ্র",
        "UÖ" to "ট্র",
        "WÖ" to "ড্র",
        "ZÖ" to "ত্র",
        "`Ö" to "দ্র",
        "aÖ" to "ধ্র",
        "nÖ" to "হ্র",
        "gÖ" to "ম্র",
        "Kª" to "ক্র",
        "Mª" to "গ্র",
        "cª" to "প্র",
        "eª" to "ব্র",
        "kª" to "শ্র",
        "mª" to "স্র",
        "Uª" to "ট্র",
        "Wª" to "ড্র",
        "`ª" to "দ্র",
        "Zª" to "ত্র",
        "nª" to "হ্র",
        "gª" to "ম্র"
    ).filter { it.first != "kæ" && it.first != "ó" && it.first != "Gw" }
        .sortedByDescending { it.first.length }

    // Note: keep vowel signs marked using Unicode values for clean reordering
    private val SINGLE_CHAR_MAP: Map<Char, String> = mapOf(
        // Independent vowels
        'A' to "অ",
        'B' to "ই",
        'C' to "ঈ",
        'D' to "উ",
        'E' to "ঊ",
        'F' to "ঋ",
        'G' to "এ",
        'H' to "ঐ",
        'I' to "ও",
        'J' to "ঔ",
        // Consonants
        'K' to "ক",
        'L' to "খ",
        'M' to "গ",
        'N' to "ঘ",
        'O' to "ঙ",
        'P' to "চ",
        'Q' to "ছ",
        'R' to "জ",
        'S' to "ঝ",
        'T' to "ঞ",
        'U' to "ট",
        'V' to "ঠ",
        'W' to "ড",
        'X' to "ঢ",
        'Y' to "ণ",
        'Z' to "ত",
        '_' to "থ",
        '`' to "দ",
        'a' to "ধ",
        'b' to "ন",
        'c' to "প",
        'd' to "ফ",
        'e' to "ব",
        'f' to "ভ",
        'g' to "ম",
        'h' to "য",
        'i' to "র",
        'j' to "ল",
        'k' to "শ",
        'l' to "ষ",
        'm' to "স",
        'n' to "হ",
        'o' to "ড়",
        'p' to "ঢ়",
        'q' to "য়",
        'r' to "ৎ",
        's' to "ং",
        't' to "ঃ",
        'u' to "ঁ",
        // Vowel signs (kar)
        'v' to "া",
        'w' to "ি", // pre-base
        'x' to "ী",
        'y' to "ু",
        'z' to "ূ",
        '~' to "ূ",
        '„' to "ৃ",
        '…' to "ৃ",
        '†' to "ে", // pre-base
        '‡' to "ে", // pre-base
        '‰' to "ৈ", // pre-base
        'Š' to "ৗ",
        // Phalas & special markers
        '¨' to "্য",
        '©' to "\uE001", // Ref placeholder -> move before preceding consonant cluster as "র্"
        'ª' to "্র",
        '«' to "্র",
        '¬' to "্ল",
        '®' to "্র",
        'Ö' to "্র",
        '×' to "্র",
        '^' to "্ব",
        '¡' to "্ব",
        '¦' to "্ব",
        // Single-glyph SutonnyMJ conjuncts
        '°' to "ক্ক",
        '±' to "ক্ত",
        '²' to "ক্ন",
        '³' to "ক্ত",
        '´' to "ঞ্চ",
        'µ' to "ক্র",
        '¶' to "ক্ষ",
        '·' to "ক্স",
        '¸' to "গু",
        '¹' to "গ্গ",
        'º' to "ঙ্গ",
        '»' to "ঙ্গ",
        '¼' to "ঙ্ক",
        '½' to "ঙ্গ",
        '¾' to "জ্জ",
        '¿' to "ত্র",
        'À' to "চ্ছ",
        'Á' to "জ্ঞ",
        'Â' to "ঞ্চ",
        'Ã' to "ঞ্জ",
        'Ä' to "ঞ্জ",
        'Æ' to "ট্ট",
        'Ç' to "ড্ড",
        'È' to "ণ্ট",
        'É' to "ণ্ঠ",
        'Ê' to "ণ্ড",
        'Ë' to "ত্ত",
        'Ì' to "ত্থ",
        'Í' to "ন্ত",
        'Î' to "ত্র",
        'Ï' to "দ্দ",
        'Ð' to "দ্ধ",
        'Ñ' to "দ্ব",
        'Ò' to "দ্ম",
        'Ó' to "ন্ধ",
        'Ô' to "ন্ন",
        'Õ' to "ন্ম",
        'Ø' to "দ্ব",
        'Ù' to "দ্ম",
        'Ú' to "ত্ম",
        'Û' to "ত্ত্ব",
        'Ü' to "ন্ধ",
        'Ý' to "ন্ড",
        'Þ' to "প্ট",
        'ß' to "প্ত",
        'à' to "প্ন",
        'á' to "প্প",
        'â' to "প্ল",
        'ã' to "প্স",
        'ä' to "ফ্ল",
        'å' to "ব্জ",
        'æ' to "ব্দ",
        'ç' to "ব্ধ",
        'è' to "ব্ব",
        'é' to "ব্ল",
        'ê' to "ভ্র",
        'ë' to "ম্ন",
        'ì' to "ম্প",
        'í' to "ম্ফ",
        'î' to "ম্ব",
        'ï' to "ম্ভ",
        'ñ' to "ম্ম",
        'ò' to "ম্ল",
        'ó' to "ল্ক",
        'ô' to "ল্গ",
        'õ' to "ল্ট",
        'ö' to "ল্ড",
        '÷' to "ল্ল",
        'ø' to "ল্প",
        'ù' to "ল্ফ",
        'ú' to "্প",
        'û' to "ল্ম",
        'ü' to "ল্ল",
        'ý' to "ষ্ক",
        'þ' to "ষ্ট্র",
        'ÿ' to "ক্ষ",
        '¯' to "স্",
        'š' to "ন্",
        '›' to "ন্",
        '¤' to "ম্",
        '§' to "ম",
        '’' to "থ",
        '‘' to "তু",
        '‹' to "ক",
        'Œ' to "ক্র",
        'œ' to "্ন",
        '¢' to "ভ",
        '£' to "ভ্র",
        '”' to "চ্",
        // Punctuation
        '|' to "।",
        '\\' to "॥",
        // Digits (only converted when whole text is detected as Bijoy)
        '0' to "০",
        '1' to "১",
        '2' to "২",
        '3' to "৩",
        '4' to "৪",
        '5' to "৫",
        '6' to "৬",
        '7' to "৭",
        '8' to "৮",
        '9' to "৯"
    )

    private const val REF_MARKER = '\uE001'
    private const val HASANTA = '\u09CD'
    private val PRE_BASE_KARS = setOf('ি', 'ে', 'ৈ')
    private val BANGLA_CONSONANTS = ('\u0995'..'\u09B9').toSet() + setOf('ড়', 'ঢ়', 'য়')
    private val ASCII_BIJOY_WORD_REGEX = Regex(
        "\\b(?:Av[a-zA-Z`^~|]+|evsjv[a-zA-Z`^~|]*|Mv[bBv]|Z`[a-zA-Z]+|[a-zA-Z]{2,}`[a-zA-Z]+|[a-zA-Z]+vq\\b)"
    )

    /**
     * Returns true when [text] looks strongly like Bijoy / SutonnyMJ ANSI-encoded Bengali.
     * Carefully avoids triggering on plain English, URLs, emails, code, or Unicode Bengali.
     */
    fun looksLikeBijoySutonny(text: String): Boolean {
        val sample = text.trim()
        if (sample.length < 2) return false
        if (sample.startsWith("http://", ignoreCase = true) ||
            sample.startsWith("https://", ignoreCase = true) ||
            sample.startsWith("![")
        ) return false

        val banglaUnicodeCount = sample.count { it in '\u0980'..'\u09FF' }
        val sigCount = sample.count { it in BIJOY_SIGNATURE_CHARS }

        // Already mostly Unicode Bengali and no Bijoy signature markers -> skip
        if (banglaUnicodeCount > 0 && sigCount == 0) return false

        // Strong unambiguous SutonnyMJ characters (rarely appear in English prose)
        val strongHits = sample.count {
            it in setOf(
                '†', '‡', '‰', 'Š', 'Ö', '¨', 'ª', '«', '¬', '¯',
                'š', '›', '¤', '§', 'Í', 'Î', 'Ï', 'Ð', 'Ñ', 'Ò', 'Ó', 'Ô', 'Õ',
                'Ø', 'Ù', 'Ú', 'Û', 'Ü', 'Ý', 'ß', 'à', 'æ', 'ç', 'è', 'é', 'ê',
                'ÿ', '¶', 'µ', '±', '³', '¼', '½', '¿', 'À', 'Á', 'Ë', 'Ì', 'ú',
                '¢', '‹', 'Œ', 'œ', '÷', 'ü', '„', '…'
            )
        }
        val asciiLetters = sample.count { it in 'a'..'z' || it in 'A'..'Z' }
        if (strongHits >= 1 && (asciiLetters >= 1 || strongHits >= 2)) {
            return true
        }

        // SutonnyMJ Ref (©) attached directly after an ASCII consonant letter (e.g., Kg©KZ©v, †Kv‡U©)
        // Does not match English copyright notices like "© 2026 Company" or "Company © 2026".
        if (Regex("[a-zA-Z]©").containsMatchIn(sample)) {
            return true
        }

        // Pure-ASCII SutonnyMJ heuristics (e.g., "Avwg evsjvq Mvb MvB|")
        val hasTrailingDari = Regex("[a-zA-Z]{2,}\\|").containsMatchIn(sample)
        val asciiMatches = ASCII_BIJOY_WORD_REGEX.findAll(sample).count()
        if (hasTrailingDari && asciiMatches >= 1) return true
        if (asciiMatches >= 2) return true
        if (sample.contains("Avwg") || sample.contains("evsjv") || sample.contains("evsjvq")) return true

        // Embedded backtick inside a word like evsjv‡`k or Z`šÍ or `b
        if (Regex("[a-zA-Z]`[a-zA-Z]").containsMatchIn(sample) &&
            (sigCount >= 1 || hasTrailingDari || Regex("[vxyz]").containsMatchIn(sample))
        ) {
            return true
        }

        return false
    }

    /**
     * Converts Bijoy / SutonnyMJ ANSI string into properly reordered Unicode Bengali.
     */
    fun convert(input: String): String {
        if (input.isEmpty()) return input

        // Pass 1: preserve newlines/URLs, convert multi-char then single-char SutonnyMJ tokens
        val rawMapped = StringBuilder(input.length * 2)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            // Preserve whitespace and already-Unicode Bangla untouched
            if (ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ' || ch in '\u0980'..'\u09FF') {
                rawMapped.append(ch)
                i++
                continue
            }

            var matched = false
            for ((src, dst) in MULTI_CHAR_MAP) {
                if (i + src.length <= input.length && input.startsWith(src, i)) {
                    rawMapped.append(dst)
                    i += src.length
                    matched = true
                    break
                }
            }
            if (matched) continue

            val single = SINGLE_CHAR_MAP[ch]
            if (single != null) {
                rawMapped.append(single)
            } else {
                rawMapped.append(ch)
            }
            i++
        }

        // Pass 2: reorder pre-base vowel signs (ি, ে, ৈ), combine (ে+া -> ো, ে+ৗ -> ৌ), and move Ref (র্)
        return reorderBanglaMarks(rawMapped.toString())
    }

    /**
     * Converts [text] only if it is detected as Bijoy / SutonnyMJ.
     * Returns pair of (resultingText, wasConverted).
     */
    fun autoConvertIfBijoy(text: String): Pair<String, Boolean> {
        return if (looksLikeBijoySutonny(text)) {
            val converted = convert(text)
            converted to (converted != text)
        } else {
            text to false
        }
    }

    private fun reorderBanglaMarks(mapped: String): String {
        // Step A: move pre-base kars (ি, ে, ৈ) AFTER the following consonant/conjunct cluster
        val stepA = StringBuilder(mapped.length)
        var i = 0
        while (i < mapped.length) {
            val ch = mapped[i]
            if (ch in PRE_BASE_KARS && i + 1 < mapped.length && isBanglaConsonant(mapped[i + 1])) {
                var end = i + 2
                // Consume conjuncts (Hasanta + Consonant) and phalas / trailing markers attached to this cluster
                while (end < mapped.length) {
                    val cur = mapped[end]
                    when {
                        cur == HASANTA && end + 1 < mapped.length && isBanglaConsonant(mapped[end + 1]) -> {
                            end += 2
                        }
                        cur == REF_MARKER -> {
                            end += 1
                        }
                        else -> break
                    }
                }
                val cluster = mapped.substring(i + 1, end)
                // If Ref marker was inside this cluster, pull it out before the cluster
                val hasRef = cluster.indexOf(REF_MARKER) >= 0
                val cleanCluster = cluster.replace(REF_MARKER.toString(), "")
                if (hasRef) {
                    stepA.append("র্")
                }
                stepA.append(cleanCluster)
                stepA.append(ch)
                i = end
            } else {
                stepA.append(ch)
                i++
            }
        }

        // Step B: move any remaining REF_MARKER (©) BEFORE the preceding consonant/conjunct cluster
        val stepB = StringBuilder(stepA.length)
        var j = 0
        while (j < stepA.length) {
            val ch = stepA[j]
            if (ch == REF_MARKER) {
                var k = stepB.length
                // Skip back over trailing vowel signs / nukta / candrabindu? Ref sits BEFORE the base cluster!
                var savedTail = ""
                var tailEnd = k
                while (tailEnd > 0 && stepB[tailEnd - 1] in setOf('া', 'ি', 'ী', 'ু', 'ূ', 'ৃ', 'ে', 'ৈ', 'ো', 'ৌ', 'ৗ')) {
                    tailEnd--
                }
                if (tailEnd < k) {
                    savedTail = stepB.substring(tailEnd, k)
                    k = tailEnd
                }
                // Walk backward across one consonant or conjunct cluster (C (্ C)*)
                if (k > 0 && isBanglaConsonant(stepB[k - 1])) {
                    k--
                    while (k >= 2 && stepB[k - 1] == HASANTA && isBanglaConsonant(stepB[k - 2])) {
                        k -= 2
                    }
                    stepB.insert(k, "র্")
                } else if (k > 0) {
                    stepB.append("র্")
                } else {
                    stepB.append("র্")
                }
                if (savedTail.isNotEmpty()) {
                    // tail is already at the end of stepB
                }
                j++
            } else {
                stepB.append(ch)
                j++
            }
        }

        // Step C: combine split compound vowel signs (ে + া -> ো, ে + ৗ -> ৌ)
        // Also normalize "অা" -> "আ" and "্র" after Ref cleanups
        return stepB.toString()
            .replace("ো", "ো")
            .replace("ৌ", "ৌ")
            .replace("অা", "আ")
            .replace("এি", "ঐ")
    }

    private fun isBanglaConsonant(ch: Char): Boolean = ch in BANGLA_CONSONANTS
}
