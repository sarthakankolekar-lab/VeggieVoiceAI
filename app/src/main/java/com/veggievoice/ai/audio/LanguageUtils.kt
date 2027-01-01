package com.veggievoice.ai.audio

/**
 * Pure-Kotlin language registry and auto-detection helper shared across
 * Android TextToSpeech, ViewModel session state, and offline fallbacks.
 */
object LanguageUtils {

    data class LanguageInfo(
        val code: String,
        val displayName: String,
        val ttsLocaleTag: String
    )

    val supportedLanguages: Map<String, LanguageInfo> = mapOf(
        "en" to LanguageInfo("en", "English", "en-IN"),
        "hi" to LanguageInfo("hi", "Hindi", "hi-IN"),
        "mr" to LanguageInfo("mr", "Marathi", "mr-IN"),
        "gu" to LanguageInfo("gu", "Gujarati", "gu-IN"),
        "bn" to LanguageInfo("bn", "Bengali", "bn-IN"),
        "ta" to LanguageInfo("ta", "Tamil", "ta-IN"),
        "te" to LanguageInfo("te", "Telugu", "te-IN"),
        "kn" to LanguageInfo("kn", "Kannada", "kn-IN"),
        "ml" to LanguageInfo("ml", "Malayalam", "ml-IN"),
        "pa" to LanguageInfo("pa", "Punjabi", "pa-IN"),
        "hinglish" to LanguageInfo("hinglish", "Hinglish", "hi-IN")
    )

    private val marathiWords = setOf(
        "माझ्याकडे", "आहे", "आहेत", "मला", "बनवा", "बनवू", "करा", "सांगा", "कसे", "किती",
        "मध्ये", "आणि", "बटाटा", "बटाटे", "कांदा", "भाजी", "लसूण", "मीठ", "मिरची", "हळद",
        "तुम्ही", "पाणी", "शिजवा", "शकता", "लागतील", "घाला", "वापरा", "बिना", "शिवाय", "किंवा",
        "काय", "पुढे", "करू", "कोथिंबीर", "तिखट"
    )

    private val hindiWords = setOf(
        "मेरे", "पास", "है", "हैं", "मुझे", "बनाएं", "बनाओ", "बनाने", "सकता", "सकते",
        "बताओ", "बताइए", "कैसे", "कितना", "कितने", "और", "आलू", "प्याज", "प्याज़", "टमाटर",
        "सब्ज़ी", "सब्जी", "आप", "थोड़ा", "डालें", "डालना", "चाहिए", "बिना", "नहीं", "आगे",
        "क्या", "करें", "मिनट", "लगेंगे", "धनिया", "नमक", "लहसुन", "अदरक"
    )

    private val romanHinglishMarkers = setOf(
        "mere", "paas", "pas", "hai", "hain", "aur", "aloo", "tamatar", "pyaz", "pyaaz",
        "kya", "banao", "bana", "banane", "banaye", "batao", "bataiye", "kaise", "kitna",
        "kitne", "bina", "nahi", "mujhe", "chahiye", "sabzi", "sabji", "karna", "karo",
        "mirch", "namak", "tel", "paani", "pani", "lehsun", "lahsun", "adrak", "aage",
        "thoda", "lagbhag", "mein", "liye", "aap", "sakte"
    )

    private val romanMarathiMarkers = setOf(
        "majhyakade", "majhya", "mazya", "aahe", "ahe", "aahet", "mala", "batata", "kanda",
        "bhaji", "kase", "kiti", "banva", "banvu", "sanga", "aani", "lasun", "mith",
        "mirchi", "halad", "tumhi", "shijva", "shakta", "lagtil"
    )

    private val clearEnglishMarkers = setOf(
        "i", "have", "suggest", "something", "what", "can", "cook", "make", "how", "much",
        "should", "add", "without", "next", "recipe", "explain", "minutes", "minute",
        "only", "actually", "please", "dish", "dishes", "skip", "garlic", "onion", "oil",
        "potato", "potatoes", "tomato", "tomatoes", "water", "salt"
    )

