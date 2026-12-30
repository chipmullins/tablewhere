package com.chipmullins.tablewhere

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.chipmullins.tablewhere.core.GroupLinks
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.RootScreen
import com.chipmullins.tablewhere.ui.SpinSource
import com.chipmullins.tablewhere.ui.theme.Appearance
import com.chipmullins.tablewhere.ui.theme.SystemBars
import com.chipmullins.tablewhere.ui.theme.TablewhereTheme

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // SystemBars() takes over once the app's own appearance is known.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.auto(0x00000000, 0x00000000))
        // The app draws its own light and dark palettes. Never let Android's
        // force dark (or Android 16's "Expanded" dark theme) recolor it on top:
        // that turned the saffron tab and switches gray. The window picks this
        // up from the splash theme, so turn it off here too.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.decorView.isForceDarkAllowed = false
        // Not again after a rotation: the screen it opened is still there.
        if (savedInstanceState == null) handle(intent)
        setContent {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) LocalView.current.isForceDarkAllowed = false
            val appearance by Prefs.get(this).appearance.state.collectAsState()
            TablewhereTheme(Appearance.fromId(appearance)) {
                SystemBars()
                RootScreen(model)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /**
     * Invite links (https://forkroad-app.web.app/v/<id>, App Links), and
     * tablewhere:// links from notifications, the widget and shortcuts.
     */
    private fun handle(intent: Intent?) {
        val uri: Uri = intent?.data ?: return
        if (uri.scheme == "https") {
            GroupLinks.sessionId(uri.toString())?.let { model.pendingGroupSessionId = it; model.select(AppTab.GROUP) }
            return
        }
        if (uri.scheme != "tablewhere") return
        when (uri.host) {
            "group" -> {
                val id = uri.pathSegments.firstOrNull()
                model.select(AppTab.GROUP)
                if (id != null && id != "new") model.pendingGroupSessionId = id
                if (id == "new") model.pendingNewPlan = true
                if (uri.getQueryParameter("onmyway") == "1") model.pendingOnMyWay = id
            }
            "join" -> { model.pendingJoinCode = uri.getQueryParameter("code"); model.select(AppTab.GROUP) }
            "spin" -> {
                if (uri.getQueryParameter("source") == "favorites") model.spinSource = SpinSource.FAVORITES
                model.eatIn = false
                model.select(AppTab.SPIN)
                if (uri.getQueryParameter("go") == "1") model.pendingSpin = true
            }
            "place" -> {
                val id = uri.getQueryParameter("id")
                val pick = Prefs.get(this).tonightsPick
                if (pick != null && pick.id == id) { model.pendingPlace = pick; model.select(AppTab.DISCOVER) }
            }
            "visit" -> model.checkVisit = true
            "discover" -> model.select(AppTab.DISCOVER)
            "lists" -> model.select(AppTab.LISTS)
        }
    }
}
