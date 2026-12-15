package com.beatwave.music.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fisheye style is one continuous optical surface, and the whole reason it was reworked
 * is that the old stepped curves snapped a line from one pose to another as the active line
 * moved. A straight-looking list would pass any "does it end up in the right place" check,
 * so these pin the properties that make it read as a surface:
 *
 *  - the rows are mirrored above and below the active line;
 *  - tilt, scale and opacity only ever move one way as a row leaves the centre;
 *  - no two neighbouring rows differ by more than the eye reads as a jump.
 */
class FisheyeLyricsMotionTest {

    @Test
    fun `the active row sits flat, full size and fully opaque`() {
        assertEquals(0f, fisheyeTiltFor(0), 0.0001f)
        assertEquals(1f, fisheyeScaleFor(0), 0.0001f)
        assertEquals(1f, fisheyeAlphaFor(0), 0.0001f)
    }

    @Test
    fun `tilt mirrors above and below the active row`() {
        for (distance in 1..8) {
            assertEquals(
                "row $distance should mirror row -$distance",
                fisheyeTiltFor(distance),
                -fisheyeTiltFor(-distance),
                0.0001f,
            )
        }
        assertTrue("rows above the active line tilt backwards", fisheyeTiltFor(-1) < 0f)
        assertTrue("rows below the active line tilt forwards", fisheyeTiltFor(1) > 0f)
    }

    @Test
    fun `tilt grows with distance, asymptotically bounded`() {
        val tilts = (0..16).map { fisheyeTiltFor(it) }
        tilts.zipWithNext().forEach { (near, far) ->
            assertTrue("tilt must not decrease with distance", far >= near)
        }
        assertTrue("tilt must approach the cylinder limit", tilts.last() <= MAX_CYLINDER_TILT)
        assertTrue("far rows must actually reach a visible tilt", tilts.last() > 10f)
    }

    @Test
    fun `neighbouring rows never jump more than a few degrees`() {
        // The failure this guards: a stepped mapping moved a row by ~3-4 degrees the
        // instant the active line advanced, which read as the list snapping between poses.
        // The active row itself is excluded: it is the centre of the cylinder, so its own
        // step is the full first increment by definition, and it is the one row that
        // animates from flat every time.
        for (distance in 1..12) {
            val step = fisheyeTiltFor(distance + 1) - fisheyeTiltFor(distance)
            assertTrue("tilt step at $distance is $step degrees", step < 3f)
        }
    }

    @Test
    fun `scale falls monotonically and keeps distant rows readable`() {
        val scales = (0..10).map { fisheyeScaleFor(it) }
        scales.zipWithNext().forEach { (near, far) ->
            assertTrue("scale must not increase with distance", far <= near)
        }
        assertTrue("far rows must stay legible, not vanish", scales.last() > 0.55f)
        assertTrue("near rows must still be smaller than the active one", scales[1] < 0.9f)
    }

    @Test
    fun `opacity falls faster than scale but never to nothing`() {
        val opacities = (0..10).map { fisheyeAlphaFor(it) }
        opacities.zipWithNext().forEach { (near, far) ->
            assertTrue("opacity must not increase with distance", far <= near)
        }
        assertTrue("far rows keep a floor of visibility", opacities.last() > 0.1f)
        assertTrue(
            "opacity should fall away faster than scale so the eye is pulled to the centre",
            fisheyeAlphaFor(3) < fisheyeScaleFor(3),
        )
    }
}
