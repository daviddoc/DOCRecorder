package com.example.audio

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Streams 16-bit signed PCM frames into a standard RIFF/WAVE container and patches exact
 * RIFF & data chunk byte lengths on finalize().
 */
class WavFileWriter(
    val file: File,
    private val sampleRateHz: Int,
    private val channels: Int,
    private val bitsPerSample: Int = 16
) {
    private val output = BufferedOutputStream(FileOutputStream(file), 32 * 1024)
    private var totalPcmBytes: Long = 0L
    private var closed = false

    init {
        file.parentFile?.mkdirs()
        // Reserve 44-byte canonical WAV header
        output.write(ByteArray(44))
    }

    fun writePcm16(samples: ShortArray, count: Int) {
        if (closed || count <= 0) return
        val bytes = ByteArray(count * 2)
        var j = 0
        for (i in 0 until count) {
            val s = samples[i].toInt()
            bytes[j++] = (s and 0xFF).toByte()
            bytes[j++] = ((s shr 8) and 0xFF).toByte()
        }
        output.write(bytes)
        totalPcmBytes += bytes.size.toLong()
    }

    fun writeRawPcmBytes(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        if (closed || length <= 0) return
        output.write(bytes, offset, length)
        totalPcmBytes += length.toLong()
    }

    fun finalizeFile(): Long {
        if (closed) return file.length()
        closed = true
        output.flush()
        output.close()

        val byteRate = sampleRateHz * channels * (bitsPerSample / 8)
        val blockAlign = (channels * (bitsPerSample / 8)).toShort()
        val dataSize = totalPcmBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val riffSize = (36 + dataSize)

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(riffSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM fmt chunk size
            putShort(1) // PCM format tag
            putShort(channels.toShort())
            putInt(sampleRateHz)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }
        return file.length()
    }
}
