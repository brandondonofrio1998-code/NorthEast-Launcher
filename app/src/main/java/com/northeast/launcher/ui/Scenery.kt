package com.northeast.launcher.ui

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.northeast.launcher.R
import com.northeast.launcher.data.BreezeMode
import com.northeast.launcher.data.BreezeMotion
import com.northeast.launcher.data.ClockFormat
import com.northeast.launcher.data.HomeRules
import com.northeast.launcher.data.LauncherSettings
import com.northeast.launcher.data.SceneryMode
import com.northeast.launcher.data.Season
import com.northeast.launcher.ui.theme.LocalLook
import com.northeast.launcher.ui.theme.Woodland
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * What the breeze should do right now, decided by [LauncherApp]: the mode, the full-gust skew (strength ×
 * season), the season's speed, whether motion is allowed at all (launcher in front, not dimmed, animations
 * on), and whether to show a gust soon after a change (on the settings screen, so changes can be seen).
 */
@Immutable
data class BreezeConfig(
    val mode: BreezeMode,
    val skew: Float,
    val speed: Float,
    val active: Boolean,
    val preview: Boolean = false,
)

val LocalBreeze = compositionLocalOf { BreezeConfig(BreezeMode.OFF, 0f, 1f, active = false) }

/** ~30 fps is plenty for a slow sway and halves the drawing work. */
private const val BREEZE_FRAME_NANOS = 33_000_000L

/**
 * The woodland backdrop: background and up to three tinted pine-ridge layers.
 * Vectors are rasterized once and cached by Compose. With the breeze on, each layer is only redrawn
 * with a slight skew during a gust (draw phase only: no recomposition or layout); between gusts nothing runs.
 * [content] is inset by the "Screen edge padding" setting for TVs that crop the picture.
 */
@Composable
fun Scenery(content: @Composable BoxScope.() -> Unit) {
    val look = LocalLook.current
    val breeze = LocalBreeze.current
    val moving = breeze.active && breeze.mode != BreezeMode.OFF && look.scenery != SceneryMode.NONE
    val time = rememberBreezeTime(breeze, moving)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(look.background),
    ) {
        when (look.scenery) {
            SceneryMode.FULL -> {
                RidgeLayer(R.drawable.pine_ridge_far, look.ridge.far, BreezeMotion.FAR, breeze, time)
                RidgeLayer(R.drawable.pine_ridge_mid, look.ridge.mid, BreezeMotion.MID, breeze, time)
                RidgeLayer(R.drawable.pine_ridge_near, look.ridge.near, BreezeMotion.NEAR, breeze, time)
            }
            SceneryMode.FRONT_ONLY -> RidgeLayer(R.drawable.pine_ridge_near, look.ridge.near, BreezeMotion.NEAR, breeze, time)
            SceneryMode.NONE -> Unit
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(look.edgePadding),
            content = content,
        )
    }
}

/**
 * One ridge layer, full width at the bottom (artwork is 1920 × 360). With the breeze on, it's drawn 4%
 * wider on each side so a leaning tree never shows the artwork's cut edge at the screen border.
 */
@Composable
private fun BoxScope.RidgeLayer(
    @DrawableRes res: Int,
    color: Color,
    layer: BreezeMotion.Layer,
    breeze: BreezeConfig,
    time: FloatState,
) {
    val tint = remember(color) { ColorFilter.tint(color) }
    val matrix = remember { Matrix() }
    val overscan = breeze.mode != BreezeMode.OFF
    Image(
        painter = painterResource(res),
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        colorFilter = tint,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = (width * RIDGE_ASPECT).roundToInt()
                val extra = if (overscan) (width * 0.04f).roundToInt() else 0
                val placeable = measurable.measure(Constraints.fixed(width + 2 * extra, height))
                layout(width, height) { placeable.place(-extra, 0) }
            }
            .drawWithContent {
                val t = time.floatValue // read here only: a change redraws this layer, nothing else
                val skew = if (t < 0f) 0f else BreezeMotion.lean(breeze.mode, layer, t, breeze.speed) * breeze.skew
                if (skew == 0f) {
                    drawContent()
                } else {
                    // Lean the treetops sideways, pivoting on this layer's ground line.
                    matrix.reset()
                    matrix.values[Matrix.SkewX] = skew
                    matrix.values[Matrix.TranslateX] = -skew * size.height * layer.pivot
                    withTransform({ transform(matrix) }) { this@drawWithContent.drawContent() }
                }
            },
    )
}

