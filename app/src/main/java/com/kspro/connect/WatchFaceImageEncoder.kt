package com.kspro.connect

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

/**
 * UFACE image encoder based on the supplied Huawo SDK analysis.
 * The 8x8 dithering matrix was not recoverable from the supplied Smali report;
 * this implementation therefore uses deterministic, non-dithered RGB565.
 */
object WatchFaceImageEncoder {
    const val WIDTH = 410
    const val HEIGHT = 502
    const val DITHER_MATRIX_VERIFIED = false

    data class EncodedImages(
        val imagePayload: ByteArray,
        val mainRgb565: ByteArray,
        val thumbnailRgb565: ByteArray,
        val mainCrc16: Int
    )

    fun buildImagePayload(source: Bitmap, watchfaceId: Int): EncodedImages {
        require(watchfaceId in 0..255)
        val scaled = centerCropScale(source, WIDTH, HEIGHT)
        val thumbnail = centerCropScale(source, WIDTH, HEIGHT)
        try {
            val main = encodeRgb565BigEndian(scaled)
            val thumb = encodeRgb565BigEndian(thumbnail)
            val mainHeader = dimensionHeader(WIDTH, HEIGHT)
            val thumbHeader = dimensionHeader(WIDTH, HEIGHT)
            val crc = crc16(main)
            val out = ByteArray(mainHeader.size + main.size + thumbHeader.size + thumb.size + 8)
            var p = 0
            mainHeader.copyInto(out, p); p += mainHeader.size
            main.copyInto(out, p); p += main.size
            thumbHeader.copyInto(out, p); p += thumbHeader.size
            thumb.copyInto(out, p); p += thumb.size
            out[p++] = (crc and 0xFF).toByte()
            out[p++] = ((crc ushr 8) and 0xFF).toByte()
            out[p++] = watchfaceId.toByte()
            byteArrayOf(0x55, 0x46, 0x41, 0x43, 0x45).copyInto(out, p)
            return EncodedImages(out, main, thumb, crc)
        } finally {
            scaled.recycle()
            thumbnail.recycle()
        }
    }

    /** Full UFACE package = 4-byte OTA address + image payload. */
    fun buildPackage(source: Bitmap, address: ByteArray, watchfaceId: Int): EncodedImages {
        require(address.size == 4) { "OTA address must be exactly 4 bytes" }
        val encoded = buildImagePayload(source, watchfaceId)
        val full = address + encoded.imagePayload
        return encoded.copy(imagePayload = full)
    }

    fun dimensionHeader(width: Int, height: Int): ByteArray {
        require(width in 1..1023 && height in 1..1023)
        val value = (((width.toLong() shl 10) or (height.toLong() shl 21)) + 4L) and 0xFFFF_FFFFL
        return byteArrayOf(
            value.toByte(),
            (value ushr 8).toByte(),
            (value ushr 16).toByte(),
            (value ushr 24).toByte()
        )
    }

    private fun centerCropScale(source: Bitmap, width: Int, height: Int): Bitmap {
        val targetRatio = width.toFloat() / height.toFloat()
        val sourceRatio = source.width.toFloat() / source.height.toFloat()
        val cropWidth: Int
        val cropHeight: Int
        if (sourceRatio > targetRatio) {
            cropHeight = source.height
            cropWidth = (source.height * targetRatio).toInt().coerceAtLeast(1)
        } else {
            cropWidth = source.width
            cropHeight = (source.width / targetRatio).toInt().coerceAtLeast(1)
        }
        val left = (source.width - cropWidth) / 2
        val top = (source.height - cropHeight) / 2
        val cropped = Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(cropped, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (cropped !== source) cropped.recycle()
        return result
    }

    /** RGB565 (R5 G6 B5), row-major, most-significant byte first. */
    fun encodeRgb565BigEndian(bitmap: Bitmap): ByteArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val out = ByteArray(pixels.size * 2)
        var offset = 0
        for (pixel in pixels) {
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            val value = ((r ushr 3) shl 11) or ((g ushr 2) shl 5) or (b ushr 3)
            out[offset++] = ((value ushr 8) and 0xFF).toByte()
            out[offset++] = (value and 0xFF).toByte()
        }
        return out
    }

    /** Exact byte-wise CRC routine transcribed from the supplied BytesUtils.crc16 analysis. */
    fun crc16(bytes: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in bytes) {
            crc = ((crc ushr 8) or (crc shl 8)) and 0xFFFF
            crc = crc xor (byte.toInt() and 0xFF)
            crc = crc xor ((crc and 0x00FF) ushr 4)
            crc = crc xor ((crc shl 12) and 0xFFFF)
            crc = crc xor (((crc and 0x00FF) shl 5) and 0xFFFF)
            crc = crc and 0xFFFF
        }
        return crc
    }
}
