package com.chipmullins.tablewhere

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.chipmullins.tablewhere.core.GroupLinks
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.RootScreen
import com.chipmullins.tablewhere.ui.SpinSource
import com.chipmullins.tablewhere.ui.theme.Appearance
import com.chipmullins.tablewhere.ui.theme.TablewhereTheme

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.auto(0x00000000, 0x00000000))
        handle(intent)
        setContent {
            val appearance by Prefs.get(this).appearance.state.collectAsState()
            TablewhereTheme(Appearance.fromId(appearance)) { RootScreen(model) }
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
