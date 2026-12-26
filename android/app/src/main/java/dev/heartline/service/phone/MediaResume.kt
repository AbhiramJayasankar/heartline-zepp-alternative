package dev.heartline.service.phone

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.media.session.MediaController
import android.os.Build
import android.os.PowerManager
import dev.heartline.app.phone.playbackUnderWay
import dev.heartline.app.phone.refusesBackgroundPlay
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Presses play for the watch, and when the app won't play from the background, opens it where it left off and presses
 * play there. YouTube without Premium is the case this is for: once its video is closed, its media session stays (so
 * the watch still shows the video) in state ERROR, "Required premium account to perform action in background", and
 * ignores play; the session still holds the app's own link to that video (seen on YouTube 21.50, 22 Dec 2026).
 *
 * Opening another app from the background is allowed because the watch is a companion device and the press came from it.
 */
class MediaResume(private val context: Context) {
    enum class Result { PLAYING, OPENED, STILL_LOCKED, FAILED }

    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)

    /**
     * [session] gives the media session to play, looked up again after the app opens, since it may start a new one.
     * [link] is the last session's link, for when the session has gone. A locked phone can't show the app: [onLocked]
     * says so, and it opens if the phone is unlocked within a minute.
     */
    suspend fun play(session: () -> MediaController?, link: PendingIntent?, onLocked: suspend () -> Unit): Result {
        val c = session()
        if (c != null && !refusesBackgroundPlay(c.playbackState?.state)) {
            c.transportControls.play()
            if (starts(session, 3_000)) return Result.PLAYING
        }
        val open = c?.sessionActivity ?: link ?: return Result.FAILED
        if (!usable()) {
            onLocked()
            withTimeoutOrNull(60_000) { while (!usable()) delay(500) } ?: return Result.STILL_LOCKED
        }
        try { send(open) } catch (_: PendingIntent.CanceledException) { return Result.FAILED }
        if (starts(session, 2_500)) return Result.OPENED
        session()?.transportControls?.play()
        return if (starts(session, 4_000)) Result.OPENED else Result.FAILED
    }

    private fun usable() = power.isInteractive && !keyguard.isKeyguardLocked

    private suspend fun starts(session: () -> MediaController?, withinMs: Long): Boolean = withTimeoutOrNull(withinMs) {
        while (!playbackUnderWay(session()?.playbackState?.state)) delay(200)
        true
    } == true

    private fun send(link: PendingIntent) {
        val options = ActivityOptions.makeBasic()
        // Android 14 and later: the sender has to say it lends its right to open things from the background.
        if (Build.VERSION.SDK_INT >= 36) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
        else if (Build.VERSION.SDK_INT >= 34) @Suppress("DEPRECATION") options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        link.send(context, 0, null, null, null, null, options.toBundle())
    }
}
