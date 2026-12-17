package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.push.LeaveBy
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * "Leave by 6:38 PM · 17 min drive" (LeaveByCard.swift), worked out on this
 * phone from your location with live traffic, plus the "remind me" switch.
 * It also sets the reminder and saves the leave-by time for the countdown.
 */
@Composable
fun LeaveByCard(model: AppViewModel, sessionId: String, winner: GroupOption, meetTime: Instant) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val remind by model.prefs.countdownOn.state.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { g ->
        val ok = g.values.any { it }
        model.location.permissionChanged(!ok)
        if (ok) refresh++
    }
    var plan by remember { mutableStateOf<LeaveBy.Plan?>(null) }
    var failed by remember { mutableStateOf(false) }
    var noLocation by remember { mutableStateOf(false) }

    // Recalculate when the place or time changes (and each time it's opened).
    LaunchedEffect(winner.id, meetTime, refresh) {
        failed = false; noLocation = false
        val from = model.location.current()
        if (from == null) { noLocation = true; failed = true; return@LaunchedEffect }
        val next = LeaveBy.plan(context, from, winner, meetTime)
        if (next == null) { failed = true; return@LaunchedEffect }
        plan = next
        LeaveBy.apply(context, sessionId, winner, meetTime, next)
    }

    val current = plan
    val headline = when {
        current == null -> if (failed) "No drive time yet" else "Working out when to leave…"
        current.isTimeToGo -> if (current.minutesLate > 0) "Leave now (about ${current.minutesLate} min late)" else "Time to leave!"
        else -> "Leave by ${MeetTimes.time(current.leaveAt)}"
    }
    val detail = when {
        current == null && noLocation -> "Allow location to see when to leave."
        current == null && failed -> "Couldn’t find a driving route. Use Directions for the trip."
        current == null -> "Using your location, which stays on this phone."
        else -> "${current.travelMinutes} min drive from where you are, with 5 minutes to park." +
            if (!current.isTimeToGo && remind) " We’ll remind you." else ""
    }

    Card {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(p.saffron), contentAlignment = Alignment.Center) {
                    Icon(if (current?.isTimeToGo == true) Icons.Rounded.DirectionsCar else Icons.Rounded.Schedule, null,
                        tint = p.onSaffron, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(headline, style = display(20), color = p.text)
                    Text(detail, style = body(13), color = p.muted)
                }
                if (current == null && !failed) CircularProgressIndicator(Modifier.size(18.dp), color = p.muted, strokeWidth = 2.dp)
            }
            if (noLocation) Row(Modifier.pressable {
                permission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION))
            }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.MyLocation, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                Text("  Use my location for an exact time", style = body(14, FontWeight.SemiBold), color = p.accentText)
            }
            if (current != null && !current.isTimeToGo) {
                ToggleRow("Remind me when it’s time to leave", remind) { on ->
                    model.prefs.countdownOn.value = on
                    scope.launch {
                        // The server starts the countdown too: tell it.
                        GroupService.saveDeviceEverywhere()
                        LeaveBy.apply(context, sessionId, winner, meetTime, current)
                    }
                }
            }
        }
    }
}
