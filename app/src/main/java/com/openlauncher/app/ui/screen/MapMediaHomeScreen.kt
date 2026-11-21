package com.openlauncher.app.ui.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.data.AppSettings
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.ui.widget.NowPlayingWidget
import com.openlauncher.app.viewmodel.LauncherViewModel
import kotlinx.coroutines.delay

/**
 * Home layout: media player on the left, map panel on the right.
 * The dock is the launcher's sidebar (set to Bottom by default).
 *
 * The map panel reports its on-screen rectangle so MainActivity can ask
 * Android to open the navigation app in a window exactly over it. If that
 * isn't supported, the panel is a big button that opens the map app.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MapMediaHomeScreen(
    settings: AppSettings,
    nowPlaying: NowPlayingState?,
    isDayMode: Boolean,
    mapAppLabel: String?,
    mapStatus: String,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onLaunchCarPlay: () -> Unit,
    onLaunchAndroidAuto: () -> Unit,
    onTapNowPlaying: () -> Unit,
    hardwareRadio: LauncherViewModel.HardwareRadioState?,
    onLaunchHardwareRadio: () -> Unit,
    onStopHardwareRadio: () -> Unit,
    onRadioSeekUp: () -> Unit,
    onRadioSeekDown: () -> Unit,
    onRadioCycleFm: () -> Unit,
    onRadioSwitchAm: () -> Unit,
    onRadioTune: (band: String, freq: Float) -> Unit,
    onAssignRadio: () -> Unit,
    onMapBounds: (android.graphics.Rect) -> Unit,
    onMapPanelShown: () -> Unit,
    onOpenMap: () -> Unit,
    onChooseMapApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent       = Color(settings.accentColor)
    val gap          = 6.dp
    val hasWallpaper = settings.wallpaperUri.isNotEmpty()
    val panelBg = when {
        isDayMode    -> Color(0xFFFFFFFF)
        hasWallpaper -> Color(0xCC000000)
        else         -> Color.Black.copy(alpha = 0.35f)
    }
    val panelBorder = when {
        isDayMode    -> Color(0xFFCCCCCC)
        hasWallpaper -> Color(0x22FFFFFF)
        else         -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)
    }
    val subText = if (isDayMode) Color(0xFF777777) else Color(0xFF666666)
    val shape   = RoundedCornerShape(6.dp)

    // Give layout a moment to settle, then let the activity try to open the map
    LaunchedEffect(Unit) {
        delay(400)
        onMapPanelShown()
    }

    Row(modifier = modifier.fillMaxSize().padding(gap)) {
        // ── Left: media ───────────────────────────────────────────────────
        Box(
            modifier = Modifier
                .weight(0.4f)
                .fillMaxHeight()
                .clip(shape)
                .background(panelBg)
                .border(1.dp, panelBorder, shape)
        ) {
            NowPlayingWidget(
                state                 = nowPlaying,
                accent                = accent,
                carPlayPackage        = settings.carPlayPackage,
                androidAutoPackage    = settings.androidAutoPackage,
                onPlayPause           = onPlayPause,
                onNext                = onNext,
                onPrev                = onPrev,
                onLaunchCarPlay       = onLaunchCarPlay,
                onLaunchAndroidAuto   = onLaunchAndroidAuto,
                onTapToOpenApp        = onTapNowPlaying,
                modifier              = Modifier.fillMaxSize(),
                isDayMode             = isDayMode,
                hardwareRadio         = hardwareRadio,
                onLaunchHardwareRadio = onLaunchHardwareRadio,
                onStopHardwareRadio   = onStopHardwareRadio,
                onRadioSeekUp         = onRadioSeekUp,
                onRadioSeekDown       = onRadioSeekDown,
                onRadioCycleFm        = onRadioCycleFm,
                onRadioSwitchAm       = onRadioSwitchAm,
                onRadioTune           = onRadioTune,
                onAssignRadio         = onAssignRadio
            )
        }

        Spacer(Modifier.width(gap))

        // ── Right: map panel ──────────────────────────────────────────────
        Box(
            modifier = Modifier
                .weight(0.6f)
                .fillMaxHeight()
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    if (b.width > 0f && b.height > 0f) {
                        onMapBounds(
                            android.graphics.Rect(
                                b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()
                            )
                        )
                    }
                }
                .clip(shape)
                .background(panelBg)
                .border(1.dp, panelBorder, shape)
                .combinedClickable(onClick = onOpenMap, onLongClick = onChooseMapApp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector        = Icons.Default.Map,
                    contentDescription = "Open maps",
                    tint               = accent,
                    modifier           = Modifier.size(72.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text          = (mapAppLabel ?: "CHOOSE MAP APP").uppercase(),
                    color         = if (isDayMode) Color(0xFF111111) else accent,
                    fontSize      = 16.sp,
                    letterSpacing = 3.sp,
                    textAlign     = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text      = mapStatus.ifEmpty {
                        if (mapAppLabel == null) "Tap to pick your navigation app"
                        else "Tap to open  ·  Hold to change app"
                    },
                    color     = subText,
                    fontSize  = 11.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
