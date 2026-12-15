package com.aistudiomobile.app

import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

internal object DataUrlDecoder {

    fun copyPayload(url: String, start: Int, isBase64: Boolean, output: OutputStream) {
        val payload = PercentDecodedInputStream(url, start)
        val input = if (isBase64) Base64.getMimeDecoder().wrap(payload) else payload
        input.use { it.copyTo(output) }
    }

    private class PercentDecodedInputStream(
        private val value: String,
        private var position: Int
    ) : InputStream() {
        private val pendingBytes = ByteArray(4)
        private var pendingPosition = 0
        private var pendingSize = 0

        override fun read(): Int {
            if (pendingPosition < pendingSize) {
                return pendingBytes[pendingPosition++].toInt() and 0xff
            }
            if (position >= value.length) return -1

            if (value[position] == '%') {
                if (position + 2 >= value.length) {
                    throw IllegalArgumentException("Incomplete percent escape in data URL")
                }
                val high = value[position + 1].digitToIntOrNull(16)
                val low = value[position + 2].digitToIntOrNull(16)
                if (high == null || low == null) {
                    throw IllegalArgumentException("Invalid percent escape in data URL")
                }
                position += 3
                return (high shl 4) or low
            }

            var codePoint = value.codePointAt(position)
            position += Character.charCount(codePoint)
            if (codePoint in 0xD800..0xDFFF) codePoint = 0xFFFD
            return when {
                codePoint <= 0x7F -> codePoint
                codePoint <= 0x7FF -> {
                    pendingBytes[0] = (0xC0 or (codePoint shr 6)).toByte()
                    pendingBytes[1] = (0x80 or (codePoint and 0x3F)).toByte()
                    pendingPosition = 1
                    pendingSize = 2
                    pendingBytes[0].toInt() and 0xff
                }
                codePoint <= 0xFFFF -> {
                    pendingBytes[0] = (0xE0 or (codePoint shr 12)).toByte()
                    pendingBytes[1] = (0x80 or ((codePoint shr 6) and 0x3F)).toByte()
                    pendingBytes[2] = (0x80 or (codePoint and 0x3F)).toByte()
                    pendingPosition = 1
                    pendingSize = 3
                    pendingBytes[0].toInt() and 0xff
                }
                else -> {
                    pendingBytes[0] = (0xF0 or (codePoint shr 18)).toByte()
                    pendingBytes[1] = (0x80 or ((codePoint shr 12) and 0x3F)).toByte()
                    pendingBytes[2] = (0x80 or ((codePoint shr 6) and 0x3F)).toByte()
                    pendingBytes[3] = (0x80 or (codePoint and 0x3F)).toByte()
                    pendingPosition = 1
                    pendingSize = 4
                    pendingBytes[0].toInt() and 0xff
                }
            }
        }
    }
}
