package com.kspro.connect

import java.util.UUID

/** KS Pro / Huawo framing decoded from the supplied official-app reverse-engineering report. */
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
        require(payload.isNotEmpty())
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

    /** Verified GetOtaAddress request: 6F 1E 70 05 00 01 + watchfaceId(LE32) + 8F. */
    fun getOtaAddressRequest(watchfaceId: Long): ByteArray {
        require(watchfaceId in 0..0xFFFF_FFFFL)
        return byteArrayOf(
            0x6F, 0x1E, 0x70, 0x05, 0x00, 0x01,
            watchfaceId.toByte(),
            (watchfaceId ushr 8).toByte(),
            (watchfaceId ushr 16).toByte(),
            (watchfaceId ushr 24).toByte(),
            0x8F.toByte()
        )
    }

    data class OtaAddressResponse(val statusByte: Int, val address: ByteArray?, val raw: ByteArray)

    /** Response body is status byte followed by 4-byte OTA address; FF FF FF FF means no address. */
    fun parseOtaAddressResponse(frame: ByteArray): OtaAddressResponse? {
        if (frame.size < 6 || (frame[0].toInt() and 0xFF) != 0x6F ||
            (frame[1].toInt() and 0xFF) != 0x1E ||
            (frame.last().toInt() and 0xFF) != 0x8F) return null
        val payloadLength = (frame[3].toInt() and 0xFF) or ((frame[4].toInt() and 0xFF) shl 8)
        if (frame.size != payloadLength + 6 || payloadLength < 5) return null
        val business = frame.copyOfRange(5, frame.lastIndex)
        val address = business.copyOfRange(1, business.size)
        val absent = address.size < 4 || address.take(4).all { (it.toInt() and 0xFF) == 0xFF }
        return OtaAddressResponse(business[0].toInt() and 0xFF, if (absent) null else address, frame.copyOf())
    }

    /** Buffers BLE notification fragments and extracts complete 6F...8F frames. */
    class FrameAccumulator {
        private val pending = ArrayList<Byte>()
        fun append(fragment: ByteArray): List<ByteArray> {
            fragment.forEach { pending.add(it) }
            val frames = mutableListOf<ByteArray>()
            while (true) {
                val start = pending.indexOfFirst { (it.toInt() and 0xFF) == 0x6F }
                if (start < 0) { pending.clear(); break }
                if (start > 0) repeat(start) { pending.removeAt(0) }
                if (pending.size < 5) break
                val length = (pending[3].toInt() and 0xFF) or ((pending[4].toInt() and 0xFF) shl 8)
                val total = length + 6
                if (total !in 6..65541) { pending.removeAt(0); continue }
                if (pending.size < total) break
                val candidate = ByteArray(total) { pending[it] }
                if ((candidate.last().toInt() and 0xFF) == 0x8F) {
                    frames.add(candidate)
                    repeat(total) { pending.removeAt(0) }
                } else {
                    pending.removeAt(0)
                }
            }
            return frames
        }
        fun clear() = pending.clear()
    }

    fun hex(bytes: ByteArray): String =
        bytes.joinToString("-") { "%02X".format(it.toInt() and 0xFF) }
}
