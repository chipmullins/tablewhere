package com.chipmullins.tablewhere.ui.group

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chipmullins.tablewhere.core.BillSplit
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.JoinCode
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.Money
import com.chipmullins.tablewhere.core.OrderEntry
import com.chipmullins.tablewhere.core.OrderStage
import com.chipmullins.tablewhere.core.PayLinks
import com.chipmullins.tablewhere.core.PickupKind
import com.chipmullins.tablewhere.core.Receipt
import com.chipmullins.tablewhere.core.ReceiptLine
import com.chipmullins.tablewhere.core.ReceiptMatcher
import com.chipmullins.tablewhere.core.ReceiptParser
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.group.LiveOrders
import com.chipmullins.tablewhere.group.LiveSession
import com.chipmullins.tablewhere.group.OrderService
import com.chipmullins.tablewhere.group.ReceiptReader
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.AvatarStack
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.PersonDot
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.DialogSystemBars
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.code
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.util.PlaceLinks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/**
 * Order together (OrderView.swift): the organizer picks where from; friends add
 * what they want; the organizer places one order, scans the receipt, and
 * everyone sees what they owe when the food's here. Orders are private: a
 * friend sees only theirs; the organizer sees all.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderScreen(model: AppViewModel, nav: Navigator, state: LiveSession.State, s: GroupSession) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessionId = s.id
    val isOwner = state.isOwner
    val live = remember(sessionId) { LiveOrders(sessionId) }
    val orders by live.orders.collectAsState()
    val loaded by live.loaded.collectAsState()
    val myName by model.prefs.displayName.state.collectAsState()
    val me = GroupService.currentUserId
    val mine = orders.firstOrNull { it.userId == me }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var nameDraft by rememberSaveable { mutableStateOf("") }
    var afterName by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    var showArrived by rememberSaveable { mutableStateOf(false) }
    var arrivedNote by rememberSaveable { mutableStateOf("") }
    var showReceipt by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sessionId, isOwner) { live.start(isOwner) }
    DisposableEffect(sessionId) { onDispose { live.stop() } }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    LaunchedEffect(sessionId, myName) { if (!myName.isNullOrBlank()) runCatching { GroupService.joinIfNeeded(sessionId) } }

    val organizer = state.members.firstOrNull { it.id == s.createdBy }?.name ?: s.createdByName
    val splits = s.order?.covered != true
    val open = s.takesOrders(Instant.ofEpochMilli(now))
    val stage = s.orderStage

    fun act(block: suspend () -> Unit) = scope.launch {
        error = null
        busy = true
        try { block() } catch (e: Exception) {
            android.util.Log.w("TablewhereGroup", "order action failed in $sessionId", e)
            error = GroupService.message(e)
        } finally { busy = false }
    }

    fun withName(block: () -> Unit) { if (myName.isNullOrBlank()) afterName = block else block() }

    fun save() = withName {
        val cents = if (price.isBlank()) null else Money.parse(price)
        if (price.isNotBlank() && cents == null) { error = "Use a price like 12.50"; return@withName }
        act {
            OrderService.saveMine(sessionId, text, cents, note)
            editing = false
            text = ""; price = ""; note = ""
        }
    }

    Box(Modifier.fillMaxSize().background(p.night)) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = TabBarClearance + 110.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton("Back to Group", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }
                Spacer(Modifier.weight(1f))
                Box {
                    RoundIconButton("Order options", Icons.Rounded.MoreVert) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        if (isOwner && stage == OrderStage.PLACED && s.order?.totalCents == null) {
                            DropdownMenuItem({ Text("Back to taking orders") }, { menu = false; confirm = "reopen" })
                        }
                        if (isOwner) DropdownMenuItem({ Text(if (splits) "It’s covered (no split)" else "Split the cost instead") }, {
                            menu = false
                            act { OrderService.setCovered(sessionId, splits) }
                        })
                        if (isOwner) DropdownMenuItem({ Text("End order for everyone", color = p.danger) }, { menu = false; confirm = "end" })
                        else DropdownMenuItem({ Text("Leave", color = p.danger) }, { menu = false; confirm = "leave" })
                    }
                }
            }

            // Header
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Order together")
                    Text(s.title, style = display(32), color = p.text)
                }
                Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("CODE", style = body(10, FontWeight.Bold), color = p.muted)
                    Text(JoinCode.display(s.joinCode), style = code(17), color = p.text)
                }
            }
            Card(padding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.members.isNotEmpty()) {
                        AvatarStack(state.members.map { it.name }, size = 38.dp, ring = p.surface)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${state.members.size} ${if (state.members.size == 1) "person" else "people"} in", style = body(15, FontWeight.SemiBold), color = p.text)
                        Text("Ordered by $organizer", style = body(13), color = p.muted)
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).background(p.surfaceHigh)
                        .pressable { PlaceLinks.share(context, inviteText(s)) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.IosShare, "Invite friends", tint = p.text, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Where from
            s.orderPlace?.let { place ->
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(place.name, style = body(17, FontWeight.SemiBold), color = p.text)
                        Text(listOfNotNull(place.category, s.order?.kind?.label ?: "Pickup", if (splits) null else "It’s covered").joinToString(" · "),
                            style = body(13), color = p.muted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            place.phoneNumber?.let { phone ->
                                Chip("Call", false, icon = Icons.Rounded.Phone) {
                                    PlaceLinks.dial(context, phone)
                                }
                            }
                            place.websiteUrl?.let { url -> Chip(if (isOwner) "Order online" else "Menu", false, icon = Icons.Rounded.Language) { PlaceLinks.open(context, url) } }
                            if (s.order?.kind != PickupKind.DELIVERY) Chip("Directions", false, icon = Icons.Rounded.Navigation) { PlaceLinks.directions(context, place.place) }
                        }
                    }
                }
            }

            StageCard(s, if (isOwner && loaded) orders.size else (s.order?.orderedCount ?: 0), now)

            if (myName.isNullOrBlank() && afterName != null) Card {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Your name, so $organizer knows whose order it is", style = body(15, FontWeight.Bold), color = p.text)
                    SleekField(nameDraft, { nameDraft = it.take(30) }, "Your name", icon = null)
                    SleekButton("Continue", height = 48.dp, enabled = nameDraft.isNotBlank()) {
                        model.prefs.displayName.value = nameDraft.trim()
                        val next = afterName
                        afterName = null
                        next?.invoke()
                    }
                }
            }

            error?.let { Text(it, style = body(14), color = p.danger) }

            if (isOwner) {
                if (stage != OrderStage.COLLECTING && splits) TotalsCard(s, orders) { showReceipt = true }
                OrdersList(s, orders, loaded, me, onCopy = {
                    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clip.setPrimaryClip(ClipData.newPlainText("Orders", listText(s, orders)))
                }) { order -> act { OrderService.markPaid(sessionId, order.userId, !order.paid) } }
                if (open) {
                    val ordered = orders.map { it.userId }.toSet()
                    val waiting = state.members.filter { it.id != s.createdBy && it.id !in ordered }
                    if (waiting.isNotEmpty()) Card(padding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AvatarStack(waiting.map { it.name }, size = 32.dp, ring = p.surface)
                            Spacer(Modifier.width(12.dp))
                            Text("Still deciding: ${joinNames(waiting.take(4).map { it.name })}", Modifier.weight(1f),
                                style = body(14), color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton({ PlaceLinks.share(context, nudgeText(s, waiting.map { it.name })) }) { Text("Nudge", color = p.accentText) }
                        }
                    }
                }
            } else if (splits && mine != null && mine.shareCents != null && s.order?.totalCents != null) {
                OweCard(s, mine, organizer) { act { OrderService.markPaid(sessionId, mine.userId, !mine.paid) } }
            }

            // Your order
            if (mine != null && !editing) {
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("Your order", Modifier.weight(1f))
                            if (open) TextButton({
                                text = mine.text
                                price = mine.priceCents?.let { "%.2f".format(it / 100.0) } ?: ""
                                note = mine.note ?: ""
                                editing = true
                            }) { Text("Change", color = p.accentText) }
                        }
                        Text(mine.text, style = body(16), color = p.text)
                        val sub = listOfNotNull(mine.note, mine.priceCents?.let { "About ${Money.format(it)}" }).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, style = body(13), color = p.muted)
                        mine.lines.forEach { line ->
                            Row { Text((if (line.isModifier) "+ " else "") + line.text, Modifier.weight(1f), style = body(13), color = p.muted)
                                Text(Money.format(line.cents), style = body(13), color = p.muted) }
                        }
                        if (open) TextButton({ confirm = "remove" }) { Text("Take my order back", color = p.danger) }
                        else if (stage == OrderStage.COLLECTING) Text("Orders are closed. $organizer is placing it.", style = body(13), color = p.muted)
                    }
                }
            } else if (open) {
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionLabel(if (mine != null) "Change your order" else if (isOwner) "Your own order" else "What do you want?")
                        OutlinedTextField(text, { text = it.take(OrderEntry.MAX_TEXT) }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
                            placeholder = { Text("Chicken burrito bowl, no beans, extra guac") })
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(price, { price = it.take(9) }, Modifier.weight(1f), singleLine = true,
                                placeholder = { Text("$ Price") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                isError = price.isNotBlank() && Money.parse(price) == null)
                            OutlinedTextField(note, { note = it.take(OrderEntry.MAX_NOTE) }, Modifier.weight(1f), singleLine = true,
                                placeholder = { Text("Note") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (editing) SleekButton("Cancel", Modifier.weight(1f), kind = SleekKind.PLAIN, height = 48.dp) { editing = false }
                            SleekButton(if (busy) "Saving…" else if (mine != null) "Save" else "Add my order", Modifier.weight(1f),
                                kind = SleekKind.SAFFRON, height = 48.dp,
                                enabled = !busy && text.isNotBlank() && (price.isBlank() || Money.parse(price) != null)) { save() }
                        }
                        Text(if (isOwner) "Only you see everyone’s orders." else "Only you and $organizer see your order.",
                            style = body(12), color = p.muted)
                    }
                }
            } else if (!isOwner && loaded) {
                Card { Text(if (stage == OrderStage.COLLECTING) "Orders are closed. Ask $organizer if it’s not too late."
                    else "You didn’t add an order this time.", style = body(14), color = p.muted) }
            }

            s.trimmedNote?.let { n ->
                Card { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Note from $organizer"); Text(n, style = body(15), color = p.text) } }
            }
        }

        // Organizer's next step
        if (isOwner && !WindowInsets.isImeVisible) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(p.night)
            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).padding(bottom = TabBarClearance - 20.dp)) {
            when (stage) {
                OrderStage.COLLECTING -> SleekButton(if (orders.isEmpty()) "Place the order anyway" else "I placed the order",
                    kind = SleekKind.SAFFRON, height = 56.dp, icon = Icons.Rounded.Verified, enabled = !busy) { confirm = "place" }
                OrderStage.PLACED -> if (!splits) SleekButton("Food’s here", kind = SleekKind.SAFFRON, height = 56.dp,
                    icon = Icons.Rounded.Notifications) { showArrived = true }
                else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val scanned = s.order?.totalCents != null
                    SleekButton(if (scanned) "Receipt" else "Scan receipt", Modifier.weight(1f),
                        kind = if (scanned) SleekKind.PLAIN else SleekKind.SAFFRON, height = 56.dp, icon = Icons.Rounded.ReceiptLong,
                        enabled = orders.isNotEmpty()) { showReceipt = true }
                    SleekButton("Food’s here", Modifier.weight(1f), kind = if (scanned) SleekKind.SAFFRON else SleekKind.PLAIN,
                        height = 56.dp, icon = Icons.Rounded.Notifications) { showArrived = true }
                }
                // Prices can still go in after the food's here.
                OrderStage.ARRIVED -> if (splits && s.order?.totalCents == null && orders.isNotEmpty())
                    SleekButton("Add prices from the receipt", kind = SleekKind.SAFFRON, height = 56.dp, icon = Icons.Rounded.ReceiptLong) { showReceipt = true }
            }
        }
    }

    confirm?.let { what ->
        val (title, message, button) = when (what) {
            "place" -> Triple("Placed the order?", "Nobody can add or change an order after this. Everyone who ordered hears it’s placed.", "Yes, I placed it")
            "reopen" -> Triple("Take orders again?", "Friends can add and change orders until you place it.", "Take orders again")
            "end" -> Triple("End this order?", "Everyone’s orders and shares are deleted. This can’t be undone.", "End for everyone")
            "leave" -> Triple("Leave this order?", "If it’s still taking orders, yours comes off. You can rejoin with the code.", "Leave")
            else -> Triple("Take your order back?", "You can add it again while it’s taking orders.", "Take it back")
        }
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = p.surface,
            title = { Text(title) }, text = { Text(message) },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
            confirmButton = { TextButton({
                confirm = null
                act {
                    when (what) {
                        "place" -> OrderService.place(sessionId)
                        "reopen" -> OrderService.reopen(sessionId)
                        "end" -> { live.stop(); GroupService.endSession(s); nav.pop() }
                        "leave" -> { GroupService.leaveSession(sessionId); nav.pop() }
                        else -> OrderService.removeMine(sessionId)
                    }
                }
            }) { Text(button, color = if (what in setOf("end", "leave", "remove")) p.danger else p.accentText) } })
    }

    if (showArrived) AlertDialog(onDismissRequest = { showArrived = false }, containerColor = p.surface,
        title = { Text("Food’s here?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(when {
                !splits -> "Everyone who ordered gets a notification."
                s.order?.totalCents == null -> "Everyone who ordered gets a notification. You can add prices from the receipt after, and they’ll see what they owe."
                else -> "Everyone who ordered gets a notification with what they owe."
            }, style = body(14), color = p.muted)
            OutlinedTextField(arrivedNote, { arrivedNote = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Where? (Front desk, kitchen…)") })
        } },
        dismissButton = { TextButton({ showArrived = false }) { Text("Cancel") } },
        confirmButton = { TextButton({
            showArrived = false
            val n = arrivedNote
            act { OrderService.foodIsHere(sessionId, n); arrivedNote = "" }
        }) { Text("Tell everyone", color = p.accentText) } })

    if (showReceipt) ReceiptDialog(s, orders, organizer, onDismiss = { showReceipt = false }) { receipt, owners, even, people ->
        act {
            OrderService.sendTotals(sessionId, receipt, owners, even, people, orders.map { it.userId }.toSet())
            showReceipt = false
        }
    }
}

private fun inviteText(s: GroupSession): String {
    val place = s.orderPlace?.name ?: "the restaurant"
    return "Ordering from $place! Add what you want here, or in Tablewhere with code ${JoinCode.display(s.joinCode)}.\n${GroupService.link(s.id)}"
}

private fun nudgeText(s: GroupSession, names: List<String>): String {
    var text = "${joinNames(names)}: add what you want from ${s.orderPlace?.name ?: "the restaurant"}"
    s.closesAt?.let { text += " by ${MeetTimes.label(it)}" }
    return "$text!\n${GroupService.link(s.id)}"
}

internal fun listText(s: GroupSession, orders: List<OrderEntry>): String = buildString {
    append("${s.orderPlace?.name ?: s.title} · ${orders.size} order${if (orders.size == 1) "" else "s"}")
    orders.forEach { o -> append("\n• ${o.name}: ${o.text}"); o.note?.let { append(" ($it)") } }
}

@Composable
private fun StageCard(s: GroupSession, count: Int, now: Long) {
    val p = T
    val stage = s.orderStage
    val line = when (stage) {
        OrderStage.COLLECTING -> {
            val orders = "$count order${if (count == 1) "" else "s"} in"
            val closes = s.closesAt
            if (closes == null) orders else {
                val mins = (closes.toEpochMilli() - now) / 60_000
                when {
                    mins <= 0 -> "$orders · orders closed"
                    mins < 60 -> "$orders · closes in $mins min"
                    else -> "$orders · closes ${MeetTimes.label(closes)}"
                }
            }
        }
        OrderStage.PLACED -> if (s.order?.kind == PickupKind.DELIVERY) "Ordered · on its way" else "Ordered · getting it soon"
        OrderStage.ARRIVED -> s.order?.arrivedNote?.let { "Food’s here · $it" } ?: "Food’s here!"
    }
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("Ordering" to OrderStage.COLLECTING, "Placed" to OrderStage.PLACED, "Here" to OrderStage.ARRIVED).forEachIndexed { i, (label, st) ->
                    val done = stage.ordinal > st.ordinal || stage == OrderStage.ARRIVED
                    val current = stage == st
                    if (i > 0) Box(Modifier.weight(1f).height(3.dp).clip(CircleShape)
                        .background(if (stage.ordinal >= st.ordinal) p.saffron else p.track))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (done || current) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                            tint = if (done || current) p.saffron else p.muted.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                        Text(label, style = body(11, FontWeight.SemiBold), color = if (done || current) p.text else p.muted)
                    }
                }
            }
            Text(line, style = body(15, FontWeight.SemiBold), color = p.text)
        }
    }
}

@Composable
private fun OrdersList(s: GroupSession, orders: List<OrderEntry>, loaded: Boolean, me: String?, onCopy: () -> Unit,
                       onPaid: (OrderEntry) -> Unit) {
    val p = T
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(2000); copied = false } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(if (orders.isEmpty()) "Orders" else "Orders (${orders.size})", Modifier.weight(1f))
            if (orders.isNotEmpty()) TextButton({ onCopy(); copied = true }) {
                Icon(Icons.Rounded.ContentCopy, null, tint = p.accentText, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (copied) "Copied" else "Copy list", color = p.accentText)
            }
        }
        if (orders.isEmpty()) Card {
            Text(if (loaded) "No orders yet. Send the link so friends can add theirs." else "Loading…", style = body(14), color = p.muted)
        } else Card(padding = PaddingValues(0.dp)) {
            Column {
                orders.forEachIndexed { i, o ->
                    if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 60.dp).height(1.dp).background(p.hairline))
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                        PersonDot(o.name, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row {
                                Text(if (o.userId == me) "${o.name} (you)" else o.name, Modifier.weight(1f), style = body(15, FontWeight.SemiBold), color = p.text)
                                val amount = if (s.order?.totalCents != null) o.shareCents?.let { Money.format(it) } else o.priceCents?.let { "~" + Money.format(it) }
                                amount?.let { Text(it, style = body(14, FontWeight.SemiBold), color = p.text) }
                            }
                            Text(o.text, style = body(14), color = p.text)
                            o.note?.let { Text(it, style = body(13), color = p.muted) }
                            if (s.order?.totalCents != null && s.order?.covered != true && o.userId != s.createdBy) {
                                Row(Modifier.heightIn(min = 32.dp).pressable { onPaid(o) }, verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (o.paid) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                                        tint = if (o.paid) p.open else p.accentText, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (o.paid) "Paid" else "Mark paid", style = body(13, FontWeight.SemiBold), color = if (o.paid) p.open else p.accentText)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TotalsCard(s: GroupSession, orders: List<OrderEntry>, onReceipt: () -> Unit) {
    val p = T
    val total = s.order?.totalCents ?: return
    val owed = orders.filter { it.userId != s.createdBy }
    val paid = owed.count { it.paid }
    val outstanding = owed.filter { !it.paid }.sumOf { it.shareCents ?: 0L }
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Receipt")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Money.format(total), style = display(28), color = p.text)
                Spacer(Modifier.width(8.dp))
                Text(if (s.order?.splitEvenly == true) "tax & tip split evenly" else "tax & tip by order size", style = body(13), color = p.muted)
            }
            Text(when {
                owed.isEmpty() -> "Nobody else ordered."
                paid == owed.size -> "Everyone’s paid you back."
                else -> "$paid of ${owed.size} paid · ${Money.format(outstanding)} still to come"
            }, style = body(14, FontWeight.SemiBold), color = if (owed.isNotEmpty() && paid == owed.size) p.open else p.text)
            TextButton(onReceipt, contentPadding = PaddingValues(0.dp)) { Text("Rescan or change the receipt", color = p.accentText) }
        }
    }
}

@Composable
private fun OweCard(s: GroupSession, order: OrderEntry, organizer: String, onPaid: () -> Unit) {
    val p = T
    val context = LocalContext.current
    val share = order.shareCents ?: 0L
    val note = "${s.orderPlace?.name ?: s.title} (Tablewhere)"
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel(if (order.paid) "Paid" else "You owe $organizer")
            Text(Money.format(share), style = display(40), color = if (order.paid) p.muted else p.text,
                textDecoration = if (order.paid) TextDecoration.LineThrough else null)
            if (!order.paid && share > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                s.order?.venmo?.let { h -> SleekButton("Venmo", Modifier.weight(1f), kind = SleekKind.SAFFRON, height = 46.dp) {
                    PlaceLinks.open(context, PayLinks.venmo(h, share, note)) } }
                s.order?.cashApp?.let { h -> SleekButton("Cash App", Modifier.weight(1f), kind = SleekKind.SAFFRON, height = 46.dp) {
                    PlaceLinks.open(context, PayLinks.cashApp(h, share)) } }
            }
            if (share > 0) Row(Modifier.heightIn(min = 40.dp).pressable(onClick = onPaid), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (order.paid) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                    tint = if (order.paid) p.open else p.accentText, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (order.paid) "I paid · undo" else "I paid", style = body(15, FontWeight.SemiBold), color = if (order.paid) p.open else p.accentText)
            } else Text("Nothing to pay back.", style = body(14), color = p.muted)
        }
    }
}

private val ReceiptSaver: Saver<Receipt?, String> = Saver(
    save = { r ->
        r?.let {
            JSONObject().put("tax", it.tax).put("fees", it.fees).put("tip", it.tip).put("discount", it.discount)
                .putOpt("subtotal", it.subtotal).putOpt("total", it.total)
                .put("lines", JSONArray(it.lines.map { l ->
                    JSONObject().put("text", l.text).put("cents", l.cents).put("quantity", l.quantity).put("isModifier", l.isModifier)
                })).toString()
        }
    },
    restore = { s ->
        runCatching {
            val o = JSONObject(s)
            fun cents(key: String): Long? = if (o.has(key)) o.getLong(key) else null
            val lines = o.getJSONArray("lines")
            Receipt((0 until lines.length()).map { i ->
                val l = lines.getJSONObject(i)
                ReceiptLine(l.getString("text"), l.getLong("cents"), l.getInt("quantity"), l.getBoolean("isModifier"))
            }, cents("subtotal"), o.getLong("tax"), o.getLong("fees"), o.getLong("tip"), o.getLong("discount"), cents("total"))
        }.getOrNull()
    },
)

/** Who each receipt line belongs to ("" is nobody yet). */
private val OwnersSaver: Saver<SnapshotStateList<String?>, Any> = listSaver(
    save = { list -> list.map { it ?: "" } },
    restore = { saved -> mutableStateListOf<String?>().apply { addAll(saved.map { it.ifEmpty { null } }) } },
)

