package com.freepodcast.data.remote.directory

import java.text.Normalizer
import java.util.Locale

enum class ScriptFamily {
    LATIN,
    ARABIC,
    CYRILLIC,
    DEVANAGARI,
    CJK_JAPANESE,
}

data class ContentLanguageOption(
    val code: String,
    val nativeName: String,
    val archiveTerms: List<String>,
    val radioBrowserName: String,
    val defaultCountryCode: String,
    val scriptFamily: ScriptFamily,
)

/**
 * Pure Kotlin JVM-testable content language normalization, script detection, filtering,
 * and directory server-side query optimization helpers.
 */
object ContentLanguageFilter {

    val SUPPORTED_LANGUAGES: List<ContentLanguageOption> = listOf(
        ContentLanguageOption(
            code = "es",
            nativeName = "Español",
            archiveTerms = listOf("Spanish", "spa"),
            radioBrowserName = "spanish",
            defaultCountryCode = "ES",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "ca",
            nativeName = "Català",
            archiveTerms = listOf("Catalan", "cat"),
            radioBrowserName = "catalan",
            defaultCountryCode = "ES",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "gl",
            nativeName = "Galego",
            archiveTerms = listOf("Galician", "glg"),
            radioBrowserName = "galician",
            defaultCountryCode = "ES",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "eu",
            nativeName = "Euskara",
            archiveTerms = listOf("Basque", "eus", "baq"),
            radioBrowserName = "basque",
            defaultCountryCode = "ES",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "en",
            nativeName = "English",
            archiveTerms = listOf("English", "eng"),
            radioBrowserName = "english",
            defaultCountryCode = "US",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "pt",
            nativeName = "Português",
            archiveTerms = listOf("Portuguese", "por"),
            radioBrowserName = "portuguese",
            defaultCountryCode = "BR",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "fr",
            nativeName = "Français",
            archiveTerms = listOf("French", "fre", "fra"),
            radioBrowserName = "french",
            defaultCountryCode = "FR",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "de",
            nativeName = "Deutsch",
            archiveTerms = listOf("German", "ger", "deu"),
            radioBrowserName = "german",
            defaultCountryCode = "DE",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "it",
            nativeName = "Italiano",
            archiveTerms = listOf("Italian", "ita"),
            radioBrowserName = "italian",
            defaultCountryCode = "IT",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "pl",
            nativeName = "Polski",
            archiveTerms = listOf("Polish", "pol"),
            radioBrowserName = "polish",
            defaultCountryCode = "PL",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "tr",
            nativeName = "Türkçe",
            archiveTerms = listOf("Turkish", "tur"),
            radioBrowserName = "turkish",
            defaultCountryCode = "TR",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "id",
            nativeName = "Bahasa Indonesia",
            archiveTerms = listOf("Indonesian", "ind"),
            radioBrowserName = "indonesian",
            defaultCountryCode = "ID",
            scriptFamily = ScriptFamily.LATIN,
        ),
        ContentLanguageOption(
            code = "hi",
            nativeName = "हिन्दी",
            archiveTerms = listOf("Hindi", "hin"),
            radioBrowserName = "hindi",
            defaultCountryCode = "IN",
            scriptFamily = ScriptFamily.DEVANAGARI,
        ),
        ContentLanguageOption(
            code = "ja",
            nativeName = "日本語",
            archiveTerms = listOf("Japanese", "jpn"),
            radioBrowserName = "japanese",
            defaultCountryCode = "JP",
            scriptFamily = ScriptFamily.CJK_JAPANESE,
        ),
        ContentLanguageOption(
            code = "ar",
            nativeName = "العربية",
            archiveTerms = listOf("Arabic", "ara"),
            radioBrowserName = "arabic",
            defaultCountryCode = "SA",
            scriptFamily = ScriptFamily.ARABIC,
        ),
    )

    private val SUPPORTED_BY_CODE: Map<String, ContentLanguageOption> =
        SUPPORTED_LANGUAGES.associateBy { it.code }

    fun optionFor(code: String?): ContentLanguageOption? {
        val clean = code?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (clean.isEmpty()) return null
        return SUPPORTED_BY_CODE[clean]
    }

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_VALUE_DELIMITERS = charArrayOf(',', ';', '/', '|')

