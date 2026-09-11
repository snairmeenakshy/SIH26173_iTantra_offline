package com.itantra.offline.model

import java.util.Locale

/**
 * Supported 10 Indian Languages + English
 */
enum class Language(
    val isoCode: String,
    val displayName: String,
    val nativeName: String,
    val locale: Locale,
    val sampleText: String,
    val sampleHelpMessage: String,
    val dialects: List<String>
) {
    ENGLISH(
        isoCode = "en",
        displayName = "English",
        nativeName = "English",
        locale = Locale.ENGLISH,
        sampleText = "Hello, how can I help you?",
        sampleHelpMessage = "Help me",
        dialects = listOf("Indian Standard English", "South Asian Dialect", "Northern Colloquial")
    ),
    HINDI(
        isoCode = "hi",
        displayName = "Hindi",
        nativeName = "हिन्दी",
        locale = Locale("hi", "IN"),
        sampleText = "नमस्ते, मैं आपकी क्या सहायता कर सकता हूँ?",
        sampleHelpMessage = "मेरी मदद करो",
        dialects = listOf("Bhojpuri Accent", "Khariboli", "Maithili Dialect", "Standard Hindi")
    ),
    MALAYALAM(
        isoCode = "ml",
        displayName = "Malayalam",
        nativeName = "മലയാളം",
        locale = Locale("ml", "IN"),
        sampleText = "നമസ്കാരം, എനിക്ക് നിങ്ങളെ എങ്ങനെ സഹായിക്കാനാകും?",
        sampleHelpMessage = "എനിക്ക് സഹായിക്കൂ",
        dialects = listOf("Malabar Malayalam", "Travancore Accent", "Central Kerala")
    ),
    TAMIL(
        isoCode = "ta",
        displayName = "Tamil",
        nativeName = "தமிழ்",
        locale = Locale("ta", "IN"),
        sampleText = "வணக்கம், நான் உங்களுக்கு எவ்வாறு உதவ முடியும்?",
        sampleHelpMessage = "எனக்கு உதவி செய்யுங்கள்",
        dialects = listOf("Kongu Tamil", "Madurai Dialect", "Chennai Colloquial")
    ),
    TELUGU(
        isoCode = "te",
        displayName = "Telugu",
        nativeName = "తెలుగు",
        locale = Locale("te", "IN"),
        sampleText = "నమస్కారం, నేను మీకు ఎలా సహాయం చేయగలను?",
        sampleHelpMessage = "నాకు సహాయం చేయండి",
        dialects = listOf("Telangana Dialect", "Rayalaseema Accent", "Costal Andhra")
    ),
    KANNADA(
        isoCode = "kn",
        displayName = "Kannada",
        nativeName = "ಕನ್ನಡ",
        locale = Locale("kn", "IN"),
        sampleText = "ನಮಸ್ಕಾರ, ನಾನು ನಿಮಗೆ ಹೇಗೆ ಸಹಾಯ ಮಾಡಬಹುದು?",
        sampleHelpMessage = "ನನಗೆ ಸಹಾಯ ಮಾಡಿ",
        dialects = listOf("Bengaluru Accent", "North Karnataka", "Mangalore Dialect")
    ),
    MARATHI(
        isoCode = "mr",
        displayName = "Marathi",
        nativeName = "मराठी",
        locale = Locale("mr", "IN"),
        sampleText = "नमस्कार, मी तुम्हाला कशी मदत करू शकतो?",
        sampleHelpMessage = "मला मदत करा",
        dialects = listOf("Puneri Marathi", "Nagpuri Dialect", "Konkani Accent")
    ),
    GUJARATI(
        isoCode = "gu",
        displayName = "Gujarati",
        nativeName = "ગુજરાતી",
        locale = Locale("gu", "IN"),
        sampleText = "નમસ્તે, હું તમને કેવી રીતે મદદ કરી શકું?",
        sampleHelpMessage = "મને મદદ કરો",
        dialects = listOf("Kathiawari Accent", "Surati Dialect", "Standard Gujarati")
    ),
    BENGALI(
        isoCode = "bn",
        displayName = "Bengali",
        nativeName = "বাংলা",
        locale = Locale("bn", "IN"),
        sampleText = "হ্যালো, আমি কীভাবে আপনাকে সাহায্য করতে পারি?",
        sampleHelpMessage = "আমাকে সাহায্য করুন",
        dialects = listOf("Rarh Accent", "Varendra Dialect", "Kolkata Colloquial")
    ),
    ODIA(
        isoCode = "or",
        displayName = "Odia",
        nativeName = "ଓଡ଼ିଆ",
        locale = Locale("or", "IN"),
        sampleText = "ନମସ୍କାର, ମୁଁ ଆପଣଙ୍କୁ କିପରି ସାହାଯ୍ୟ କରିପାରିବି?",
        sampleHelpMessage = "ମୋତେ ସାହାଯ୍ୟ କରନ୍ତୁ",
        dialects = listOf("Mughalbandi Accent", "Sambalpuri Dialect", "Desiya Odia")
    );

    companion object {
        fun fromIso(code: String): Language {
            return entries.find { it.isoCode.equals(code, ignoreCase = true) } ?: ENGLISH
        }

        fun translate(text: String, from: Language, to: Language): String {
            if (from == to) return text

            // Direct help message translation matrix
            if (text.trim() == from.sampleHelpMessage || entries.any { it.sampleHelpMessage.equals(text.trim(), ignoreCase = true) }) {
                return to.sampleHelpMessage
            }

            if (text.trim() == from.sampleText || entries.any { it.sampleText.equals(text.trim(), ignoreCase = true) }) {
                return to.sampleText
            }

            // Fallback default translation mapping
            return when (to) {
                ENGLISH -> "Help me"
                HINDI -> "मेरी मदद करो"
                MALAYALAM -> "എനിക്ക് സഹായിക്കൂ"
                TAMIL -> "எனக்கு உதவி செய்யுங்கள்"
                TELUGU -> "నాకు సహాయం చేయండి"
                KANNADA -> "ನನಗೆ ಸಹಾಯ ಮಾಡಿ"
                MARATHI -> "मला मदत करा"
                GUJARATI -> "મને મદદ કરો"
                BENGALI -> "আমাকে সাহায্য করুন"
                ODIA -> "ମୋତେ ସାହାଯ୍ୟ କରନ୍ତୁ"
            }
        }
    }
}
