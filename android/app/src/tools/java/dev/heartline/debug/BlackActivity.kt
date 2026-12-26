package dev.heartline.debug

import android.app.Activity
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/**
 * A fully black screen for the phone that sits by the watch. Its panel is AMOLED, so black pixels are off and can't burn
 * in, while the phone stays awake and unlocked for the camera and the watch. Tap twice to leave. While it shows, the laptop
 * can look through the camera and set its focus: [FocusStream].
 *
 *     adb shell am start -n dev.heartline/dev.heartline.debug.BlackActivity
 */
class BlackActivity : Activity() {
    private var focus: FocusStream? = null

    override fun onStart() {
        super.onStart()
        focus = FocusStream(applicationContext).also { it.start() }
    }

    override fun onStop() {
        focus?.stop()
        focus = null
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            screenBrightness = 0f
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        window.setDecorFitsSystemWindows(false)
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onDoubleTap(e: MotionEvent): Boolean { finish(); return true }
        })
        setContentView(View(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            setOnTouchListener { _, e -> taps.onTouchEvent(e) }
        })
        hideBars()
    }

    // The bars come back after a swipe or another app, so they are hidden again each time this gets the screen.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    private fun hideBars() {
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }
}
