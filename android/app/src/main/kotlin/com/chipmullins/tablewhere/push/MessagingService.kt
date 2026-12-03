package com.chipmullins.tablewhere.push

import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.group.GroupService
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * FCM: regular group pushes ("Maya voted", "It's decided!"), sent by the same
 * Cloud Functions as iOS to the member doc's fcmToken, and countdown messages
 * (data type "countdown") sent to the device doc's fcmToken.
 */
class MessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        Prefs.get(this).fcmToken.value = token
        scope.launch { GroupService.updatePushToken(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data["type"] == "countdown") {
            Countdown.handle(this, data)
            return
        }
        val sessionId = data["sessionId"]
        val n = message.notification ?: return
        Notifications.show(
            this, (sessionId ?: "group").hashCode() and 0x0FFFFFFF, Notifications.GROUP,
            n.title ?: "Tablewhere", n.body ?: "", sessionId?.let { "tablewhere://group/$it" },
        )
    }
}
