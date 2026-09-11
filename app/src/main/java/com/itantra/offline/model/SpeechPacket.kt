package com.itantra.offline.model

/**
 * Priority levels for P2P transport network frames.
 */
enum class PriorityLevel {
    ROUTINE,
    NORMAL,
    HIGH,
    EMERGENCY_SOS // Preempts all routine traffic, triggers max volume override
}

/**
 * Data packet wrapper for P2P audio streaming & STT text transmission.
 */
data class SpeechPacket(
    val packetId: String = java.util.UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val senderDeviceId: String,
    val senderDeviceName: String,
    val targetLanguageIso: String,
    val originalLanguageIso: String,
    val originalText: String,
    val translatedText: String,
    val audioPcmData: ByteArray? = null,
    val priority: PriorityLevel = PriorityLevel.NORMAL,
    val dialectTag: String = "Standard",
    val latencyMs: Long = 0,
    val rtfScore: Float = 0.18f, // Real Time Factor
    val isEmergency: Boolean = false,
    val isSpeechDegraded: Boolean = false,
    val reconstructionConfidence: Float = 1.0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as SpeechPacket

        if (packetId != other.packetId) return false
        if (timestamp != other.timestamp) return false
        if (senderDeviceId != other.senderDeviceId) return false
        if (priority != other.priority) return false
        if (originalText != other.originalText) return false

        return true
    }

    override fun hashCode(): Int {
        var result = packetId.hashCode()
        result = 31 * result + timestamp.hashCode()
        result = 31 * result + senderDeviceId.hashCode()
        result = 31 * result + priority.hashCode()
        result = 31 * result + originalText.hashCode()
        return result
    }
}
