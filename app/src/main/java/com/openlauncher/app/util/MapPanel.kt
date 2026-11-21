package com.openlauncher.app.util

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import com.openlauncher.app.data.MapEmbedMode

/**
 * Opens the navigation app beside the launcher so the home screen can show
 * media on the left and a live map on the right.
 *
 * A normal (non-system) launcher cannot embed another app's UI, so this asks
 * Android to place the map app in a window over the map panel:
 *  - FLOATING: freeform window with launch bounds = the panel's rectangle.
 *    Works only when the head unit's firmware has freeform windows enabled.
 *  - SPLIT:    Android split-screen via FLAG_ACTIVITY_LAUNCH_ADJACENT.
 * If the system ignores the request, the map app simply opens full screen —
 * MainActivity detects that and falls back to tile mode.
 */
object MapPanel {

    enum class Method { FLOATING, SPLIT, FULLSCREEN, NONE }

    // android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM (hidden constant)
    private const val WINDOWING_MODE_FREEFORM = 5
    // android.app.ActivityManager.StackId.FREEFORM_WORKSPACE_STACK_ID (Android 7–8, hidden)
    private const val FREEFORM_WORKSPACE_STACK_ID = 2

    /** Common navigation apps, in order of preference, used when none is chosen. */
    private val KNOWN_MAP_APPS = listOf(
        "com.google.android.apps.maps",
        "com.waze",
        "com.here.app.maps",
        "com.sygic.aura",
        "net.osmand.plus",
        "net.osmand",
        "app.organicmaps",
        "ru.yandex.yandexnavi",
        "com.baidu.BaiduMap",
        "com.autonavi.minimap"
    )

    fun detectMapApp(ctx: Context): String? =
        KNOWN_MAP_APPS.firstOrNull { launchIntent(ctx, it) != null }

    fun resolveMapPackage(ctx: Context, chosen: String): String? =
        chosen.takeIf { it.isNotEmpty() && launchIntent(ctx, it) != null } ?: detectMapApp(ctx)

    fun appLabel(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun globalInt(ctx: Context, name: String): Int =
        runCatching { Settings.Global.getInt(ctx.contentResolver, name, 0) }.getOrDefault(0)

    /** True when the firmware advertises (or has been switched to) freeform windows. */
    fun freeformAvailable(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT) ||
            globalInt(ctx, "enable_freeform_support") == 1
    }

    fun splitAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N

    fun launchIntent(ctx: Context, pkg: String): Intent? {
        val pm = ctx.packageManager
        return runCatching {
            pm.getLaunchIntentForPackage(pkg)
                ?: pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).setPackage(pkg), 0)
                    .firstOrNull()?.activityInfo?.let { ai ->
                        Intent(Intent.ACTION_MAIN).setClassName(ai.packageName, ai.name)
                    }
        }.getOrNull()
    }

    /** Which method [open] will try for this mode on this device. */
    fun plannedMethod(ctx: Context, mode: MapEmbedMode, haveBounds: Boolean): Method = when (mode) {
        MapEmbedMode.TILE     -> Method.FULLSCREEN
        MapEmbedMode.FLOATING -> if (haveBounds && Build.VERSION.SDK_INT >= 24) Method.FLOATING else Method.FULLSCREEN
        MapEmbedMode.SPLIT    -> if (splitAvailable()) Method.SPLIT else Method.FULLSCREEN
        MapEmbedMode.AUTO     -> when {
            haveBounds && freeformAvailable(ctx) -> Method.FLOATING
            splitAvailable()                     -> Method.SPLIT
            else                                 -> Method.FULLSCREEN
        }
    }

    /**
     * Launches [pkg] using the method chosen for [mode]. [bounds] is the map
     * panel's rectangle in screen pixels. Returns the method actually requested
     * (the system may still ignore it — see MainActivity's fallback check).
     */
    fun open(activity: Activity, pkg: String, mode: MapEmbedMode, bounds: Rect?): Method {
        val base = launchIntent(activity, pkg) ?: return Method.NONE
        base.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return when (plannedMethod(activity, mode, bounds != null)) {
            Method.FLOATING -> if (startFloating(activity, base, bounds!!)) Method.FLOATING
                               else if (startPlain(activity, base)) Method.FULLSCREEN else Method.NONE
            Method.SPLIT    -> if (startSplit(activity, base)) Method.SPLIT
                               else if (startPlain(activity, base)) Method.FULLSCREEN else Method.NONE
            else            -> if (startPlain(activity, base)) Method.FULLSCREEN else Method.NONE
        }
    }

    private fun startPlain(activity: Activity, intent: Intent): Boolean =
        runCatching { activity.startActivity(intent); true }.getOrDefault(false)

    private fun startSplit(activity: Activity, intent: Intent): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        return runCatching {
            activity.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
            true
        }.getOrDefault(false)
    }

    private fun startFloating(activity: Activity, intent: Intent, bounds: Rect): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        return runCatching {
            val opts = ActivityOptions.makeBasic()
            opts.setLaunchBounds(Rect(bounds))
            // The windowing-mode setter is a hidden API: try it, but a launch
            // with bounds alone is still worth attempting if reflection is blocked
            if (Build.VERSION.SDK_INT >= 28) {
                runCatching {
                    ActivityOptions::class.java
                        .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                        .invoke(opts, WINDOWING_MODE_FREEFORM)
                }
            } else {
                runCatching {
                    ActivityOptions::class.java
                        .getMethod("setLaunchStackId", Int::class.javaPrimitiveType)
                        .invoke(opts, FREEFORM_WORKSPACE_STACK_ID)
                }
            }
            activity.startActivity(intent, opts.toBundle())
            true
        }.getOrDefault(false)
    }

    /** Facts about this head unit, shown on the Display Check card in Settings. */
    fun diagnostics(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val displays = runCatching {
            (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).displays
                .joinToString { "${it.displayId}:${it.name}" }
        }.getOrDefault("?")
        fun yesNo(b: Boolean) = if (b) "Yes" else "No"
        return listOf(
            "Device"              to "${Build.MANUFACTURER} ${Build.MODEL}",
            "Android"             to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Freeform feature"    to yesNo(Build.VERSION.SDK_INT >= 24 &&
                                        pm.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)),
            "Freeform setting"    to globalInt(ctx, "enable_freeform_support").toString(),
            "Force resizable"     to globalInt(ctx, "force_resizable_activities").toString(),
            "Split-screen API"    to yesNo(splitAvailable()),
            "Displays"            to displays,
            "Detected map app"    to (detectMapApp(ctx) ?: "none")
        )
    }
}
