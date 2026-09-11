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
    fun testSpeechPacketPriority() {
        val packet = SpeechPacket(
            senderDeviceId = "Device_1",
            senderDeviceName = "Test Phone",
            targetLanguageIso = "ml",
            originalLanguageIso = "en",
            originalText = "Help me",
            translatedText = "എനിക്ക് സഹായിക്കൂ",
            priority = PriorityLevel.EMERGENCY_SOS
        )
        assertEquals(PriorityLevel.EMERGENCY_SOS, packet.priority)
    }
}
