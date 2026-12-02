package com.northeast.launcher.data

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** How the pine trees move. Gusts are rare and brief, so the screen is still almost all the time. */
enum class BreezeMode(val label: String) {
    OFF("Off"),
    GUSTS("Occasional gusts"),
    CONSTANT("Gentle constant"),
}

/** How far the treetops lean at the height of a gust: the skew of the nearest ridge layer. */
enum class BreezeStrength(val label: String, val skew: Float) {
    BARELY("Barely", 0.047f),
    GENTLE("Gentle", 0.106f),
    BREEZY("Breezy", 0.19f),
}

/**
 * The breeze's motion, kept free of Android so it's unit-tested. Values are a lean from 0 (upright)
 * to about 1 (full gust), multiplied by the strength's skew when drawn.
 */
object BreezeMotion {

    /** Seasonal feel: how big and how quick the motion is. */
    data class Feel(val amplitude: Float, val speed: Float)

    val NEUTRAL = Feel(1f, 1f)

    fun feel(season: Season, followSeasons: Boolean): Feel = if (!followSeasons) NEUTRAL else when (season) {
        Season.WINTER -> Feel(0.80f, 0.75f)   // slow and heavy, like snow-laden spruce
        Season.SPRING -> Feel(1.00f, 1.00f)   // the baseline breeze
        Season.SUMMER -> Feel(0.70f, 0.90f)   // calmer
        Season.FOLIAGE -> Feel(1.25f, 1.20f)  // livelier
        Season.STICK -> Feel(1.15f, 1.10f)    // livelier
    }

    /** Ridge layers, far → near: where each one pivots (fraction of its height), its share of the lean, and its lag. */
    data class Layer(val pivot: Float, val share: Float, val lagSeconds: Float)

    val FAR = Layer(pivot = 262f / 360f, share = 0.50f, lagSeconds = 0.30f)
    val MID = Layer(pivot = 292f / 360f, share = 0.75f, lagSeconds = 0.15f)
    val NEAR = Layer(pivot = 330f / 360f, share = 1.00f, lagSeconds = 0.00f)

    /** The gust's rise and settle, in seconds, before the season's speed is applied. */
    const val RISE_SECONDS = 1.1f
    const val SETTLE_SECONDS = 2.9f

    /** Waiting time between gusts. */
    const val MIN_GAP_MS = 30_000L
    const val MAX_GAP_MS = 60_000L

    /** Seconds a whole gust lasts, including the far layer's lag, at [speed]. */
    fun gustSeconds(speed: Float): Float = (RISE_SECONDS + SETTLE_SECONDS) / speed + FAR.lagSeconds

    /** Lean [t] seconds into a gust: a quick rise, a slower settle, and a little flutter. 0 outside the gust. */
    fun gust(t: Float, speed: Float): Float {
        val rise = RISE_SECONDS / speed
        val settle = SETTLE_SECONDS / speed
        if (t <= 0f || t >= rise + settle) return 0f
        val envelope = if (t < rise) smooth(t / rise) else 1f - smooth((t - rise) / settle)
        return envelope * (0.82f + 0.18f * sin(2f * PI.toFloat() * 1.3f * speed * t))
    }

    /** Lean [t] seconds into the never-ending "Gentle constant" sway: always between about 0.06 and 0.78. */
    fun constant(t: Float, speed: Float): Float =
        0.42f + 0.30f * sin(2f * PI.toFloat() * t * speed / 6.5f) + 0.06f * sin(2f * PI.toFloat() * t * speed / 1.9f)

    /** Random wait before the next gust: 30–60 seconds. */
    fun nextGapMs(random: Random): Long = random.nextLong(MIN_GAP_MS, MAX_GAP_MS + 1)

    /** Lean of [layer] at time [t] for [mode]. */
    fun lean(mode: BreezeMode, layer: Layer, t: Float, speed: Float): Float {
        val local = t - layer.lagSeconds
        val raw = when (mode) {
            BreezeMode.OFF -> 0f
            BreezeMode.GUSTS -> gust(local, speed)
            BreezeMode.CONSTANT -> constant(max(local, 0f), speed)
        }
        return raw * layer.share
    }

    /**
     * Lets about every other 60 Hz frame through (~30 fps). The first frame always passes.
     * (A "last frame" starting at Long.MIN_VALUE overflowed and blocked every frame: see BreezeMotionTest.)
     */
    class FrameGate(private val intervalNanos: Long = 33_000_000L) {
        private var last: Long? = null

        fun pass(nowNanos: Long): Boolean {
            val previous = last
            if (previous == null || nowNanos - previous >= intervalNanos) {
                last = nowNanos
                return true
            }
            return false
        }
    }

    private fun smooth(x: Float): Float {
        val c = min(max(x, 0f), 1f)
        return c * c * (3f - 2f * c)
    }
}