    private val UNKNOWN_LANGUAGE_TOKENS = setOf(
        "und", "unknown", "none", "n/a", "na", "all", "other", "various", "mul", "zxx",
    )

    private val LANGUAGE_ALIASES: Map<String, String> = buildMap {
        // Supported languages
        listOf("es", "spa", "spanish", "espanol", "castellano", "castilian").forEach { put(it, "es") }
        listOf("ca", "cat", "catalan", "catala", "valenciano", "valencia").forEach { put(it, "ca") }
        listOf("gl", "glg", "galician", "galego", "gallego").forEach { put(it, "gl") }
        listOf("eu", "eus", "baq", "basque", "euskara", "euskera", "vasco").forEach { put(it, "eu") }
        listOf("en", "eng", "english", "ingles").forEach { put(it, "en") }
        listOf("pt", "por", "portuguese", "portugues").forEach { put(it, "pt") }
        listOf("fr", "fre", "fra", "french", "francais").forEach { put(it, "fr") }
        listOf("de", "ger", "deu", "german", "deutsch", "aleman").forEach { put(it, "de") }
        listOf("it", "ita", "italian", "italiano").forEach { put(it, "it") }
        listOf("pl", "pol", "polish", "polski").forEach { put(it, "pl") }
        listOf("tr", "tur", "turkish", "turkce").forEach { put(it, "tr") }
        listOf("id", "ind", "indonesian", "bahasa indonesia", "bahasa").forEach { put(it, "id") }
        listOf("hi", "hin", "hindi", "हिन्दी", "हिंदी").forEach { put(it, "hi") }
        listOf("ja", "jpn", "japanese", "japones", "日本語").forEach { put(it, "ja") }
        listOf("ar", "ara", "arabic", "arabe", "العربية").forEach { put(it, "ar") }

        // Generic ISO languages for accurate mismatch detection
        listOf("ru", "rus", "russian", "ruso", "русский").forEach { put(it, "ru") }
        listOf("uk", "ukr", "ukrainian", "українська").forEach { put(it, "uk") }
        listOf("bg", "bul", "bulgarian", "български").forEach { put(it, "bg") }
        listOf("sr", "srp", "serbian").forEach { put(it, "sr") }
        listOf("be", "bel", "belarusian").forEach { put(it, "be") }
        listOf("mk", "mkd", "mac", "macedonian").forEach { put(it, "mk") }
        listOf("zh", "chi", "zho", "chinese", "mandarin", "cantonese", "chino", "中文").forEach { put(it, "zh") }
        listOf("ko", "kor", "korean", "coreano", "한국어").forEach { put(it, "ko") }
        listOf("nl", "dut", "nld", "dutch", "nederlands", "flemish").forEach { put(it, "nl") }
        listOf("sv", "swe", "swedish", "svenska").forEach { put(it, "sv") }
        listOf("da", "dan", "danish", "dansk").forEach { put(it, "da") }
        listOf("no", "nor", "nb", "nn", "norwegian", "norsk").forEach { put(it, "no") }
        listOf("fi", "fin", "finnish", "suomi").forEach { put(it, "fi") }
        listOf("el", "ell", "gre", "greek").forEach { put(it, "el") }
        listOf("he", "heb", "iw", "hebrew").forEach { put(it, "he") }
        listOf("cs", "ces", "cze", "czech").forEach { put(it, "cs") }
        listOf("sk", "slk", "slo", "slovak").forEach { put(it, "sk") }
        listOf("hu", "hun", "hungarian", "magyar").forEach { put(it, "hu") }
        listOf("ro", "ron", "rum", "romanian", "romana").forEach { put(it, "ro") }
        listOf("fa", "per", "fas", "persian", "farsi").forEach { put(it, "fa") }
        listOf("ur", "urd", "urdu").forEach { put(it, "ur") }
        listOf("th", "tha", "thai").forEach { put(it, "th") }
        listOf("vi", "vie", "vietnamese").forEach { put(it, "vi") }
        listOf("bn", "ben", "bengali").forEach { put(it, "bn") }
        listOf("ta", "tam", "tamil").forEach { put(it, "ta") }
        listOf("mr", "mar", "marathi").forEach { put(it, "mr") }
        listOf("ne", "nep", "nepali").forEach { put(it, "ne") }
        listOf("ms", "msa", "may", "malay").forEach { put(it, "ms") }
        listOf("tl", "tgl", "fil", "tagalog", "filipino").forEach { put(it, "tl") }
        listOf("hr", "hrv", "croatian").forEach { put(it, "hr") }
        listOf("sl", "slv", "slovenian").forEach { put(it, "sl") }
        listOf("et", "est", "estonian").forEach { put(it, "et") }
        listOf("lv", "lav", "latvian").forEach { put(it, "lv") }
        listOf("lt", "lit", "lithuanian").forEach { put(it, "lt") }
        listOf("sw", "swa", "swahili").forEach { put(it, "sw") }
        listOf("la", "lat", "latin").forEach { put(it, "la") }
        listOf("eo", "epo", "esperanto").forEach { put(it, "eo") }
    }

