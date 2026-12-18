package com.morningbrief.core.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeBoostAudioProcessorTest {
    private val pcm16Format = AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT)
    private val floatFormat = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)

    @Test
    fun unityGain_passesPcm16ThroughUnchanged() {
        val processor = VolumeBoostAudioProcessor()
        val output = processPcm16(
            processor,
            shortArrayOf(1000, -1000, 32767, -32768, 0),
            gain = 1f,
        )

        assertEquals(listOf<Short>(1000, -1000, 32767, -32768, 0), output.toList())
    }

    @Test
    fun boostGain_amplifiesPcm16By25PercentAndClampsClipping() {
        val processor = VolumeBoostAudioProcessor()
        val output = processPcm16(
            processor,
            shortArrayOf(800, -800, 1600, -1600, 32767, -32768),
            gain = VolumeBoostAudioProcessor.BOOST_GAIN,
        )

        assertEquals(listOf<Short>(1000, -1000, 2000, -2000, 32767, -32768), output.toList())
    }

    @Test
    fun boostGain_increasesRmsBy25Percent() {
        val input = shortArrayOf(400, -400, 800, -800, 1200, -1200)
        val processor = VolumeBoostAudioProcessor()
        val output = processPcm16(processor, input, gain = VolumeBoostAudioProcessor.BOOST_GAIN)

        val ratio = rms(output) / rms(input)
        assertEquals(1.25, ratio, 0.001)
    }

    @Test
    fun gainChange_appliesToSubsequentBuffersWithoutReconfiguring() {
        val processor = VolumeBoostAudioProcessor()
        processor.configure(pcm16Format)
        processor.flush()

        processor.updateGain(1f)
        processor.queueInput(pcm16Buffer(1000))
        val first = readShorts(processor.output)

        processor.updateGain(VolumeBoostAudioProcessor.BOOST_GAIN)
        processor.queueInput(pcm16Buffer(1000))
        val second = readShorts(processor.output)

        assertEquals(listOf<Short>(1000), first.toList())
        assertEquals(listOf<Short>(1250), second.toList())
    }

    @Test
    fun boostGain_appliesToFloatPcmWithClamping() {
        val processor = VolumeBoostAudioProcessor()
        val input = floatBuffer(0.2f, -0.4f, 0.9f, -0.9f)
        assertEquals(floatFormat, processor.configure(floatFormat))
        processor.flush()
        processor.updateGain(VolumeBoostAudioProcessor.BOOST_GAIN)

        processor.queueInput(input)
        val output = processor.output
        val actual = FloatArray(output.remaining() / 4) { output.float }

        assertEquals(0.25f, actual[0], 0.0001f)
        assertEquals(-0.5f, actual[1], 0.0001f)
        assertEquals(1f, actual[2], 0.0001f)
        assertEquals(-1f, actual[3], 0.0001f)
    }

    @Test
    fun unsupportedEncoding_deactivatesProcessor() {
        val processor = VolumeBoostAudioProcessor()
        val format = AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_8BIT)

        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(format))
        assertFalse(processor.isActive())
    }

    @Test
    fun supportedEncoding_activatesProcessorAndKeepsFormat() {
        val processor = VolumeBoostAudioProcessor()

        assertEquals(pcm16Format, processor.configure(pcm16Format))
        assertTrue(processor.isActive())
    }

    @Test
    fun gainIsSanitizedToSupportedRange() {
        assertEquals(1f, VolumeBoostAudioProcessor(Float.NaN).currentGain(), 0f)

        val processor = VolumeBoostAudioProcessor()
        processor.updateGain(0.5f)
        assertEquals(1f, processor.currentGain(), 0f)
        processor.updateGain(5f)
        assertEquals(2f, processor.currentGain(), 0f)
    }

    private fun processPcm16(
        processor: VolumeBoostAudioProcessor,
        samples: ShortArray,
        gain: Float,
    ): ShortArray {
        assertEquals(pcm16Format, processor.configure(pcm16Format))
        processor.flush()
        processor.updateGain(gain)
        processor.queueInput(pcm16Buffer(*samples))
        return readShorts(processor.output)
    }

    private fun pcm16Buffer(vararg samples: Short): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach(buffer::putShort)
        buffer.flip()
        return buffer
    }

    private fun floatBuffer(vararg samples: Float): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder())
        samples.forEach(buffer::putFloat)
        buffer.flip()
        return buffer
    }

    private fun readShorts(buffer: ByteBuffer): ShortArray {
        val copy = buffer.order(ByteOrder.nativeOrder())
        return ShortArray(copy.remaining() / 2) { copy.short }
    }

    private val VolumeBoostAudioProcessor.output: ByteBuffer
        get() = getOutput().order(ByteOrder.nativeOrder())

    private fun rms(samples: ShortArray): Double {
        val meanSquare = samples.sumOf { it.toDouble() * it.toDouble() } / samples.size
        return sqrt(meanSquare)
    }
}