    fun normalizeCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().lowercase().replace('_', '-')
        if (cleaned == "hinglish") return "hinglish"
        val base = cleaned.substringBefore('-')
        return if (base in supportedLanguages) base else null
    }

    fun infoFor(code: String?): LanguageInfo {
        val norm = normalizeCode(code) ?: "en"
        return supportedLanguages[norm] ?: supportedLanguages.getValue("en")
    }

    /**
     * Automatically detects the language from text script/keywords, STT hint, and current session language.
     */
    fun detectLanguage(
        text: String,
        sttLanguageCode: String? = null,
        fallbackLanguage: String = "en"
    ): LanguageInfo {
        val cleaned = text.trim()
        val sttCode = normalizeCode(sttLanguageCode)
        val fallback = normalizeCode(fallbackLanguage) ?: "en"

        if (cleaned.isEmpty()) return infoFor(sttCode ?: fallback)

        // Non-Devanagari Indian scripts
        for (ch in cleaned) {
            when (ch.code) {
                in 0x0A80..0x0AFF -> return infoFor("gu")
                in 0x0980..0x09FF -> return infoFor("bn")
                in 0x0A00..0x0A7F -> return infoFor("pa")
                in 0x0B80..0x0BFF -> return infoFor("ta")
                in 0x0C00..0x0C7F -> return infoFor("te")
                in 0x0C80..0x0CFF -> return infoFor("kn")
                in 0x0D00..0x0D7F -> return infoFor("ml")
            }
        }

        // Devanagari: Hindi vs Marathi
        if (cleaned.any { it.code in 0x0900..0x097F }) {
            val words = Regex("[\\u0900-\\u097F]+").findAll(cleaned).map { it.value }.toSet()
            var mrScore = words.count { it in marathiWords }
            val hiScore = words.count { it in hindiWords }
            if ('ळ' in cleaned || 'ऱ' in cleaned) mrScore += 2
            return when {
                mrScore > hiScore -> infoFor("mr")
                hiScore > mrScore -> infoFor("hi")
                sttCode == "mr" || sttCode == "hi" -> infoFor(sttCode)
                fallback == "mr" || fallback == "hi" -> infoFor(fallback)
                else -> infoFor("hi")
            }
        }

        // Latin script: Romanized Marathi, Hinglish, or English
        val lower = cleaned.lowercase()
        val wordSet = Regex("[a-z']+").findAll(lower).map { it.value }.toSet()
        val mrRoman = wordSet.count { it in romanMarathiMarkers }
        val hinglish = wordSet.count { it in romanHinglishMarkers }
        val english = wordSet.count { it in clearEnglishMarkers }

        if (mrRoman >= 2 || "majhyakade" in wordSet || (mrRoman >= 1 && "aahe" in wordSet)) {
            return infoFor("mr")
        }
        val strongHinglish = "mere paas" in lower || "mere pas" in lower ||
            "kya bana" in lower || "aage kya" in lower || "kitna tel" in lower ||
            "kitna paani" in lower || "bina lehsun" in lower || "bina pyaz" in lower
        if (hinglish >= 2 || strongHinglish) {
            return infoFor("hinglish")
        }
        if (english >= 2 && hinglish == 0 && mrRoman == 0) {
            return infoFor("en")
        }
        if (sttCode != null && sttCode != "en") return infoFor(sttCode)
        if (sttCode == "en" && english >= 1) return infoFor("en")
        return infoFor(fallback)
    }

    /**
     * Ordered candidate BCP-47 locale tags to try when initializing Android TextToSpeech.
     */
    fun ttsFallbackLocaleTags(languageOrLocaleTag: String): List<String> {
        val code = normalizeCode(languageOrLocaleTag) ?: "en"
        return when (code) {
            "hi" -> listOf("hi-IN", "hi", "en-IN", "en")
            "hinglish" -> listOf("hi-IN", "hi", "en-IN", "en")
            "mr" -> listOf("mr-IN", "mr", "hi-IN", "hi", "en-IN", "en")
            "gu" -> listOf("gu-IN", "gu", "hi-IN", "en-IN", "en")
            "bn" -> listOf("bn-IN", "bn", "hi-IN", "en-IN", "en")
            "ta" -> listOf("ta-IN", "ta", "en-IN", "en")
            "te" -> listOf("te-IN", "te", "en-IN", "en")
            "kn" -> listOf("kn-IN", "kn", "en-IN", "en")
            "ml" -> listOf("ml-IN", "ml", "en-IN", "en")
            "pa" -> listOf("pa-IN", "pa", "hi-IN", "en-IN", "en")
            else -> listOf("en-IN", "en")
        }
    }
}
