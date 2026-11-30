package com.openlauncher.app.util

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.View
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class RearDisplayInfo(
    val displayId: Int,
    val name: String
)

/**
 * Manages system-wide screen dimming overlays for both the primary head unit display
 * and any connected secondary/rear seat Android displays.
 *
 * - When "Draw over other apps" (SYSTEM_ALERT_WINDOW) is granted, attaches non-touchable
 *   black overlay windows so dimming persists over CarPlay, Android Auto, Maps, etc.
 * - When not granted, MainActivity renders an in-app fallback overlay for the primary display.
 */
class ScreenDimmerManager(private val context: Context) {

    private val displayManager =
        context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainWm =
        context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private val _rearDisplays = MutableStateFlow<List<RearDisplayInfo>>(emptyList())
    val rearDisplays: StateFlow<List<RearDisplayInfo>> = _rearDisplays

    private var frontOverlayView: View? = null
    private val rearOverlays = mutableMapOf<Int, RearOverlayHandle>()

    private sealed interface RearOverlayHandle {
        data class WmView(val wm: WindowManager, val view: View) : RearOverlayHandle
        data class Pres(val presentation: Presentation, val view: View) : RearOverlayHandle
    }

    private var lastFrontAlpha = 0f
    private var lastRearAlpha = 0f

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            refreshDisplays()
            applyRearOverlays(lastRearAlpha)
        }

        override fun onDisplayRemoved(displayId: Int) {
            removeRearOverlay(displayId)
            refreshDisplays()
        }

        override fun onDisplayChanged(displayId: Int) {
            refreshDisplays()
        }
    }

    init {
        refreshDisplays()
        displayManager?.registerDisplayListener(
            displayListener,
            Handler(Looper.getMainLooper())
        )
    }

    fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun refreshDisplays() {
        val displays = displayManager?.displays ?: emptyArray()
        _rearDisplays.value = displays
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
            .map { d ->
                val nm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) d.name else null
                RearDisplayInfo(
                    displayId = d.displayId,
                    name = nm?.takeIf { it.isNotBlank() } ?: "Display ${d.displayId}"
                )
            }
    }

    /**
     * Updates both front and rear overlay alphas (0f = off, 1f = full black).
     * Returns true if the front system overlay is active (so MainActivity doesn't double-dim).
     */
    fun updateOverlays(frontAlpha: Float, rearAlpha: Float): Boolean {
        lastFrontAlpha = frontAlpha.coerceIn(0f, 1f)
        lastRearAlpha = rearAlpha.coerceIn(0f, 1f)

        val hasOverlayPerm = canDrawOverlays()
        val frontOverlayActive = if (hasOverlayPerm && lastFrontAlpha > 0f) {
            applyFrontOverlay(lastFrontAlpha)
        } else {
            removeFrontOverlay()
            false
        }

        if (hasOverlayPerm && lastRearAlpha > 0f) {
            applyRearOverlays(lastRearAlpha)
        } else {
            removeAllRearOverlays()
        }

        return frontOverlayActive
    }

    private fun overlayLayoutParams(alpha: Float): WindowManager.LayoutParams {
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        }

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.alpha = alpha.coerceIn(0f, 1f)
        }
    }

    private fun applyFrontOverlay(alpha: Float): Boolean {
        val wm = mainWm ?: return false
        val existing = frontOverlayView
        if (existing != null) {
            return runCatching {
                val lp = existing.layoutParams as WindowManager.LayoutParams
                lp.alpha = alpha
                wm.updateViewLayout(existing, lp)
                true
            }.getOrDefault(false)
        }
        return runCatching {
            val view = View(context).apply { setBackgroundColor(Color.BLACK) }
            wm.addView(view, overlayLayoutParams(alpha))
            frontOverlayView = view
            true
        }.getOrElse {
            frontOverlayView = null
            false
        }
    }

    private fun removeFrontOverlay() {
        val view = frontOverlayView ?: return
        frontOverlayView = null
        runCatching { mainWm?.removeViewImmediate(view) }
    }

    private fun applyRearOverlays(alpha: Float) {
        if (alpha <= 0f || !canDrawOverlays()) {
            removeAllRearOverlays()
            return
        }
        val secondaryDisplays = displayManager?.displays
            ?.filter { it.displayId != Display.DEFAULT_DISPLAY }
            .orEmpty()

        val activeIds = secondaryDisplays.map { it.displayId }.toSet()
        rearOverlays.keys.toList().filter { it !in activeIds }.forEach { removeRearOverlay(it) }

        for (display in secondaryDisplays) {
            val existing = rearOverlays[display.displayId]
            if (existing != null) {
                when (existing) {
                    is RearOverlayHandle.WmView -> runCatching {
                        val lp = existing.view.layoutParams as WindowManager.LayoutParams
                        lp.alpha = alpha
                        existing.wm.updateViewLayout(existing.view, lp)
                    }
                    is RearOverlayHandle.Pres -> {
                        existing.view.alpha = alpha
                    }
                }
                continue
            }

            // Try DisplayContext + WindowManager first; fall back to Presentation if vendor ROM blocks it
            val addedViaWm = runCatching {
                val dispCtx = context.createDisplayContext(display)
                val dispWm = dispCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val view = View(dispCtx).apply { setBackgroundColor(Color.BLACK) }
                dispWm.addView(view, overlayLayoutParams(alpha))
                rearOverlays[display.displayId] = RearOverlayHandle.WmView(dispWm, view)
                true
            }.getOrDefault(false)

            if (!addedViaWm) {
                runCatching {
                    val view = View(context).apply {
                        setBackgroundColor(Color.BLACK)
                        this.alpha = alpha
                    }
                    val pres = Presentation(context, display).apply {
                        @Suppress("DEPRECATION")
                        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        } else {
                            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
                        }
                        window?.setType(type)
                        window?.addFlags(
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        )
                        window?.setBackgroundDrawableResource(android.R.color.transparent)
                        setContentView(view)
                        show()
                    }
                    rearOverlays[display.displayId] = RearOverlayHandle.Pres(pres, view)
                }
            }
        }
    }

    private fun removeRearOverlay(displayId: Int) {
        val handle = rearOverlays.remove(displayId) ?: return
        when (handle) {
            is RearOverlayHandle.WmView -> runCatching { handle.wm.removeViewImmediate(handle.view) }
            is RearOverlayHandle.Pres -> runCatching { handle.presentation.dismiss() }
        }
    }

    private fun removeAllRearOverlays() {
        rearOverlays.keys.toList().forEach { removeRearOverlay(it) }
    }

    fun release() {
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        removeFrontOverlay()
        removeAllRearOverlays()
    }
}