/** What the receipt editor is changing. */
private sealed interface Edit {
    data class Line(val index: Int) : Edit
    data object NewLine : Edit
    data object Tax : Edit
    data object Fees : Edit
    data object Tip : Edit
    data object Discount : Edit
    data object Total : Edit
}

/**
 * The organizer's receipt (OrderReceiptSheet.swift): take a photo, pick a
 * screenshot, or paste an order email; check what was read; match each line
 * to whoever ordered it; send everyone their share. Nothing is sent until
 * every line is someone's and the numbers add up.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReceiptDialog(s: GroupSession, orders: List<OrderEntry>, organizer: String, onDismiss: () -> Unit,
                          onSend: (Receipt, List<String?>, Boolean, List<String>) -> Unit) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Kept through a rotation, and while the camera is open.
    var receipt by rememberSaveable(stateSaver = ReceiptSaver) { mutableStateOf<Receipt?>(null) }
    val owners = rememberSaveable(saver = OwnersSaver) { mutableStateListOf<String?>() }
    var reading by remember { mutableStateOf(false) }
    var even by rememberSaveable { mutableStateOf(false) }
    var pasting by rememberSaveable { mutableStateOf(false) }
    var pasted by rememberSaveable { mutableStateOf("") }
    var edit by remember { mutableStateOf<Edit?>(null) }
    var editName by remember { mutableStateOf("") }
    var editAmount by remember { mutableStateOf("") }
    var ownerMenu by remember { mutableStateOf<Int?>(null) }
    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    // Already sent: open it as it was, to fix a price or who had what ("Start over" rescans).
    LaunchedEffect(Unit) {
        val saved = s.order?.receipt
        if (receipt == null && s.order?.totalCents != null && saved != null) {
            val (rebuilt, rebuiltOwners) = saved.rebuilt(orders.map { it.userId to it.lines })
            if (rebuilt.lines.isNotEmpty()) {
                receipt = rebuilt
                owners.clear(); owners.addAll(rebuiltOwners)
                even = s.order?.splitEvenly == true
            }
        }
    }

    val people: List<Pair<String, String>> = remember(orders) {
        val list = orders.map { it.userId to if (it.userId == s.createdBy) "${it.name} (you)" else it.name }.toMutableList()
        if (list.none { it.first == s.createdBy }) list += s.createdBy to "$organizer (you)"
        list
    }
    fun nameOf(owner: String?): String = when (owner) {
        null -> "Who?"; BillSplit.EVERYONE -> "Everyone"; else -> people.firstOrNull { it.first == owner }?.second ?: "Someone"
    }

    fun start(parsed: Receipt) {
        receipt = parsed
        owners.clear()
        owners.addAll(ReceiptMatcher.match(parsed.lines, orders.map { it.userId to it.text }))
        reading = false
    }
    fun readText(block: suspend () -> String) {
        reading = true
        scope.launch { start(ReceiptParser.parse(runCatching { block() }.getOrDefault(""))) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = photoUri
        if (ok && uri != null) readText { ReceiptReader.read(context, uri) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) readText { ReceiptReader.read(context, uri) }
    }

    fun assign(index: Int, owner: String) {
        val r = receipt ?: return
        if (index !in owners.indices) return
        owners[index] = owner
        var next = index + 1
        while (next < r.lines.size && r.lines[next].isModifier) { owners[next] = owner; next++ }
    }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        DialogSystemBars()
        Box(Modifier.fillMaxSize().background(p.night)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onDismiss) { Text("Cancel", color = p.text) }
                    Spacer(Modifier.weight(1f))
                    Text("Receipt", style = body(17, FontWeight.Bold), color = p.text)
                    Spacer(Modifier.weight(1f))
                    if (receipt != null) TextButton({ receipt = null }) { Text("Start over", color = p.accentText) } else Spacer(Modifier.width(72.dp))
                }
                val r = receipt
                if (reading) {
                    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = p.saffron)
                        Spacer(Modifier.height(12.dp))
                        Text("Reading the receipt…", style = body(15), color = p.muted)
                    }
                } else if (r == null) {
                    Text("Take a photo and Tablewhere matches each item to whoever ordered it. You check it before anything’s sent.",
                        style = body(15), color = p.muted)
                    SourceRow(Icons.Rounded.CameraAlt, "Take a photo", "Paper receipt or a screen") {
                        val uri = ReceiptReader.newPhotoUri(context)
                        photoUri = uri
                        camera.launch(uri)
                    }
                    SourceRow(Icons.Rounded.Photo, "Choose a screenshot", "From DoorDash, Uber Eats or the restaurant’s app") {
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    SourceRow(Icons.Rounded.ContentPaste, "Paste the order email", "Copy the items and totals, then paste") {
                        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        pasted = clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""
                        pasting = true
                    }
                    SourceRow(Icons.Rounded.Edit, "Type it in", "Start blank and add each line") { start(Receipt()) }
                } else {
                    if (r.lines.isEmpty()) Text("Couldn’t find any items. Add them below, or start over with a clearer photo.", style = body(14), color = p.muted)
                    if (!r.addsUp && r.total != null) Text("These add up to ${Money.format(r.expectedTotal)}, but the receipt says ${Money.format(r.total!!)}. Tap a price to fix it.",
                        style = body(14), color = p.danger)
                    SectionLabel("Items")
                    Card(padding = PaddingValues(0.dp)) {
                        Column {
                            r.lines.forEachIndexed { i, line ->
                                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(p.hairline))
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).padding(start = if (line.isModifier) 14.dp else 0.dp)) {
                                        Text((if (line.isModifier) "+ " else "") + (if (line.quantity > 1) "${line.quantity}× " else "") + line.text,
                                            style = body(15), color = if (line.isModifier) p.muted else p.text)
                                        Text(Money.format(line.cents), Modifier.pressable {
                                            editName = line.text; editAmount = "%.2f".format(line.cents / 100.0); edit = Edit.Line(i)
                                        }, style = body(13), color = p.accentText)
                                    }
                                    Box {
                                        val owner = owners.getOrNull(i)
                                        Box(Modifier.clip(CircleShape).background(if (owner == null) p.saffron else p.surfaceHigh)
                                            .pressable { ownerMenu = i }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                            Text(nameOf(owner), style = body(14, FontWeight.SemiBold), color = if (owner == null) p.onSaffron else p.text, maxLines = 1)
                                        }
                                        DropdownMenu(ownerMenu == i, { ownerMenu = null }) {
                                            people.forEach { (id, name) -> DropdownMenuItem({ Text(name) }, { assign(i, id); ownerMenu = null }) }
                                            DropdownMenuItem({ Text("Split with everyone") }, { assign(i, BillSplit.EVERYONE); ownerMenu = null })
                                        }
                                    }
                                }
                            }
                            TextButton({ editName = ""; editAmount = ""; edit = Edit.NewLine }, Modifier.padding(horizontal = 6.dp)) {
                                Text("+ Add a line", color = p.accentText)
                            }
                        }
                    }
                    val unmatched = owners.count { it == null }
                    Text(if (unmatched == 0) "Every item is matched. Tap a name to change it." else "$unmatched item${if (unmatched == 1) "" else "s"} not matched yet. Tap “Who?” to choose.",
                        style = body(13), color = p.muted)
                    SectionLabel("Extras")
                    Card {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AmountRow("Tax", r.tax) { editAmount = "%.2f".format(r.tax / 100.0); edit = Edit.Tax }
                            AmountRow("Fees", r.fees) { editAmount = "%.2f".format(r.fees / 100.0); edit = Edit.Fees }
                            AmountRow("Tip", r.tip) { editAmount = "%.2f".format(r.tip / 100.0); edit = Edit.Tip }
                            AmountRow("Discount", -r.discount) { editAmount = "%.2f".format(r.discount / 100.0); edit = Edit.Discount }
                            AmountRow("Total", r.total ?: r.expectedTotal, bold = true) {
                                editAmount = "%.2f".format((r.total ?: r.expectedTotal) / 100.0); edit = Edit.Total }
                            Text("Split tax, fees & tip", style = body(13), color = p.muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Chip("By order size", !even) { even = false }
                                Chip("Evenly", even) { even = true }
                            }
                        }
                    }
                    SectionLabel("Everyone’s share")
                    val shares = BillSplit.shares(BillSplit.itemCents(r.lines, owners.toList(), people.map { it.first }), r.extras, even)
                    Card {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            people.forEach { (id, name) ->
                                Row { Text(name, Modifier.weight(1f), style = body(15), color = p.text)
                                    Text(Money.format(shares[id] ?: 0L), style = body(15, FontWeight.SemiBold), color = p.text) }
                            }
                            if (orders.none { it.userId == s.createdBy }) Text("Your share is yours. It isn’t sent to anyone.", style = body(12), color = p.muted)
                        }
                    }
                }
            }

            receipt?.let { r ->
                val unmatched = owners.count { it == null }
                val problem = when {
                    r.lines.isEmpty() -> "Add the items first"
                    unmatched > 0 -> if (unmatched == 1) "1 item still needs a person" else "$unmatched items still need a person"
                    !r.addsUp -> "The items don’t add up to the total"
                    r.expectedTotal < 0 -> "The total can’t be below zero"
                    else -> null
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(p.night).navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(problem ?: "${Money.format(r.expectedTotal)} · everyone who ordered sees their share",
                        style = body(13, FontWeight.SemiBold), color = if (problem == null) p.muted else p.danger, maxLines = 1)
                    SleekButton(if (s.order?.totalCents == null) "Send everyone their share" else "Send the new totals",
                        kind = SleekKind.SAFFRON, height = 54.dp, enabled = problem == null) {
                        onSend(r, owners.toList(), even, people.map { it.first })
                    }
                }
            }
        }
    }

    if (pasting) AlertDialog(onDismissRequest = { pasting = false }, containerColor = p.surface,
        title = { Text("Paste the receipt") },
        text = { OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp), minLines = 6) },
        dismissButton = { TextButton({ pasting = false }) { Text("Cancel") } },
        confirmButton = { TextButton({ pasting = false; val t = pasted; readText { t } }, enabled = pasted.isNotBlank()) { Text("Read it") } })

    edit?.let { e ->
        val withName = e is Edit.Line || e == Edit.NewLine
        AlertDialog(onDismissRequest = { edit = null }, containerColor = p.surface,
            title = { Text(when (e) { is Edit.Line -> "Change this line"; Edit.NewLine -> "Add a line"; Edit.Tax -> "Tax"; Edit.Fees -> "Fees"
                Edit.Tip -> "Tip"; Edit.Discount -> "Discount"; Edit.Total -> "Receipt total" }) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (withName) OutlinedTextField(editName, { editName = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Item") })
                OutlinedTextField(editAmount, { editAmount = it.take(9) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = editAmount.isNotBlank() && Money.parse(editAmount) == null)
                if (e is Edit.Line) TextButton({
                    val r = receipt
                    if (r != null && e.index in r.lines.indices) {
                        receipt = r.copy(lines = r.lines.filterIndexed { i, _ -> i != e.index })
                        owners.removeAt(e.index)
                    }
                    edit = null
                }) { Text("Remove line", color = p.danger) }
            } },
            dismissButton = { TextButton({ edit = null }) { Text("Cancel") } },
            confirmButton = { TextButton({
                val cents = Money.parse(editAmount)
                val r = receipt
                if (cents != null && r != null) {
                    val amount = kotlin.math.abs(cents)
                    val name = editName.trim()
                    receipt = when (e) {
                        is Edit.Line -> if (e.index in r.lines.indices) r.copy(lines = r.lines.mapIndexed { i, l ->
                            if (i == e.index) l.copy(cents = cents, text = name.ifEmpty { l.text }) else l }) else r
                        Edit.NewLine -> { owners.add(null); r.copy(lines = r.lines + ReceiptLine(name.ifEmpty { "Item" }, cents)) }
                        Edit.Tax -> r.copy(tax = amount)
                        Edit.Fees -> r.copy(fees = amount)
                        Edit.Tip -> r.copy(tip = amount)
                        Edit.Discount -> r.copy(discount = amount)
                        Edit.Total -> r.copy(total = amount)
                    }
                    edit = null
                }
            }, enabled = Money.parse(editAmount) != null) { Text("Save") } })
    }
}

@Composable
private fun SourceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, onClick: () -> Unit) {
    val p = T
    Card(Modifier.pressable(onClick = onClick), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(p.accentSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = p.accentText)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = body(16, FontWeight.SemiBold), color = p.text)
                Text(detail, style = body(13), color = p.muted)
            }
        }
    }
}

@Composable
private fun AmountRow(label: String, cents: Long, bold: Boolean = false, onClick: () -> Unit) {
    val p = T
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = body(15, if (bold) FontWeight.Bold else FontWeight.Normal), color = p.text)
        Text(Money.format(cents), Modifier.pressable(onClick = onClick), style = body(15, if (bold) FontWeight.Bold else FontWeight.Normal), color = p.accentText)
    }
}
