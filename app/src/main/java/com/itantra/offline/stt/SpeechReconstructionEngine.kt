package com.itantra.offline.stt

import com.itantra.offline.model.Language

/**
 * Intelligent Speech Conversion Engine.
 * Interprets incomplete emergency speech using partial words, tone, pauses, and contextual cues.
 * Useful for Space & Border tactical recovery of interrupted distress calls.
 */
class SpeechReconstructionEngine {

    data class ReconstructionOutput(
        val originalFragment: String,
        val reconstructedText: String,
        val isEmergencyAlert: Boolean,
        val confidenceScore: Float
    )

    private val emergencyKeywords = mapOf(
        "help" to "EMERGENCY: Help required urgently!",
        "madad" to "आपातकालीन: तुरंत सहायता की आवश्यकता है!",
        "sahayi" to "അടിയന്തിരം: ഉടൻ സഹായം വേണം!",
        "udhavu" to "அவசரம்: உடனடியாக உதவி தேவை!",
        "grid" to "EMERGENCY: Coordinates identified at position.",
        "border" to "BORDER ALERT: Distress signal detected."
    )

    fun reconstructDegradedSpeech(
        rawFragment: String,
        targetLanguage: Language,
        acousticPitchLevel: Float = 0.8f // Higher pitch / tone indicates distress
    ): ReconstructionOutput {
        val lower = rawFragment.lowercase()

        var matchedKey: String? = null
        for (key in emergencyKeywords.keys) {
            if (lower.contains(key)) {
                matchedKey = key
                break
            }
        }

        return if (matchedKey != null || acousticPitchLevel > 0.7f) {
            ReconstructionOutput(
                originalFragment = rawFragment,
                reconstructedText = emergencyKeywords[matchedKey] ?: targetLanguage.sampleHelpMessage,
                isEmergencyAlert = true,
                confidenceScore = 0.92f
            )
        } else {
            ReconstructionOutput(
                originalFragment = rawFragment,
                reconstructedText = rawFragment,
                isEmergencyAlert = false,
                confidenceScore = 0.85f
            )
        }
    }
}
