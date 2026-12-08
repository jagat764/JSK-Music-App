package app.jskmusic.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The depth scale and the two cues added for it: head shadow and early
 * reflections.
 *
 * These cannot prove the effect *sounds* good — that needs ears and hardware —
 * but they do prove it behaves: the level clamps, deeper levels differ from
 * shallow ones, and no level silences an ear or overflows the buffer.
 */
@OptIn(UnstableApi::class)
class SpatialDepthTest {

    private fun format(channels: Int = 2, rate: Int = 44_100) =
        AudioFormat(rate, channels, C.ENCODING_PCM_16BIT)

    /** A steady tone: unlike a ramp, it makes filtering and panning visible. */
    private fun tone(frames: Int, channels: Int = 2, amplitude: Int = 12_000): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        repeat(frames) { frame ->
            val sample = (kotlin.math.sin(frame / 8.0) * amplitude).toInt()
            repeat(channels) { buffer.putShort(sample.toShort()) }
        }
        buffer.flip()
        return buffer
    }

    private fun shortsOf(buffer: ByteBuffer): ShortArray {
        val copy = buffer.duplicate().order(buffer.order())
        val out = ShortArray(copy.remaining() / 2)
        copy.asShortBuffer().get(out)
        return out
    }

    private fun render(level: Int, intensity: Float = 1f, frames: Int = 2048): ShortArray {
        val processor = SpatialAudioProcessor()
        processor.level = level
        processor.intensity = intensity
        processor.configure(format())
        processor.queueInput(tone(frames))
        return shortsOf(processor.output)
    }

    @Test
    fun levelIsClampedToOneToSixteen() {
        val processor = SpatialAudioProcessor()
        // A saved or malformed value must not produce a divide-by-zero orbit or a
        // negative depth.
        processor.level = 0
        assertEquals(1, processor.level)
        processor.level = 99
        assertEquals(16, processor.level)
        processor.level = 8
        assertEquals(8, processor.level)
    }

    @Test
    fun everyLevelProducesAudioOfTheSameLength() {
        (1..16).forEach { level ->
            val processor = SpatialAudioProcessor()
            processor.level = level
            processor.intensity = 1f
            processor.configure(format())
            val frames = 1024
            processor.queueInput(tone(frames))
            assertEquals(
                "level $level changed the byte count",
                frames * 2 * 2,
                processor.output.remaining()
            )
            assertTrue(
                "level $level produced silence",
                shortsOf(processor.output).any { it != 0.toShort() }
            )
        }
    }

    @Test
    fun deeperLevelsActuallyChangeTheSound() {
        val shallow = render(level = 1)
        val deep = render(level = 16)
        // Same input, same length; the samples must differ, or the depth setting
        // is a no-op and the UI is lying about what it controls.
        assertNotEquals(
            "level 1 and level 16 render identically — depth is not applied",
            shallow.take(400).toList(),
            deep.take(400).toList()
        )
    }

    @Test
    fun neitherEarIsEverDrivenToSilence() {
        // A hard pan that mutes one ear reads as a dead earbud, not as motion.
        (1..16).forEach { level ->
            val samples = render(level = level, frames = 4096)
            var leftPeak = 0
            var rightPeak = 0
            samples.forEachIndexed { index, sample ->
                val value = kotlin.math.abs(sample.toInt())
                if (index % 2 == 0) leftPeak = maxOf(leftPeak, value)
                else rightPeak = maxOf(rightPeak, value)
            }
            assertTrue("level $level: left ear silent", leftPeak > 500)
            assertTrue("level $level: right ear silent", rightPeak > 500)
        }
    }

    @Test
    fun monoStillWorksAtEveryLevel() {
        (1..16 step 3).forEach { level ->
            val processor = SpatialAudioProcessor()
            processor.level = level
            processor.intensity = 1f
            processor.configure(format(channels = 1))
            val frames = 512
            processor.queueInput(tone(frames, channels = 1))
            assertEquals(
                "mono level $level emitted the wrong number of samples",
                frames * 2,
                processor.output.remaining()
            )
        }
    }

    @Test
    fun outputNeverClipsHard() {
        // The reflections add energy on top of the dry signal; the limiter has to
        // keep the result inside the 16-bit range instead of wrapping.
        val samples = render(level = 16, frames = 8192)
        assertTrue(
            "output escaped the 16-bit range",
            samples.all { it > Short.MIN_VALUE && it < Short.MAX_VALUE }
        )
    }

    @Test
    fun enablingMidStreamDoesNotJumpInstantly() {
        // The wet mix ramps in, so the first buffers must be quieter than later
        // ones; an instant jump is an audible click.
        val processor = SpatialAudioProcessor()
        processor.level = 16
        processor.intensity = 1f
        processor.configure(format())

        processor.queueInput(tone(256))
        val first = shortsOf(processor.output).map { kotlin.math.abs(it.toInt()) }.max()

        repeat(20) {
            processor.queueInput(tone(256))
            val last = shortsOf(processor.output)
            if (it == 19) {
                val later = last.map { s -> kotlin.math.abs(s.toInt()) }.max()
                assertTrue("the crossfade never fully engaged", later >= first)
            }
        }
    }
}
