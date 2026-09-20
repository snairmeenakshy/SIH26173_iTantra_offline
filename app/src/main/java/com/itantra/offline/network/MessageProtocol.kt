package com.itantra.offline.network

import com.itantra.offline.model.PriorityLevel
import com.itantra.offline.model.SpeechPacket
import org.json.JSONObject
import java.util.UUID

/**
 * JSON wire protocol for text packets.
 *
 * Wire format (UTF-8 string, carried inside TcpSocketChannel frames):
 * {"version":1,"messageId":"<uuid>","sourceLanguage":"en","targetLanguage":"ml",
 *  "priority":"NORMAL","type":"SPEECH","senderName":"Pixel 8","text":"Help me"}
 *
 * Handshake frames ("HELLO", "ACK", "READY") are plain strings, not JSON.
 */
object MessageProtocol {

    private const val VERSION = 1

    fun encode(packet: SpeechPacket): String {
        return JSONObject().apply {
            put("version", VERSION)
            put("messageId", packet.packetId)
            put("sourceLanguage", packet.originalLanguageIso)
            put("targetLanguage", packet.targetLanguageIso)
            put("priority", packet.priority.name)
            put("type", if (packet.isEmergency) "EMERGENCY" else "SPEECH")
            put("senderName", packet.senderDeviceName)
            put("senderId", packet.senderDeviceId)
            put("text", packet.originalText)
            // translatedText is NOT sent — receiver translates on their side
        }.toString()
    }

    /** Returns null if the JSON is malformed or version mismatched. */
    fun decode(json: String): SpeechPacket? = try {
        val obj = JSONObject(json)
        val ver = obj.optInt("version", 0)
        if (ver != VERSION) null else {
            val priority = try {
                PriorityLevel.valueOf(obj.optString("priority", "NORMAL"))
            } catch (_: IllegalArgumentException) { PriorityLevel.NORMAL }

            SpeechPacket(
                packetId = obj.optString("messageId", UUID.randomUUID().toString()),
                senderDeviceId = obj.optString("senderId", "unknown"),
                senderDeviceName = obj.optString("senderName", "Peer"),
                originalLanguageIso = obj.optString("sourceLanguage", "en"),
                targetLanguageIso = obj.optString("targetLanguage", "en"),
                originalText = obj.optString("text", ""),
                translatedText = "", // populated by receiver after local translation
                priority = priority,
                isEmergency = obj.optString("type", "SPEECH") == "EMERGENCY"
            )
        }
    } catch (_: Exception) { null }

    /** Test packet — fixed content so both sides can verify real transfer. */
    fun testPacket(senderDeviceId: String, senderDeviceName: String): SpeechPacket =
        SpeechPacket(
            senderDeviceId = senderDeviceId,
            senderDeviceName = senderDeviceName,
            originalLanguageIso = "en",
            targetLanguageIso = "en",
            originalText = "iTantra connection test successful",
            translatedText = "iTantra connection test successful",
            priority = PriorityLevel.NORMAL,
            isEmergency = false
        )
}
