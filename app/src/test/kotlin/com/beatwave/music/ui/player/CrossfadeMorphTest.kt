package com.beatwave.music.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cover crossfade, pinned by property rather than by shape.
 *
 * The bug these exist for: the previous version faded the incoming cover *in* and the
 * outgoing cover *out* at the same time, so at the midpoint the two layers summed to about
 * 0.77 instead of 1 and the dark player background showed through both — the artwork
 * visibly dimmed and then brightened again halfway through every track change. The fix is
 * structural (the incoming cover is an opaque base, only the outgoing one fades), and the
 * alpha curve below is only ever applied to the layer on top.
 */
class CrossfadeMorphTest {

    private val samples = (0..100).map { it / 100f }

    @Test
    fun `outgoing cover is fully opaque at the start and gone at the end`() {
        assertEquals(1f, crossfadeOutgoingAlpha(0f), 0.0001f)
        assertEquals(0f, crossfadeOutgoingAlpha(1f), 0.0001f)
    }

    @Test
    fun `outgoing cover holds for a beat before it starts to dissolve`() {
        // The eye should register the new track before the old cover begins to leave.
        assertEquals(1f, crossfadeOutgoingAlpha(0.05f), 0.0001f)
        assertTrue(crossfadeOutgoingAlpha(0.2f) < 1f)
    }

    @Test
    fun `outgoing cover never brightens as the transition advances`() {
        samples.zipWithNext().forEach { (earlier, later) ->
            assertTrue(
                "alpha went back up between $earlier and $later",
                crossfadeOutgoingAlpha(later) <= crossfadeOutgoingAlpha(earlier) + 0.0001f,
            )
        }
    }

    @Test
    fun `outgoing cover is still mostly present at the halfway point`() {
        // A linear fade would be at 0.5 here; the outgoing art is meant to linger and then
        // dissolve, not to thin out evenly from the first frame.
        assertTrue(crossfadeOutgoingAlpha(0.5f) > 0.5f)
    }

    @Test
    fun `incoming cover never scales below its final size`() {
        // Anything under 1 would leave a gap between the image and the player's edge,
        // because the incoming cover is the opaque base of the composite.
        samples.forEach { p ->
            assertTrue("incoming scale dipped below 1 at $p", crossfadeIncomingScale(p) >= 1f)
        }
        assertEquals(1f, crossfadeIncomingScale(1f), 0.0001f)
        assertEquals(1.012f, crossfadeIncomingScale(0f), 0.0001f)
    }

    @Test
    fun `incoming cover only ever settles inward`() {
        samples.zipWithNext().forEach { (earlier, later) ->
            assertTrue(
                "incoming scale grew between $earlier and $later",
                crossfadeIncomingScale(later) <= crossfadeIncomingScale(earlier) + 0.0001f,
            )
        }
    }

    @Test
    fun `outgoing cover recedes outward`() {
        assertEquals(1f, crossfadeOutgoingScale(0f), 0.0001f)
        assertEquals(1.03f, crossfadeOutgoingScale(1f), 0.0001f)
    }

    @Test
    fun `bloom is absent at both ends and peaks early`() {
        assertEquals(0f, crossfadeBloomAlpha(0f), 0.0001f)
        assertEquals(0f, crossfadeBloomAlpha(1f), 0.0001f)

        val peakAt = samples.maxByOrNull { crossfadeBloomAlpha(it) } ?: 0f
        assertTrue("bloom should peak in the first half, peaked at $peakAt", peakAt < 0.5f)
        // Subtle by design: the old veil reached 0.85 and washed the cover out.
        assertTrue("bloom is too strong", crossfadeBloomAlpha(peakAt) < 0.35f)
    }

    @Test
    fun `bloom is gone before the incoming cover has fully arrived`() {
        // The bloom belongs to the outgoing cover; leaving it on top of the new art is what
        // made the second half of the melt look hazy.
        assertTrue("bloom still visible at 85%", crossfadeBloomAlpha(0.85f) < 0.05f)
    }

    @Test
    fun `progress outside zero to one is clamped, not extrapolated`() {
        assertEquals(crossfadeOutgoingAlpha(0f), crossfadeOutgoingAlpha(-3f), 0.0001f)
        assertEquals(crossfadeOutgoingAlpha(1f), crossfadeOutgoingAlpha(7f), 0.0001f)
        assertEquals(crossfadeIncomingScale(1f), crossfadeIncomingScale(7f), 0.0001f)
        assertEquals(crossfadeBloomAlpha(0f), crossfadeBloomAlpha(-3f), 0.0001f)
    }
}
