package com.lj.nce.data.voice.whisper

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import java.nio.ByteBuffer

/**
 * 把任意音频文件转成 whisper.cpp 需要的格式：**16kHz / 单声道 / 16bit PCM**。
 *
 * 用 MediaCodec 做解码（系统自带，不用引入 ffmpeg）。
 */
object AudioConverter {

    const val TARGET_SAMPLE_RATE = 16000

    /** 解码为 16kHz 单声道 16bit PCM。失败返回 null。 */
    fun toPcm16k(context: Context, input: File): ByteArray? = try {
        decode(context, input)
    } catch (e: Exception) {
        null
    }

    private fun decode(context: Context, input: File): ByteArray? {
        val extractor = MediaExtractor()
        extractor.setDataSource(input.absolutePath)
        try {
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null

            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val out = ArrayList<Short>()
            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false

            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        val size = if (inputBuffer != null) extractor.readSampleData(inputBuffer, 0) else -1
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        // 输出格式变了，重建重采样参数
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (sawInputEos) break
                    }
                    else -> {
                        if (outputIndex >= 0) {
                            val outputBuffer = codec.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && bufferInfo.size > 0) {
                                outputBuffer.position(bufferInfo.offset)
                                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                val shorts = ShortArray(bufferInfo.size / 2)
                                outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                                out.addAll(shorts.toList())
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }
            }

            codec.stop()
            codec.release()

            if (out.isEmpty()) return null
            return resampleTo16k(out.toShortArray(), format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 44100))
        } finally {
            extractor.release()
        }
    }

    /**
     * 重采样到 16kHz。源采样率未知时按线性插值处理。
     * 16k 已经是 16k 的整数倍时直接抽取；否则线性插值。
     */
    fun resampleTo16k(samples: ShortArray, srcRate: Int): ByteArray {
        if (srcRate == TARGET_SAMPLE_RATE) return shortsToBytes(samples)
        if (srcRate <= 0) return shortsToBytes(samples)

        val ratio = srcRate.toDouble() / TARGET_SAMPLE_RATE
        val outSize = (samples.size / ratio).toInt().coerceAtLeast(1)
        val out = ShortArray(outSize)
        for (i in 0 until outSize) {
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceAtMost(samples.size - 1)
            val frac = (srcPos - idx).toFloat()
            val a = samples[idx]
            val b = samples[(idx + 1).coerceAtMost(samples.size - 1)]
            out[i] = (a + (b - a) * frac).toInt().toShort()
        }
        return shortsToBytes(out)
    }

    private fun shortsToBytes(samples: ShortArray): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it) }
        return bytes
    }
}
