package com.kspro.connect

import java.util.UUID

/**
 * Clean-room implementation of the observed Appscomm-style KS Pro GATT framing.
 * Only the non-destructive battery query is issued automatically.
 */
object KsProProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("00006006-0000-1000-8000-00805f9b34fb")
    val OTA_SERVICE_UUID: UUID = UUID.fromString("00001530-0000-1000-8000-00805f9b34fb")
    fun characteristic(shortId: Int): UUID =
        UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(shortId))

    val COMMAND = characteristic(0x8001)
    val RESPONSE = characteristic(0x8002)
    val PHONE_REPLY = characteristic(0x8003)
    val WATCH_PUSH = characteristic(0x8004)
    val OTA_CONTROL = characteristic(0x1531)
    val OTA_DATA = characteristic(0x1532)

    fun frame(command: Int, action: Int, payload: ByteArray): ByteArray {
        require(payload.isNotEmpty()) { "Appscomm request payload cannot be empty" }
        require(payload.size <= 0xFFFF)
        val out = ByteArray(6 + payload.size)
        out[0] = 0x6F
        out[1] = command.toByte()
        out[2] = action.toByte()
        out[3] = (payload.size and 0xFF).toByte()
        out[4] = ((payload.size shr 8) and 0xFF).toByte()
        payload.copyInto(out, 5)
        out[out.lastIndex] = 0x8F.toByte()
        return out
    }

    fun hex(bytes: ByteArray): String =
        bytes.joinToString("-") { "%02X".format(it.toInt() and 0xFF) }
}
