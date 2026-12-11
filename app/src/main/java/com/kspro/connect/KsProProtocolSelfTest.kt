package com.kspro.connect

/** Small deterministic checks included in every shareable diagnostic report. */
object KsProProtocolSelfTest {
    fun run(): List<String> {
        val results = mutableListOf<String>()
        fun test(name: String, block: () -> Boolean) {
            val ok = runCatching(block).getOrDefault(false)
            results.add((if (ok) "PASS" else "FAIL") + " · " + name)
        }
        test("GetOtaAddress request vector") {
            KsProProtocol.hex(KsProProtocol.getOtaAddressRequest(0x12345678L)) ==
                "6F-1E-70-05-00-01-78-56-34-12-8F"
        }
        test("410x502 UFACE dimension header") {
            KsProProtocol.hex(WatchFaceImageEncoder.dimensionHeader(410, 502)) == "04-68-C6-3E"
        }
        test("368x448 SDK dimension vector") {
            KsProProtocol.hex(WatchFaceImageEncoder.dimensionHeader(368, 448)) == "04-C0-05-38"
        }
        test("360x360 SDK dimension vector") {
            KsProProtocol.hex(WatchFaceImageEncoder.dimensionHeader(360, 360)) == "04-A0-05-2D"
        }
        test("GetOtaAddress response parser and fragment join") {
            val response = byteArrayOf(0x6F, 0x1E, 0x80.toByte(), 0x05, 0x00, 0x01, 0x11, 0x22, 0x33, 0x44, 0x8F.toByte())
            val accumulator = KsProProtocol.FrameAccumulator()
            val first = accumulator.append(response.copyOfRange(0, 4))
            val second = accumulator.append(response.copyOfRange(4, response.size))
            first.isEmpty() && second.size == 1 &&
                KsProProtocol.parseOtaAddressResponse(second[0])?.address?.contentEquals(byteArrayOf(0x11, 0x22, 0x33, 0x44)) == true
        }
        test("OTA 2048-byte segmentation") {
            val synthetic = ByteArray(4 + 2049)
            val chunks = KsProOtaProtocol.chunks(synthetic)
            chunks.size == 2 && chunks[0].size == 2048 && chunks[1].size == 1
        }
        test("OTA enter command layout") {
            KsProProxiedHex(KsProOtaProtocol.enterOta(byteArrayOf(1, 2, 3, 4))) ==
                "6F-0E-71-05-00-00-01-02-03-04-8F"
        }
        return results
    }

    private fun KsProProxiedHex(bytes: ByteArray) = KsProProtocol.hex(bytes)
}
