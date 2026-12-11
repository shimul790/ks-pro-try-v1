package com.kspro.connect

/** Packet builders and passive state decoder for the Huawo OTA sequence. */
object KsProOtaProtocol {
    const val PIECE_SIZE = 2048
    const val PACKETS_PER_BURST = 20
    const val IMAGE_TYPE_PICTURE = 4
    enum class AckState { SEND_SETTINGS, SEND_DATA, CHECK_CRC, NEXT_PIECE, ITEM_DONE, TRANSFER_DONE, UNKNOWN }

    fun enterOta(address: ByteArray): ByteArray {
        require(address.size == 4)
        return byteArrayOf(0x6F, 0x0E, 0x71, 0x05, 0x00, 0x00) + address + byteArrayOf(0x8F.toByte())
    }
    fun uploadCommand(totalLength: Long): ByteArray {
        require(totalLength in 0..0xFFFF_FFFFL)
        return byteArrayOf(0x01) + le32(totalLength)
    }
    fun settingsPacket(type: Int, packageBytes: ByteArray): ByteArray {
        require(packageBytes.size >= 5)
        val payload = packageBytes.copyOfRange(4, packageBytes.size)
        val crc = WatchFaceImageEncoder.crc16(payload)
        val crc4 = byteArrayOf((crc and 0xFF).toByte(), (crc ushr 8).toByte(), 0, 0)
        return byteArrayOf(0x02, type.toByte()) + packageBytes.copyOfRange(0, 4) +
            le32(payload.size.toLong()) + crc4 + byteArrayOf(0x14)
    }
    fun crcCheckCommand() = byteArrayOf(0x04)
    fun endCommand() = byteArrayOf(0x05)
    fun dataPayload(packageBytes: ByteArray): ByteArray {
        require(packageBytes.size >= 4)
        return packageBytes.copyOfRange(4, packageBytes.size)
    }
    fun chunks(packageBytes: ByteArray): List<ByteArray> =
        dataPayload(packageBytes).asList().chunked(PIECE_SIZE).map { it.toByteArray() }
    fun fragmentCount(pieceLength: Int, mtu: Int): Int {
        require(pieceLength >= 0 && mtu > 3)
        val payloadPerPacket = mtu - 3
        return if (pieceLength == 0) 0 else (pieceLength + payloadPerPacket - 1) / payloadPerPacket
    }

    /** BLE ATT payload fragmentation for one 2048-byte OTA piece. */
    fun fragmentPiece(piece: ByteArray, mtu: Int): List<ByteArray> {
        require(mtu > 3)
        val payloadPerPacket = mtu - 3
        return piece.asList().chunked(payloadPerPacket).map { it.toByteArray() }
    }

    /** Official handler queues at most 20 BLE packets per burst, then advances sequentially. */
    fun packetBursts(fragments: List<ByteArray>): List<List<ByteArray>> =
        fragments.chunked(PACKETS_PER_BURST)
    fun decodeAck(bytes: ByteArray): AckState {
        if (bytes.isEmpty()) return AckState.UNKNOWN
        return when (bytes[0].toInt() and 0xFF) {
            1 -> AckState.SEND_SETTINGS
            2 -> AckState.SEND_DATA
            3 -> when (bytes.getOrNull(2)?.toInt()?.and(0xFF)) {
                4 -> AckState.CHECK_CRC
                2 -> AckState.NEXT_PIECE
                else -> AckState.UNKNOWN
            }
            4 -> AckState.ITEM_DONE
            5 -> AckState.TRANSFER_DONE
            else -> AckState.UNKNOWN
        }
    }
    private fun le32(value: Long) = byteArrayOf(
        value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte()
    )
}
