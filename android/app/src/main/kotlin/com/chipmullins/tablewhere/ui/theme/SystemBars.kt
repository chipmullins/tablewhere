package com.chipmullins.tablewhere.ui.theme

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** How many saffron screens are up. Their status bar icons are dark in either appearance (white on saffron can't be read). */
private var saffronScreens by mutableIntStateOf(0)

/**
 * Status and navigation bar icons that match what's under them. They follow
 * the app's own appearance (Settings → Appearance), which can differ from the phone's.
 */
@Composable
fun SystemBars() {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    val dark = T.isDark
    val onSaffron = saffronScreens > 0
    DisposableEffect(activity, dark, onSaffron) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark && !onSaffron },
            // The scrims Android draws behind the three-button bar (the same as its defaults).
            navigationBarStyle = SystemBarStyle.auto(Color.argb(0xe6, 0xFF, 0xFF, 0xFF), Color.argb(0x80, 0x1b, 0x1b, 0x1b)) { dark },
        )
        onDispose {}
    }
}

/** Put this in a screen that's saffron behind the status bar, while [on]. */
@Composable
fun SaffronStatusBar(on: Boolean = true) {
    if (on) DisposableEffect(Unit) {
        saffronScreens++
        onDispose { saffronScreens-- }
    }
}

/** The same for a full-screen dialog, which has its own window. Call it inside the dialog. */
@Composable
fun DialogSystemBars() {
    val view = LocalView.current
    val dark = T.isDark
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