    private val ALIGNED_STORE_COUNTRIES: Map<String, Set<String>> = mapOf(
        "es" to setOf(
            "ES", "MX", "AR", "CO", "CL", "PE", "VE", "EC", "GT", "CU",
            "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR",
        ),
        "ca" to setOf("ES", "AD"),
        "gl" to setOf("ES"),
        "eu" to setOf("ES", "FR"),
        "en" to setOf("US", "GB", "CA", "AU", "NZ", "IE", "ZA", "IN", "SG", "PH", "NG", "KE"),
        "pt" to setOf("BR", "PT", "AO", "MZ"),
        "fr" to setOf("FR", "CA", "BE", "CH", "LU", "MC", "SN", "CI", "MA", "TN", "DZ"),
        "de" to setOf("DE", "AT", "CH", "LI", "LU"),
        "it" to setOf("IT", "CH", "SM", "VA"),
        "pl" to setOf("PL"),
        "tr" to setOf("TR", "CY"),
        "id" to setOf("ID"),
        "hi" to setOf("IN"),
        "ja" to setOf("JP"),
        "ar" to setOf("SA", "EG", "AE", "MA", "DZ", "TN", "JO", "LB", "IQ", "KW", "QA", "OM", "BH"),
    )

    private val EXTRA_ARCHIVE_TERMS: Map<String, List<String>> = mapOf(
        "ru" to listOf("Russian", "rus"),
        "zh" to listOf("Chinese", "chi", "zho"),
        "ko" to listOf("Korean", "kor"),
        "nl" to listOf("Dutch", "dut", "nld"),
        "sv" to listOf("Swedish", "swe"),
        "uk" to listOf("Ukrainian", "ukr"),
        "el" to listOf("Greek", "gre", "ell"),
        "la" to listOf("Latin", "lat"),
    )

    private val EXTRA_RADIO_BROWSER_NAMES: Map<String, String> = mapOf(
        "ru" to "russian",
        "zh" to "chinese",
        "ko" to "korean",
        "nl" to "dutch",
        "sv" to "swedish",
        "uk" to "ukrainian",
        "el" to "greek",
        "ro" to "romanian",
        "hu" to "hungarian",
        "cs" to "czech",
    )

    private val CYRILLIC_CODES = setOf("ru", "uk", "bg", "sr", "be", "mk", "kk", "ky", "tg")
    private val ARABIC_CODES = setOf("ar", "fa", "ur")
    private val DEVANAGARI_CODES = setOf("hi", "mr", "ne", "sa")
    private val CJK_CODES = setOf("ja", "zh", "ko")

    fun normalizeLanguageCode(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        if (trimmed.indexOfAny(MULTI_VALUE_DELIMITERS) >= 0) {
            for (part in trimmed.split(*MULTI_VALUE_DELIMITERS)) {
                val normalized = normalizeSingleLanguageToken(part)
                if (normalized != null) return normalized
            }
            return null
        }

        return normalizeSingleLanguageToken(trimmed)
    }

