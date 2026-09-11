package com.itantra.offline

import com.itantra.offline.model.Language
import com.itantra.offline.model.PriorityLevel
import com.itantra.offline.model.SpeechPacket
import com.itantra.offline.stt.DialectAwareSttEngine
import com.itantra.offline.stt.SpeechReconstructionEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class iTantraUnitTest {

    @Test
    fun testLanguageIsoMapping() {
        val malayalam = Language.fromIso("ml")
        assertEquals(Language.MALAYALAM, malayalam)
        assertEquals("മലയാളം", malayalam.nativeName)
    }

    @Test
    fun testDialectAwareSttInference() = runBlocking {
        val sttEngine = DialectAwareSttEngine()
        val result = sttEngine.transcribeAudio(
            pcmData = ByteArray(100),
            language = Language.MALAYALAM,
            selectedDialect = "Malabar Malayalam"
        )
        assertEquals("എനിക്ക് സഹായിക്കൂ", result.text)
        assertTrue(result.latencyMs < 200)
    }

    @Test
    fun testSpeechReconstructionEmergencyAlert() {
        val reconstructor = SpeechReconstructionEngine()
        val output = reconstructor.reconstructDegradedSpeech(
            rawFragment = "Help... border grid...",
            targetLanguage = Language.ENGLISH,
            acousticPitchLevel = 0.85f
        )
        assertTrue(output.isEmergencyAlert)
        assertTrue(output.confidenceScore > 0.90f)
    }

    @Test
    fun testEnglishSttInference() = runBlocking {
        val sttEngine = DialectAwareSttEngine()
        val result = sttEngine.transcribeAudio(
            pcmData = ByteArray(100),
            language = Language.ENGLISH,
            selectedDialect = "Indian Standard English"
        )
        assertEquals("Help me", result.text)
        assertEquals(Language.ENGLISH, result.language)
        assertTrue(result.latencyMs < 200)
    }

    @Test
    fun testEnglishSpeechReconstruction() {
        val reconstructor = SpeechReconstructionEngine()
        val output = reconstructor.reconstructDegradedSpeech(
            rawFragment = "Mayday... sos evac required",
            targetLanguage = Language.ENGLISH,
            acousticPitchLevel = 0.85f
        )
        assertTrue(output.isEmergencyAlert)
        assertTrue(output.reconstructedText.contains("SOS signal received") || output.reconstructedText.contains("EMERGENCY"))
        assertTrue(output.confidenceScore >= 0.90f)
    }

    @Test
    fun testEnglishTranslationMatrix() {
        val translatedFromHindi = Language.translate("मेरी मदद करो", Language.HINDI, Language.ENGLISH)
        assertEquals("Help me", translatedFromHindi)

        val translatedFromMalayalam = Language.translate("എനിക്ക് സഹായിക്കൂ", Language.MALAYALAM, Language.ENGLISH)
        assertEquals("Help me", translatedFromMalayalam)
    }

    @Test
    fun testSpeechPacketPriority() {
        val packet = SpeechPacket(
            senderDeviceId = "Device_1",
            senderDeviceName = "Test Phone",
            targetLanguageIso = "en",
            originalLanguageIso = "hi",
            originalText = "मेरी मदद करो",
            translatedText = "Help me",
            priority = PriorityLevel.EMERGENCY_SOS
        )
        assertEquals(PriorityLevel.EMERGENCY_SOS, packet.priority)
        assertEquals("en", packet.targetLanguageIso)
        assertEquals("Help me", packet.translatedText)
    }
}
