package com.morningbrief.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * T06377 音量增强：Media3 的 Player.volume 只接受 0..1，>1 会被 AudioTrack 限制，无法产生实际增益。
 * 在解码后的 PCM 管线中按线性增益放大采样（1.0 = 原声，1.25 = +25% 幅度），并做防削波钳位。
 */
@OptIn(UnstableApi::class)
class VolumeBoostAudioProcessor(initialGain: Float = 1f) : BaseAudioProcessor() {

    @Volatile
    private var targetGain: Float = sanitizeGain(initialGain)

    fun updateGain(gain: Float) {
        targetGain = sanitizeGain(gain)
    }

    internal fun currentGain(): Float = targetGain

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val gain = targetGain
        val output = replaceOutputBuffer(inputBuffer.remaining())
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> amplifyPcm16(inputBuffer, output, gain)
            C.ENCODING_PCM_FLOAT -> amplifyFloat(inputBuffer, output, gain)
            else -> output.put(inputBuffer)
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    private fun amplifyPcm16(inputBuffer: ByteBuffer, output: ByteBuffer, gain: Float) {
        val src = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val dst = output.order(ByteOrder.nativeOrder())
        val completeBytes = src.remaining() - (src.remaining() % PCM16_BYTES)
        val completeEnd = src.position() + completeBytes
        if (gain == 1f) {
            val exact = src.slice()
            exact.limit(completeBytes)
            dst.put(exact)
            src.position(completeEnd)
        } else {
            while (src.position() < completeEnd) {
                val scaled = (src.short.toInt() * gain)
                    .roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                dst.putShort(scaled.toShort())
            }
        }
        while (src.hasRemaining()) {
            dst.put(src.get())
        }
    }

    private fun amplifyFloat(inputBuffer: ByteBuffer, output: ByteBuffer, gain: Float) {
        val src = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val dst = output.order(ByteOrder.nativeOrder())
        val completeBytes = src.remaining() - (src.remaining() % FLOAT_BYTES)
        val completeEnd = src.position() + completeBytes
        while (src.position() < completeEnd) {
            val scaled = (src.float * gain).coerceIn(-1f, 1f)
            dst.putFloat(scaled)
        }
        while (src.hasRemaining()) {
            dst.put(src.get())
        }
    }

    companion object {
        const val BOOST_GAIN = 1.25f
        private const val MIN_GAIN = 1f
        private const val MAX_GAIN = 2f
        private const val PCM16_BYTES = 2
        private const val FLOAT_BYTES = 4

        private fun sanitizeGain(value: Float): Float {
            if (!value.isFinite()) return MIN_GAIN
            return value.coerceIn(MIN_GAIN, MAX_GAIN)
        }
    }
}