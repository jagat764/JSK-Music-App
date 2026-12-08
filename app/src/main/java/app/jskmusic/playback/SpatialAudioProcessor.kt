package app.jskmusic.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Real 8D audio, applied to the decoded PCM stream.
 *
 * 8D is a psychoacoustic trick, not a file format: the stereo image is rotated
 * around the listener's head so a sound appears to travel from ear to ear. That
 * needs per-sample work, which is why this is an [AudioProcessor] sitting inside
 * ExoPlayer's audio pipeline rather than a slider on the phone's system equalizer.
 *
 * Two things make it sound like 8D rather than plain panning:
 *
 *  1. **Haas delay** — the trailing ear gets the signal a few milliseconds late.
 *     Human hearing localises on this delay far more strongly than on level.
 *  2. **Interaural level difference** — the leading ear is also made louder, and
 *     the effect is crossfaded in and out so switching it never clicks.
 *
 * Two more pieces make it sound like a *room* rather than a pan knob, and both
 * are what separates a convincing 8D effect from a cheap autopan:
 *
 *  3. **Head shadow** — the ear facing away from the sound is low-passed, because
 *     a head blocks high frequencies. Level and delay alone leave the treble
 *     untouched, which is why naive 8D sounds like a stereo widener.
 *  4. **Early reflections** — a handful of short, decorrelated taps (4–12 ms)
 *     suggests walls nearby. They are fed from a mono sum so the field stays
 *     coherent, and they diffuse the image instead of smearing it.
 *
 * A slow LFO sweeps the pan angle back and forth over several seconds.
 *
 * When disabled, [isActive] is false and the pipeline skips this processor
 * entirely, so there is no CPU cost and no change in audio at all.
 */
@UnstableApi
class SpatialAudioProcessor : BaseAudioProcessor() {

