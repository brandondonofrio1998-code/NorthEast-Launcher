package com.northeast.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BreezeMotionTest {

    @Test
    fun gustStartsAndEndsAtRest() {
        for (speed in listOf(0.75f, 1f, 1.2f)) {
            assertEquals(0f, BreezeMotion.gust(0f, speed), 0f)
            assertEquals(0f, BreezeMotion.gust(-1f, speed), 0f)
            val end = (BreezeMotion.RISE_SECONDS + BreezeMotion.SETTLE_SECONDS) / speed
            assertEquals(0f, BreezeMotion.gust(end, speed), 0f)
            assertEquals(0f, BreezeMotion.gust(end + 5f, speed), 0f)
            // Just before the end it has almost settled.
            assertTrue(BreezeMotion.gust(end - 0.05f, speed) < 0.01f)
        }
    }

    @Test
    fun gustPeaksNearFullLeanAndNeverOvershoots() {
        var peak = 0f
        var t = 0f
        while (t < 5f) {
            val v = BreezeMotion.gust(t, 1f)
            assertTrue("lean $v at $t", v in 0f..1f)
            peak = maxOf(peak, v)
            t += 1f / 120f
        }
        assertTrue("peak $peak", peak > 0.85f)
    }

    @Test
    fun gustDurationIncludesTheFarLayerLag() {
        val speed = 0.75f
        val total = BreezeMotion.gustSeconds(speed)
        assertEquals(0f, BreezeMotion.lean(BreezeMode.GUSTS, BreezeMotion.FAR, total, speed), 0f)
        assertTrue(BreezeMotion.lean(BreezeMode.GUSTS, BreezeMotion.FAR, total - 1f, speed) > 0f)
    }

    @Test
    fun constantSwayStaysGentleAndNeverStops() {
        var min = 1f
        var max = 0f
        var t = 0f
        while (t < 60f) {
            val v = BreezeMotion.constant(t, 1f)
            min = minOf(min, v); max = maxOf(max, v)
            t += 0.05f
        }
        assertTrue("min $min", min > 0.03f)
        assertTrue("max $max", max < 0.8f)
    }

    @Test
    fun layersLeanLessTheFartherAwayTheyAre() {
        val t = 1.5f
        val near = BreezeMotion.lean(BreezeMode.GUSTS, BreezeMotion.NEAR, t, 1f)
        val far = BreezeMotion.lean(BreezeMode.GUSTS, BreezeMotion.FAR, t, 1f)
        assertTrue(near > far)
        assertEquals(0f, BreezeMotion.lean(BreezeMode.OFF, BreezeMotion.NEAR, t, 1f), 0f)
    }

    @Test
    fun gapsBetweenGustsAreThirtyToSixtySeconds() {
        val random = Random(7)
        repeat(1000) {
            val gap = BreezeMotion.nextGapMs(random)
            assertTrue(gap in 30_000L..60_000L)
        }
    }

    @Test
    fun seasonsShapeTheFeelOnlyWhenFollowed() {
        assertEquals(BreezeMotion.NEUTRAL, BreezeMotion.feel(Season.FOLIAGE, followSeasons = false))
        val winter = BreezeMotion.feel(Season.WINTER, true)
        val fall = BreezeMotion.feel(Season.FOLIAGE, true)
        assertTrue(winter.speed < 1f && winter.amplitude < 1f)
        assertTrue(fall.speed > 1f && fall.amplitude > 1f)
        assertTrue(BreezeMotion.feel(Season.SUMMER, true).amplitude < 1f)
    }

    @Test
    fun strengthsIncrease() {
        val skews = BreezeStrength.entries.map { it.skew }
        assertEquals(skews.sorted(), skews)
    }

    @Test
    fun frameGateLetsTheFirstFrameThroughThenAboutThirtyPerSecond() {
        // Real frame times are large uptime values; the first must pass (regression: it never did).
        val gate = BreezeMotion.FrameGate(33_000_000L)
        val start = 987_654_321_000_000L
        val vsync = 16_666_667L
        val passed = (0 until 60).count { gate.pass(start + it * vsync) }
        assertTrue(gate.toString(), passed in 29..31)
        val fresh = BreezeMotion.FrameGate()
        assertTrue(fresh.pass(start))
        assertTrue(!fresh.pass(start + vsync))
        assertTrue(fresh.pass(start + 2 * vsync))
    }
}
