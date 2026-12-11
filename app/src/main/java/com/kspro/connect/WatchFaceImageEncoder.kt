package com.kspro.connect

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect

/**
 * Clean-room image preparation for the Appscomm custom-photo watch-face probe.
 * Payload: 240x240 BGR565 LE image followed by a 180x180 BGR565 LE thumbnail.
 */
object WatchFaceImageEncoder {
    fun makePixelPayload(source: Bitmap): ByteArray {
        val big = centerCropScale(source, 240)
        val small = Bitmap.createScaledBitmap(big, 180, 180, true)
        val out = ByteArray((240 * 240 + 180 * 180) * 2)
        var offset = writeBgr565(big, out, 0)
        offset = writeBgr565(small, out, offset)
        big.recycle()
        small.recycle()
        return out
    }

    private fun centerCropScale(source: Bitmap, size: Int): Bitmap {
        val side = minOf(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        val cropped = Bitmap.createBitmap(source, left, top, side, side)
        val scaled = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(scaled).drawBitmap(cropped, null, Rect(0, 0, size, size), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        cropped.recycle()
        return scaled
    }

    private fun writeBgr565(bitmap: Bitmap, out: ByteArray, start: Int): Int {
        var offset = start
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (pixel in pixels) {
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            val value = ((blue shr 3) shl 11) or ((green shr 2) shl 5) or (red shr 3)
            out[offset++] = (value and 0xFF).toByte()
            out[offset++] = ((value ushr 8) and 0xFF).toByte()
        }
        return offset
    }

    /** CRC-16/CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflection, xorout 0. */
    fun crc16(bytes: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in bytes) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF
                else (crc shl 1) and 0xFFFF
            }
        }
        return crc
    }
}