private const val RIDGE_ASPECT = 360f / 1920f

/**
 * Seconds into the current gust (or into the constant sway), or -1 at rest. Between gusts it just waits:
 * no frames are requested at all. During motion it updates at about 30 fps.
 */
@Composable
private fun rememberBreezeTime(breeze: BreezeConfig, moving: Boolean): FloatState {
    val time = remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(breeze.mode, breeze.speed, breeze.skew, moving) {
        time.floatValue = -1f
        if (!moving) return@LaunchedEffect
        when (breeze.mode) {
            BreezeMode.OFF -> Unit
            BreezeMode.GUSTS -> {
                var first = true
                while (true) {
                    delay(if (first && breeze.preview) 1_000L else BreezeMotion.nextGapMs(Random.Default))
                    first = false
                    runBreeze(time, BreezeMotion.gustSeconds(breeze.speed))
                    time.floatValue = -1f
                }
            }
            BreezeMode.CONSTANT -> runBreeze(time, Float.POSITIVE_INFINITY)
        }
    }
    return time
}

private suspend fun runBreeze(time: MutableFloatState, seconds: Float) {
    val start = withFrameNanos { it }
    var lastShown = Long.MIN_VALUE
    while (true) {
        val now = withFrameNanos { it }
        val t = (now - start) / 1_000_000_000f
        if (t >= seconds) return
        if (now - lastShown >= BREEZE_FRAME_NANOS) {
            lastShown = now
            time.floatValue = t
        }
    }
}

/** Wall-clock time that updates once a minute, on the minute. One ticker drives the clock, dimming and season. */
@Composable
fun rememberMinuteTicker(): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now.longValue = System.currentTimeMillis()
            delay(60_000L - now.longValue % 60_000L)
        }
    }
    return now
}

/** Clock, date, greeting and season name (each optional), top-right. */
@Composable
fun TopInfo(nowMillis: Long, settings: LauncherSettings, season: Season, modifier: Modifier = Modifier) {
    if (!settings.showClock && !settings.showDate && !settings.showGreeting && !settings.showSeasonName) return
    val context = LocalContext.current
    val timeFormat = remember(context, settings.clockFormat) {
        when (settings.clockFormat) {
            ClockFormat.SYSTEM -> DateFormat.getTimeFormat(context)
            ClockFormat.H12 -> SimpleDateFormat("h:mm a", Locale.getDefault())
            ClockFormat.H24 -> SimpleDateFormat("HH:mm", Locale.getDefault())
        }
    }
    val dateFormat = remember {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), Locale.getDefault())
    }
    val date = Date(nowMillis)
    val hour = remember(nowMillis) { Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.HOUR_OF_DAY) }
    Column(modifier = modifier, horizontalAlignment = Alignment.End) {
        if (settings.showClock) {
            Text(timeFormat.format(date), style = MaterialTheme.typography.headlineSmall, color = Woodland.Birch)
        }
        if (settings.showDate) {
            Text(dateFormat.format(date), style = MaterialTheme.typography.titleSmall, color = Woodland.BirchMuted)
        }
        if (settings.showGreeting) {
            Text(HomeRules.greeting(hour), style = MaterialTheme.typography.titleSmall, color = Woodland.BirchMuted)
        }
        if (settings.showSeasonName) {
            Text(season.displayName, style = MaterialTheme.typography.labelMedium, color = Woodland.BirchFaint)
        }
    }
}