    private fun normalizeSingleLanguageToken(token: String): String? {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return null

        val lowerRaw = trimmed.lowercase(Locale.ROOT)
        if (lowerRaw in UNKNOWN_LANGUAGE_TOKENS) return null
        LANGUAGE_ALIASES[lowerRaw]?.let { return it }

        val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
        val asciiLower = DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .trim()
        if (asciiLower.isEmpty() || asciiLower in UNKNOWN_LANGUAGE_TOKENS) return null

        LANGUAGE_ALIASES[asciiLower]?.let { return it }

        val primarySubtag = asciiLower.substringBefore('-').substringBefore('_').trim()
        if (primarySubtag.isEmpty() || primarySubtag in UNKNOWN_LANGUAGE_TOKENS) return null

        LANGUAGE_ALIASES[primarySubtag]?.let { return it }

        if (primarySubtag.length == 2 && primarySubtag[0] in 'a'..'z' && primarySubtag[1] in 'a'..'z') {
            return primarySubtag
        }

        return null
    }

    fun detectTitleScript(text: String): ScriptFamily? {
        if (text.isEmpty()) return null

        var latinCount = 0
        var arabicCount = 0
        var cyrillicCount = 0
        var devanagariCount = 0
        var cjkCount = 0

        for (i in text.indices) {
            val code = text[i].code
            when {
                code in 0x0041..0x005A ||
                    code in 0x0061..0x007A ||
                    (code in 0x00C0..0x00FF && code != 0x00D7 && code != 0x00F7) ||
                    code in 0x0100..0x024F ||
                    code in 0x1E00..0x1EFF -> latinCount++

                code in 0x0600..0x06FF ||
                    code in 0x0750..0x077F ||
                    code in 0x08A0..0x08FF ||
                    code in 0xFB50..0xFDFF ||
                    code in 0xFE70..0xFEFF -> arabicCount++

                code in 0x0400..0x052F -> cyrillicCount++

                code in 0x0900..0x097F -> devanagariCount++

                code in 0x3040..0x30FF ||
                    code in 0x3400..0x4DBF ||
                    code in 0x4E00..0x9FFF ||
                    code in 0xAC00..0xD7AF -> cjkCount++
            }
        }

        val total = latinCount + arabicCount + cyrillicCount + devanagariCount + cjkCount
        if (total == 0) return null

        var bestNonLatinScript: ScriptFamily? = null
        var bestNonLatinCount = 0

        if (arabicCount > bestNonLatinCount) {
            bestNonLatinCount = arabicCount
            bestNonLatinScript = ScriptFamily.ARABIC
        }
        if (cyrillicCount > bestNonLatinCount) {
            bestNonLatinCount = cyrillicCount
            bestNonLatinScript = ScriptFamily.CYRILLIC
        }
        if (devanagariCount > bestNonLatinCount) {
            bestNonLatinCount = devanagariCount
            bestNonLatinScript = ScriptFamily.DEVANAGARI
        }
        if (cjkCount > bestNonLatinCount) {
            bestNonLatinCount = cjkCount
            bestNonLatinScript = ScriptFamily.CJK_JAPANESE
        }

        return if (bestNonLatinScript != null && bestNonLatinCount >= latinCount) {
            bestNonLatinScript
        } else {
            ScriptFamily.LATIN
        }
    }

    fun matchesContentLanguages(
        declaredLanguage: String?,
        title: String,
        allowedCodes: Set<String>,
        allowUnknownLanguage: Boolean = true,
    ): Boolean {
        if (allowedCodes.isEmpty()) return true

        val declaredCodes = extractDeclaredCodes(declaredLanguage)
        if (declaredCodes.isNotEmpty()) {
            return declaredCodes.any { it in allowedCodes }
        }

        val detectedScript = detectTitleScript(title)
        if (detectedScript != null && detectedScript != ScriptFamily.LATIN) {
            val allowedUsesScript = allowedCodes.any { code ->
                scriptFamilyForLanguage(code) == detectedScript
            }
            if (!allowedUsesScript) return false
        }

        return allowUnknownLanguage
    }

    fun isExplicitLanguageMatch(
        declaredLanguage: String?,
        allowedCodes: Set<String>,
    ): Boolean {
        if (allowedCodes.isEmpty()) return false
        val declaredCodes = extractDeclaredCodes(declaredLanguage)
        if (declaredCodes.isEmpty()) return false
        return declaredCodes.any { it in allowedCodes }
    }

