package com.openlauncher.app

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Night-drive "screen off": a plain black full-screen page with the backlight
 * turned down as far as the system allows. Tap anywhere to return.
 *
 * Deliberately a normal activity rather than an always-on-top overlay, so the
 * head unit's reverse / 360 camera can still pop up above it when needed.
 */
class ScreenOffActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.attributes = window.attributes.apply {
            // 0 = minimum backlight; only affects this screen and resets when it closes
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
        }

        val black = View(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnClickListener { finish() }
        }
        setContentView(black)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, black).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        /** Special shortcut "package" that triggers this screen from the dock. */
        const val SHORTCUT_ID = "openlauncher:screen_off"
    }
}