    /** 0f = off (bypassed), 1f = full effect. */
    @Volatile
    var intensity: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            active = field > 0.01f
        }

    /**
     * Whether the effect actually runs. Deliberately conservative: if the app
     * crashes inside the audio thread it is restarted with 8D forced off, so a
     * bad build can never leave someone with a permanently silent player.
     */
    @Volatile
    private var active: Boolean = false

    @Volatile
    var forcedOff: Boolean = false
        private set

    /** One full orbit around the head, in seconds. 12 s is calm, not seasick. */
    @Volatile
    var orbitSeconds: Float = 12f

    /**
     * Effect depth, 1–16.
     *
     * A single "intensity" slider forced people to choose between *barely there*
     * and *unusable*; a 1–16 scale is the same range with a usable middle. 8 is
     * the sweet spot the name implies.
     */
    @Volatile
    var level: Int = 8
        set(value) {
            field = value.coerceIn(1, 16)
        }

    private var sampleRate = 44_100
    private var channelCount = 2
    private var bytesPerSample = 2

    /** Ring buffers holding the delayed signal for the trailing ear. */
    private var delayBufferL = FloatArray(0)
    private var delayBufferR = FloatArray(0)
    private var writeIndex = 0

    /** Current per-channel gains, smoothed per sample so movement is seamless. */
    private var gainL = 1f
    private var gainR = 1f
    private var targetGainL = 1f
    private var targetGainR = 1f

    /** LFO position in radians. */
    private var lfoPhase = 0.0

    /** Crossfade so toggling 8D does not pop. */
    private var wet = 0f

    /**
     * One-pole low-pass state for the head-shadowed ear. A real head attenuates
     * roughly 1–2 dB/octave above ~1 kHz; this approximates that with a single
     * pole whose cutoff follows the orbit.
     */
    private var shadowL = 0f
    private var shadowR = 0f

    /**
     * Early-reflection ring buffers. Four taps at different lengths, fed from the
     * mono sum, give a diffuse "walls around you" impression. Sizes are in
     * samples and are re-derived per sample rate in onConfigure.
     */
    private var reflection = FloatArray(0)
    private var reflectionIndex = 0
    private var tapA = 0
    private var tapB = 0
    private var tapC = 0
    private var tapD = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        // Critical: if the effect is off we must report "no opinion" or ExoPlayer
        // drops the stream. It is never loaded when inactive anyway (the sink
        // skips inactive processors), so no audio is lost.
        if (!active) return AudioFormat.NOT_SET
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            // Anything other than 16-bit PCM (float output on some devices) would
            // need a second code path; bypass instead of producing noise.
            return AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        bytesPerSample = 2
        // ~45 ms of delay headroom; the effect only uses a few.
        val delaySamples = (sampleRate * 0.045f).toInt().coerceAtLeast(64)
        delayBufferL = FloatArray(delaySamples)
        delayBufferR = FloatArray(delaySamples)

        // Early reflections: taps between ~4 ms and ~13 ms. The buffer is a
        // little longer than the last tap so reads never wrap onto live samples.
        tapA = (sampleRate * 0.0043f).toInt().coerceAtLeast(8)
        tapB = (sampleRate * 0.0067f).toInt().coerceAtLeast(8)
        tapC = (sampleRate * 0.0091f).toInt().coerceAtLeast(8)
        tapD = (sampleRate * 0.0129f).toInt().coerceAtLeast(8)
        reflection = FloatArray(tapD + 1)
        reflectionIndex = 0

        writeIndex = 0
        lfoPhase = 0.0
        wet = 0f
        gainL = 1f
        gainR = 1f
        shadowL = 0f
        shadowR = 0f
        return inputAudioFormat
    }

    override fun onFlush() {
        delayBufferL.fill(0f)
        delayBufferR.fill(0f)
        reflection.fill(0f)
        writeIndex = 0
        reflectionIndex = 0
        shadowL = 0f
        shadowR = 0f
    }

    override fun onReset() {
        delayBufferL = FloatArray(0)
        delayBufferR = FloatArray(0)
        reflection = FloatArray(0)
        writeIndex = 0
        reflectionIndex = 0
        wet = 0f
        shadowL = 0f
        shadowR = 0f
    }

    override fun isActive(): Boolean = active && !forcedOff

    /** Called when playback has failed suspiciously often; disables the effect. */
    fun emergencyDisable() {
        forcedOff = true
        active = false
        intensity = 0f   // also flips `active` off through the setter
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) {
            // Must still hand a buffer back, or the sink stalls forever.
            replaceOutputBuffer(0).flip()
            return
        }

        // ---- Bypass path -------------------------------------------------------
        // When 8D is off (or the stream is a format we cannot process) the input
        // is copied through unchanged. This used to be the source of "no audio":
        // a half-right conversion silently produced nothing. A straight copy can
        // never do that.
        val delaySamples = delayBufferL.size
        if (!active || delaySamples == 0 || channelCount !in 1..2) {
            val passthrough = replaceOutputBuffer(size)
            passthrough.put(inputBuffer.duplicate())
            inputBuffer.position(inputBuffer.limit())
            passthrough.flip()
            return
        }

        // ---- 8D path -----------------------------------------------------------
        // Everything is derived from the configured format. Byte order is handled
        // explicitly so this works on big- and little-endian devices alike.
        val bytesPerFrame = channelCount * BYTES_PER_SAMPLE
        val frames = size / bytesPerFrame
        if (frames <= 0) {
            val passthrough = replaceOutputBuffer(size)
            passthrough.put(inputBuffer.duplicate())
            inputBuffer.position(inputBuffer.limit())
            passthrough.flip()
            return
        }

        // Write into `output` itself. Writing through a duplicate() left this
        // buffer's position at 0, so flip() truncated the result to zero bytes —
        // the processor "succeeded" and the sink received silence.
        val output = replaceOutputBuffer(size).order(ByteOrder.nativeOrder())
        // Media3 hands over native-order PCM, but tests and some decoders can use
        // big-endian. Read in whatever order the buffer declares so the samples we
        // parse are the ones the decoder meant.
        val source = inputBuffer.duplicate().order(inputBuffer.order())

        // Depth 0.45 (level 1) .. 1.0 (level 16). The floor keeps level 1 audible
        // as motion rather than as a static widen.
        val depth = 0.45f + (level - 1) * (0.55f / 15f)
        // Reflection mix grows with depth: a suggestion of a room at low levels,
        // a clear one at high.
        val roomGain = (0.10f + (level - 1) * (0.12f / 15f)) * intensity

        // Head-shadow coefficient. The one-pole follows a cutoff that rises as the
        // sound comes round to that ear: cos-based, so the near ear keeps treble
        // and the far ear loses it. 0.02 is a strong (bright) filter, 0.55 dark.
        val shadowOpen = 0.55f
        val shadowClosed = 0.04f

        val angleStep = (2.0 * PI) / (sampleRate.toDouble() * orbitSeconds.coerceAtLeast(1f))
        // A few milliseconds of Haas delay, scaled by intensity.
        val haasSamples = ((sampleRate * 0.004f) * intensity).toInt().coerceIn(1, delaySamples - 1)
        // How fast the smoothed gain follows the LFO.
        val glide = 1f / (sampleRate * 0.02f)
        val isMono = channelCount == 1

        for (frame in 0 until frames) {
            val first = source.getShort() / 32768f
            // Mono has no stereo image to rotate; both sides start from the same
            // sample so the orbit still produces useful movement.
            val left = first
            val right = if (isMono) first else source.getShort() / 32768f

            delayBufferL[writeIndex] = left
            delayBufferR[writeIndex] = right

            var readIndex = writeIndex - haasSamples
            if (readIndex < 0) readIndex += delaySamples
            val delayedL = delayBufferL[readIndex]
            val delayedR = delayBufferR[readIndex]

            writeIndex++
            if (writeIndex >= delaySamples) writeIndex = 0

            val pan = sin(lfoPhase).toFloat() // -1 = hard left, +1 = hard right
            // Equal-power panning with a floor: without it a hard pan mutes one
            // ear completely, which sounds like a dead earbud rather than motion.
            val gL = cos(((pan + 1f) * 0.25f).toDouble() * PI).toFloat() * 1.4f
            val gR = sin(((pan + 1f) * 0.25f).toDouble() * PI).toFloat() * 1.4f

            // Blend constant-power panning towards an even split by depth, so low
            // levels widen the image instead of swinging it.
            targetGainL = ((1f - depth) * 0.707f + depth * gL).coerceAtLeast(MIN_EAR_GAIN)
            targetGainR = ((1f - depth) * 0.707f + depth * gR).coerceAtLeast(MIN_EAR_GAIN)

            gainL += (targetGainL - gainL) * glide
            gainR += (targetGainR - gainR) * glide

            wet += (intensity - wet) * glide

            // 3. Head shadow. The ear away from the source is low-passed: as the
            //    sound swings right (+pan), the left ear darkens and vice versa.
            //    A one-pole is enough — the cue is the loss of treble, not detail.
            val nearL = (1f - pan) * 0.5f   // 1 = source is left
            val nearR = (1f + pan) * 0.5f   // 1 = source is right
            val coeffL = shadowClosed + (shadowOpen - shadowClosed) * nearL
            val coeffR = shadowClosed + (shadowOpen - shadowClosed) * nearR
            shadowL += (delayedL - shadowL) * coeffL
            shadowR += (delayedR - shadowR) * coeffR

            // 4. Early reflections from the mono sum. Reading four taps at
            //    different offsets and averaging them decorrelates the field
            //    without the metallic ring a single long tap would give.
            reflection[reflectionIndex] = (delayedL + delayedR) * 0.5f
            val rA = tap(reflection, reflectionIndex, tapA)
            val rB = tap(reflection, reflectionIndex, tapB)
            val rC = tap(reflection, reflectionIndex, tapC)
            val rD = tap(reflection, reflectionIndex, tapD)
            reflectionIndex++
            if (reflectionIndex >= reflection.size) reflectionIndex = 0
            val room = (rA + rB - rC - rD) * 0.25f * roomGain

            // The dry/early pair keeps the Haas delay forward; the shadowed copy
            // carries the directional cue. Both are needed: delay localises, the
            // filter tells the ear which side it came from.
            val wetL = (0.30f * left + 0.70f * delayedL) * gainL + shadowL * 0.55f + room
            val wetR = (0.30f * right + 0.70f * delayedR) * gainR + shadowR * 0.55f - room

            val outL = softClip(left * (1f - wet) + wetL * wet)
            val outR = softClip(right * (1f - wet) + wetR * wet)

            // Exactly as many samples out as in. Writing two samples for a mono
            // frame overflowed the output buffer and threw inside the audio
            // thread, which on a device looks like playback simply dying.
            if (isMono) {
                output.putShort(toPcm16((outL + outR) * 0.5f))
            } else {
                output.putShort(toPcm16(outL))
                output.putShort(toPcm16(outR))
            }

            lfoPhase += angleStep
            if (lfoPhase >= 2.0 * PI) lfoPhase -= 2.0 * PI
        }

        // Any trailing bytes (a partial frame from the decoder) are passed
        // through rather than dropped, so the byte count always matches.
        if (output.position() < size) {
            output.put(source)
        }

        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    /** Reads `offset` samples behind the write head, wrapping once. */
    private fun tap(buffer: FloatArray, head: Int, offset: Int): Float {
        if (buffer.isEmpty()) return 0f
        var index = head - offset
        while (index < 0) index += buffer.size
        return buffer[index]
    }

    private fun toPcm16(value: Float): Short =
        (value.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()


    private companion object {
        /** Never drop a channel to silence; kept low so the effect still reads. */
        const val MIN_EAR_GAIN = 0.18f
        const val BYTES_PER_SAMPLE = 2
    }

    /** tanh-style soft limiter, cheap and symmetric. */
    private fun softClip(value: Float): Float {
        if (value > 0.7f) return 0.7f + (1f - 0.7f) * (1f - kotlin.math.exp(-(value - 0.7f) * 3f))
        if (value < -0.7f) return -0.7f - (1f - 0.7f) * (1f - kotlin.math.exp((value + 0.7f) * 3f))
        return value
    }
}