    private fun extractDeclaredCodes(declaredLanguage: String?): List<String> {
        val trimmed = declaredLanguage?.trim().orEmpty()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.indexOfAny(MULTI_VALUE_DELIMITERS) < 0) {
            val single = normalizeSingleLanguageToken(trimmed) ?: return emptyList()
            return listOf(single)
        }
        return trimmed.split(*MULTI_VALUE_DELIMITERS).mapNotNull(::normalizeSingleLanguageToken)
    }

    fun primaryStoreCountry(
        allowedCodes: Set<String>,
        deviceCountry: String,
    ): String {
        val cleanDevice = deviceCountry.trim()
            .uppercase(Locale.ROOT)
            .takeIf { it.length == 2 && it.all(Char::isLetter) }
            ?: "US"

        if (allowedCodes.size != 1) return cleanDevice

        val lang = allowedCodes.first().lowercase(Locale.ROOT)
        val aligned = ALIGNED_STORE_COUNTRIES[lang]
        if (aligned != null && cleanDevice in aligned) {
            return cleanDevice
        }

        return SUPPORTED_BY_CODE[lang]?.defaultCountryCode ?: cleanDevice
    }

    fun buildArchiveLanguageClause(allowedCodes: Set<String>): String? {
        if (allowedCodes.isEmpty()) return null

        val terms = LinkedHashSet<String>()
        for (rawCode in allowedCodes) {
            val code = rawCode.trim().lowercase(Locale.ROOT)
            if (code.isEmpty()) continue
            val option = SUPPORTED_BY_CODE[code]
            if (option != null) {
                terms.addAll(option.archiveTerms)
            } else {
                val extra = EXTRA_ARCHIVE_TERMS[code]
                if (extra != null) {
                    terms.addAll(extra)
                } else {
                    terms.add(code)
                }
            }
        }

        if (terms.isEmpty()) return null
        return "language:(${terms.joinToString(" OR ")})"
    }

    fun primaryRadioBrowserLanguage(allowedCodes: Set<String>): String? {
        if (allowedCodes.size != 1) return null
        val code = allowedCodes.first().trim().lowercase(Locale.ROOT)
        return SUPPORTED_BY_CODE[code]?.radioBrowserName ?: EXTRA_RADIO_BROWSER_NAMES[code]
    }

    private val SPOKEN_RADIO_TAGS = setOf(
        "news", "talk", "sports", "politics", "spoken", "information", "debate",
    )

    private val SPOKEN_RADIO_KEYWORDS = setOf(
        "news", "noticias", "noticies", "notícias", "albisteak", "talk",
        "deportes", "sports", "actualidad", "debate", "informativo",
        "informacion", "politics", "politica", "podcast",
    )

    fun isSpokenRadioContext(tag: String? = null, query: String = ""): Boolean {
        val cleanTag = tag?.trim()?.lowercase(Locale.ROOT)
        if (!cleanTag.isNullOrEmpty() && cleanTag in SPOKEN_RADIO_TAGS) {
            return true
        }

        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return false

        val lowerQuery = cleanQuery.lowercase(Locale.ROOT)
        val decomposed = Normalizer.normalize(cleanQuery, Normalizer.Form.NFD)
        val asciiLowerQuery = DIACRITICS_REGEX.replace(decomposed, "").lowercase(Locale.ROOT)

        return SPOKEN_RADIO_KEYWORDS.any { keyword ->
            lowerQuery.contains(keyword) || asciiLowerQuery.contains(keyword)
        }
    }

    fun shouldQuerySomaFm(
        allowedCodes: Set<String>,
        isMusicContext: Boolean,
    ): Boolean {
        return allowedCodes.isEmpty() || "en" in allowedCodes || isMusicContext
    }

    private fun scriptFamilyForLanguage(code: String): ScriptFamily {
        val lower = code.trim().lowercase(Locale.ROOT)
        SUPPORTED_BY_CODE[lower]?.let { return it.scriptFamily }
        return when (lower) {
            in ARABIC_CODES -> ScriptFamily.ARABIC
            in CYRILLIC_CODES -> ScriptFamily.CYRILLIC
            in DEVANAGARI_CODES -> ScriptFamily.DEVANAGARI
            in CJK_CODES -> ScriptFamily.CJK_JAPANESE
            else -> ScriptFamily.LATIN
        }
    }
}
