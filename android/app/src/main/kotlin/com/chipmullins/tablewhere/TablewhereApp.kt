package com.chipmullins.tablewhere

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.group.UsageStats
import com.chipmullins.tablewhere.maps.CuisineTiles
import com.chipmullins.tablewhere.push.Notifications
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TablewhereApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        GroupService.init(this)
        Notifications.createChannels(this)
        CuisineTiles.loadChains(cacheDir, scope)
        if (GroupService.isConfigured) {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                val prefs = Prefs.get(this)
                if (prefs.fcmToken.value != token) {
                    prefs.fcmToken.value = token
                    scope.launch { GroupService.updatePushToken(token) }
                }
            }
        }
        // On foreground: count this device once a day (anonymous).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { UsageStats.recordActiveDevice(this@TablewhereApp) }
        })
    }
}
