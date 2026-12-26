package dev.heartline.ui.components.scenes

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalResources
import dev.heartline.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Rendered pictures behind the pages (Blender Cycles scenes, made by the scripts in tools/render): each page names the
 * picture its own data calls for. They are named by their resource ids: looked up by name, the release build's shrinker
 * took them for unused and left them all out.
 */
object Pictures {
    private enum class Slot(val hue: Float) { NIGHT_LATE(211f), SUNRISE(229f), MORNING(208f), AFTERNOON(197f), SUNSET(268f), NIGHT_EARLY(217f) }
    // Bengaluru through the year: sunrise about 6:00-6:45, sunset about 18:00-18:50.
    private fun slot(hour: Float) = when {
        hour < 5.5f -> Slot.NIGHT_LATE; hour < 7.5f -> Slot.SUNRISE; hour < 12f -> Slot.MORNING
        hour < 17.25f -> Slot.AFTERNOON; hour < 19f -> Slot.SUNSET; else -> Slot.NIGHT_EARLY
    }
    private val calm = intArrayOf(R.drawable.sea_calm_night_late, R.drawable.sea_calm_sunrise, R.drawable.sea_calm_morning,
        R.drawable.sea_calm_afternoon, R.drawable.sea_calm_sunset, R.drawable.sea_calm_night_early)
    private val medium = intArrayOf(R.drawable.sea_medium_night_late, R.drawable.sea_medium_sunrise, R.drawable.sea_medium_morning,
        R.drawable.sea_medium_afternoon, R.drawable.sea_medium_sunset, R.drawable.sea_medium_night_early)
    private val rough = intArrayOf(R.drawable.sea_rough_night_late, R.drawable.sea_rough_sunrise, R.drawable.sea_rough_morning,
        R.drawable.sea_rough_afternoon, R.drawable.sea_rough_sunset, R.drawable.sea_rough_night_early)

    /** Today: the sea for readiness (calm when rested) at the time of day. */
    fun today(readiness: Int?, hour: Float): Int = when { readiness == null || readiness in 55..74 -> medium; readiness >= 75 -> calm; else -> rough }[slot(hour).ordinal]
    /**
     * The hue each picture gives its page. The sea's are its mean hue weighted by colour strength (the three sea states
     * at one hour differ by at most 8 degrees), with sunset moved from 261 towards its magenta sky; Activity's is the
     * hill's green, not the mist's blue; Heart's the ridges' red, not the violet above them.
     */
    fun seaHue(hour: Float) = slot(hour).hue
    /** Health age: one tree, in spring leaf when you're younger than your years, in autumn when older. */
    fun healthAge(gap: Int?): Int = when { gap == null || gap in -1..1 -> R.drawable.tree_steady; gap < 0 -> R.drawable.tree_young; else -> R.drawable.tree_older }
    /** Stress: stones balanced in still water, leaning as the day's average rises (the watch's own bands). */
    fun stress(avg: Int?): Int = when { avg == null || avg < 40 -> R.drawable.stones_calm; avg < 60 -> R.drawable.stones_medium; else -> R.drawable.stones_high }
    /** Heart: the land as rugged as the heart rate (see [ridgeLevel]). */
    fun heart(bpm: Int?): Int = when (ridgeLevel(bpm)) { 0 -> R.drawable.heart_calm; 1 -> R.drawable.heart_medium; else -> R.drawable.heart_rugged }
    /** Activity: how far up the hill the day's steps have climbed. */
    fun activity(steps: Int, goal: Int): Int = when {
        goal > 0 && steps >= goal -> R.drawable.activity_goal; goal > 0 && steps >= goal * 0.35f -> R.drawable.activity_mid; else -> R.drawable.activity_low
    }
    /** Sleep: how still the night was, by its sleep score. */
    fun sleep(score: Int?): Int = when { score == null || score in 60..79 -> R.drawable.sleep_ok; score >= 80 -> R.drawable.sleep_deep; else -> R.drawable.sleep_restless }
    val body = R.drawable.clouds
    val insights = R.drawable.lighthouse
    val trends = R.drawable.observatory
    val workout = R.drawable.gym
    val watch = R.drawable.watch_studio_fabric
    const val AGE_HUE = 36f
    const val STRESS_HUE = 174f
    const val BODY_HUE = 206f
    const val INSIGHTS_HUE = 226f
    const val TRENDS_HUE = 262f
    const val WORKOUT_HUE = 20f
    const val SLEEP_HUE = 232f
    const val HEART_HUE = 337f
    const val ACTIVITY_HUE = 152f
    const val WATCH_HUE = 196f

    /** Every page picture's width over its height (the watch's fabric is wider), known before it is read so the page is laid out once. */
    const val RATIO = 1280f / 1190f

    /** Pictures read lately, kept while pages open and close: reading one takes longer than a frame. A whole one is 6 MB, a tile's 1.5 MB. */
    private val kept = object : LruCache<Int, ScenePicture>(30) { override fun sizeOf(key: Int, value: ScenePicture) = if (key < 0) 1 else 4 }
    private val reading = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Picture [id], [small] at half its size: at once, being read off the main thread if it isn't here yet. It goes
     * straight to the graphics memory, so showing it first costs no frame.
     */
    internal fun get(res: Resources, id: Int, small: Boolean): ScenePicture {
        val key = if (small) -id else id
        return kept.get(key) ?: ScenePicture().also { picture ->
            kept.put(key, picture)
            reading.launch {
                picture.bitmap = BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply {
                    inScaled = false; inSampleSize = if (small) 2 else 1; inPreferredConfig = Bitmap.Config.HARDWARE
                })?.asImageBitmap()
            }
        }
    }
}

/** A page's picture: there at once, with its [bitmap] following when it has been read. */
@Stable
class ScenePicture internal constructor() { var bitmap by mutableStateOf<ImageBitmap?>(null); internal set }

/** Picture [id], [small] for tiles and thumbnails; null without an [id]. */
@Composable
fun rememberScenePicture(@DrawableRes id: Int?, small: Boolean = false): ScenePicture? {
    if (id == null) return null
    val res = LocalResources.current
    return remember(id, small) { Pictures.get(res, id, small) }
}
