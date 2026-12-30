package com.chipmullins.tablewhere.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.OrderStage
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.PlanSpotlight
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.common.Hint
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.group.CreateDefaults
import com.chipmullins.tablewhere.ui.group.SetupMode
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.util.PlaceLinks

/** What Discover's plan card shows: the plan, whether you've voted, and how many others are coming up. */
data class PlanSpot(val session: GroupSession, val others: Int, val hasVoted: Boolean)

/** Loads your newest recent plans and picks the one to show (`PlanSpotlight`). */
suspend fun loadPlanSpot(model: AppViewModel): PlanSpot? {
    if (!GroupService.isConfigured) return null
    val sessions = model.prefs.recentSessionIds.take(10).mapNotNull { GroupService.fetchKnownSession(it) }
    val pick = PlanSpotlight.pick(sessions) ?: return null
    val voted = pick.session.mode == GroupMode.VOTE && GroupService.hasVoted(pick.session.id)
    return PlanSpot(pick.session, pick.others, voted)
}

/** #1: the plan that's coming up or waiting on you, at the top of Discover. */
@Composable
fun PlanSpotlightCard(spot: PlanSpot, nav: Navigator) {
    val p = T
    val context = LocalContext.current
    val s = spot.session
    val action = PlanSpotlight.action(s, GroupService.currentUserId ?: "", spot.hasVoted)
    val kind = if (s.isPotluck) "Potluck" else if (s.isOrder) "Group order" else "Your plan"
    val eyebrow = s.meetTime?.let { "$kind · ${MeetTimes.label(it)}" }
        ?: if (s.acceptsChanges()) "$kind · deciding now" else kind
    val detail = s.winner?.name ?: when (s.mode) {
        GroupMode.POTLUCK -> s.trimmedAddress?.let { "At $it" } ?: "See who’s bringing what"
        GroupMode.ORDER -> (s.orderPlace?.name ?: "the order").let { place ->
            when (s.orderStage) {
                OrderStage.COLLECTING -> "${s.order?.orderedCount ?: 0} in · $place"
                OrderStage.PLACED -> "Ordered from $place"
                OrderStage.ARRIVED -> "Food’s here · $place"
            }
        }
        GroupMode.VOTE -> "Voting open · ${plural(s.options.size, "place")}"
        GroupMode.SPIN -> "Waiting on picks · ${plural(s.options.size, "place")} so far"
        else -> plural(s.options.size, "place")
    }
    val button = when (action) {
        PlanSpotlight.Action.VOTE -> "Vote now"
        PlanSpotlight.Action.ADD_PICK -> "Add your pick"
        PlanSpotlight.Action.DIRECTIONS -> "Directions"
        PlanSpotlight.Action.OPEN -> if (s.isPotluck) "Open the list" else if (s.isOrder) "Open the order" else "Open plan"
    }
    val open = { nav.push(Route.Lobby(s.id)) }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button + 2.dp)).background(p.ink).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.fillMaxWidth().pressable(onClick = open), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(eyebrow, style = body(12, FontWeight.Bold), color = p.saffron, modifier = Modifier.weight(1f))
                if (spot.others > 0) Text("+${spot.others} more", style = body(11, FontWeight.Bold), color = p.onInkMuted)
            }
            Text(s.title, style = display(19), color = p.onInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = body(13), color = p.onInkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            button, style = body(14, FontWeight.Bold), color = p.onSaffron, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(p.saffron)
                .pressable {
                    val winner = s.winner
                    if (action == PlanSpotlight.Action.DIRECTIONS && winner != null) PlaceLinks.directions(context, winner.place)
                    else open()
                }
                .padding(vertical = 10.dp),
        )
    }
}

/**
 * #3: "Can't agree on where to eat?" for people who've never made or joined
 * a plan. Closing it, or starting a plan, hides it for good.
 */
@Composable
fun PlanWithFriendsCard(model: AppViewModel, nav: Navigator) {
    val p = T
    var dismissed by remember { mutableStateOf(model.prefs.hintDismissed(Hint.DISCOVER_PLAN.id)) }
    if (dismissed || !GroupService.isConfigured || model.prefs.recentSessionIds.isNotEmpty()) return
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(shape).background(p.surface)
            .border(1.5.dp, p.saffron.copy(alpha = 0.6f), shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Group, null, tint = p.accentText,
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.accentSoft).padding(8.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Can’t agree on where to eat?", style = body(15, FontWeight.Bold), color = p.text)
                Text(Hint.DISCOVER_PLAN.text, style = body(13), color = p.muted)
            }
            Icon(Icons.Rounded.Close, "Close tip", tint = p.muted,
                modifier = Modifier.size(32.dp).pressable { model.prefs.dismissHint(Hint.DISCOVER_PLAN.id); dismissed = true }.padding(8.dp))
        }
        Text(
            "Start a plan", style = body(14, FontWeight.Bold), color = p.onInk, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(p.ink)
                .pressable {
                    model.prefs.dismissHint(Hint.DISCOVER_PLAN.id)
                    dismissed = true
                    CreateDefaults.mode = SetupMode.VOTE
                    nav.push(Route.CreateGroup())
                }
                .padding(vertical = 10.dp),
        )
    }
}
