package com.chipmullins.tablewhere.ui.group

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.GroupMember
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.PotluckBoard
import com.chipmullins.tablewhere.core.PotluckItem
import com.chipmullins.tablewhere.group.PotluckService
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.PersonDot
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.PlaceLinks
import java.time.Instant

/**
 * "Bring something else" (PotluckExtraSheet.swift): type it or pick a home
 * meal; warns when someone's already bringing the same thing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PotluckExtraSheet(board: PotluckBoard, asHost: Boolean, open: Boolean, recipes: List<String>, onDismiss: () -> Unit,
                      canBring: Boolean = true, canSuggest: Boolean = false, onSuggest: (String, String) -> Unit = { _, _ -> },
                      onAdd: (String) -> Unit) {
    val p = T
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var suggestingPicked by remember { mutableStateOf(false) }
    // Guests (1.4): bring it yourself (when extras are on), or suggest it for the organizers to add.
    val suggesting = canSuggest && (suggestingPicked || !canBring)
    val clean = PotluckItem.cleanName(name)
    val dup = board.duplicate(clean)
    fun submit() {
        if (clean.isEmpty()) return
        if (suggesting) onSuggest(clean, note) else onAdd(clean)
    }
    Sheet(if (canSuggest) "Add to the potluck" else if (open) "What are you bringing?" else "Bring something else", onDismiss) {
        if (canSuggest && canBring) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("I’ll bring it", !suggestingPicked) { suggestingPicked = false }
            Chip("Suggest it for someone else", suggestingPicked) { suggestingPicked = true }
        }
        SleekField(name, { name = it.take(PotluckItem.MAX_NAME_LENGTH) }, if (suggesting) "Like “Bag of ice”" else "Like “Deviled eggs”", icon = null,
            onDone = { submit() })
        if (suggesting) SleekField(note, { note = it.take(PotluckItem.MAX_REASON_LENGTH) }, "Why it’s needed (optional)", icon = null)
        dup?.let { d ->
            Text(d.claimedBy?.let { "$it is already bringing ${d.name}. Add it anyway, or pick something else?" }
                ?: "${d.name} is already on the list. You can claim it instead.",
                style = body(14, FontWeight.Medium), color = p.accentText,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.accentSoft).padding(14.dp))
        }
        if (recipes.isNotEmpty() && !suggesting) {
            SectionLabel("From your home meals")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recipes.take(12).forEach { r -> Chip(r, PotluckItem.cleanName(r) == clean) { name = r } }
            }
        }
        SleekButton(if (suggesting) "Send to the organizers" else if (asHost || open) "Add it · I’m bringing it" else "Add as an extra",
            kind = SleekKind.SAFFRON, height = 56.dp, enabled = clean.isNotEmpty()) { submit() }
        Text(if (suggesting) "The organizers decide whether it goes on the list. You’ll get a notification either way."
            else if (asHost) "It shows under who’s bringing what. If plans change, it comes off instead of going on the list for someone else."
            else "Everyone in the potluck sees what you’re bringing. You can change it later.", style = body(13), color = p.muted)
    }
}

/**
 * Who's coming (PotluckPeopleSheet.swift): hosts and planners first, then
 * guests, with what each is bringing. The creator chooses planners; any host
 * can fold someone who joined twice into the right person.
 */
@Composable
fun PotluckPeopleSheet(s: GroupSession, members: List<GroupMember>, board: PotluckBoard, me: String?, isCreator: Boolean, isHost: Boolean,
                       onDismiss: () -> Unit, onPlanner: (String, Boolean) -> Unit, onMerge: (String, String) -> Unit) {
    val p = T
    var merging by remember { mutableStateOf<GroupMember?>(null) }
    val hosts = members.filter { it.id == s.createdBy } + s.coHosts.mapNotNull { id -> members.firstOrNull { it.id == id } }
    val guests = members.filter { !s.isHost(it.id) }.sortedBy { it.name.lowercase() }
    val canAddPlanner = s.coHosts.size < GroupSession.MAX_CO_HOSTS

    @Composable
    fun row(m: GroupMember) {
        val bringing = board.mine(m.id).map { board.label(it) }
        val isTheCreator = m.id == s.createdBy
        val isPlanner = m.id in s.coHosts
        var menu by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            PersonDot(m.name, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (m.id == me) "${m.name} (you)" else m.name, style = body(16, FontWeight.SemiBold), color = p.text)
                Text(if (bringing.isEmpty()) "Not bringing anything yet" else bringing.joinToString(", "), style = body(13), color = p.muted, maxLines = 2)
            }
            if (isTheCreator) Badge("Organizer", p.saffron, p.onSaffron)
            else if (isPlanner) Badge("Co-organizer", p.accentSoft, p.accentText)
            if ((isCreator || isHost) && !isTheCreator && members.size > 1) Box {
                Box(Modifier.size(36.dp, 44.dp).pressable { menu = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MoreHoriz, "Options for ${m.name}", tint = p.muted)
                }
                DropdownMenu(menu, { menu = false }) {
                    if (isCreator) {
                        if (isPlanner) DropdownMenuItem({ Text("Remove as co-organizer") }, { menu = false; onPlanner(m.id, false) })
                        else DropdownMenuItem({ Text("Make co-organizer") }, { menu = false; onPlanner(m.id, true) }, enabled = canAddPlanner)
                    }
                    DropdownMenuItem({ Text("Same person as…") }, { menu = false; merging = m })
                }
            }
        }
    }

    Sheet("Who’s coming", onDismiss) {
        SectionLabel(if (s.coHosts.isEmpty()) "Organizer" else "Organizer & co-organizers · ${s.coHosts.size} of ${GroupSession.MAX_CO_HOSTS}")
        hosts.forEach { row(it) }
        SectionLabel("Guests · ${guests.size}")
        if (guests.isEmpty()) Text("Nobody else yet. Send the invite from the potluck.", style = body(14), color = p.muted)
        guests.forEach { row(it) }
        Text(if (isCreator) "Make up to ${GroupSession.MAX_CO_HOSTS} people co-organizers (tap ⋯ next to their name). Co-organizers can add to what’s needed, mark things not needed, change anyone’s dish, and edit the time, address, and note. Only you can end the potluck or choose co-organizers."
            else "The organizer and co-organizers can change the list and the details.", style = body(13), color = p.muted)
    }

    merging?.let { dup ->
        Sheet("${dup.name} is the same person as…", { merging = null }) {
            Text("For someone who joined twice, like on their phone and their laptop. What they’re bringing moves over, and the extra name comes off the list.",
                style = body(14), color = p.muted)
            members.filter { it.id != dup.id }.forEach { keep ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).pressable { merging = null; onMerge(dup.id, keep.id) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PersonDot(keep.name, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(keep.name, style = body(16, FontWeight.SemiBold), color = p.text)
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, fill: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color) {
    Text(text, style = body(12, FontWeight.Bold), color = ink,
        modifier = Modifier.clip(CircleShape).background(fill).padding(horizontal = 10.dp, vertical = 5.dp))
}

/** Hosts: the date and time, the address, the note, and whether guests can add their own. */
@Composable
fun PotluckDetailsSheet(s: GroupSession, onDismiss: () -> Unit, onSave: (Instant, String, String, Boolean) -> Unit) {
    val p = T
    var meet by remember { mutableStateOf(s.meetTime ?: Instant.now().plusSeconds(7 * 86_400)) }
    var address by remember { mutableStateOf(s.address ?: "") }
    var note by remember { mutableStateOf(s.note ?: "") }
    var extras by remember { mutableStateOf(s.takesExtras) }
    var pickingTime by remember { mutableStateOf(false) }
    Sheet("Edit details", onDismiss) {
        SectionLabel("When")
        SleekRow(Icons.Rounded.Event, MeetTimes.label(meet), subtitle = "Change the date & time") { pickingTime = true }
        SectionLabel("Where")
        SleekField(address, { address = it.take(GroupSession.MAX_ADDRESS_LENGTH) }, "Address", icon = null)
        SectionLabel("Note for the group")
        SleekField(note, { note = it.take(GroupSession.MAX_NOTE_LENGTH) }, "Optional, like “Bring a container for leftovers”", icon = null, singleLine = false)
        ToggleRow("Guests can add their own", extras, "Like “I’m bringing deviled eggs”. Extras show up apart from your list.") { extras = it }
        Text("Everyone hears when the time or address changes.", style = body(13), color = p.muted)
        SleekButton("Save", kind = SleekKind.SAFFRON, height = 56.dp) { onSave(meet, address, note, extras) }
    }
    if (pickingTime) MeetTimePicker(meet, { t -> if (t != null) meet = t }, { pickingTime = false }, allowClear = false)
}

/**
 * "Open on your computer": your personal link, so the laptop is you too (not
 * a second you on the list). Fetched from the personalLink function.
 */
@Composable
fun PersonalLinkSheet(sessionId: String, title: String, onDismiss: () -> Unit) {
    val p = T
    val context = LocalContext.current
    var link by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(sessionId) {
        runCatching { PotluckService.personalLink(sessionId) }.onSuccess { link = it }.onFailure {
            android.util.Log.w("TablewhereGroup", "personal link failed", it); failed = true
        }
    }
    Sheet("Open on your computer", onDismiss) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Laptop, null, tint = p.accentText, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text("Open this on your laptop and you’re signed in as you. What you claim shows up in both places.",
                style = body(15), color = p.text)
        }
        val url = link
        when {
            failed -> Text("Couldn’t get your link. Check your connection and try again.", style = body(14), color = p.danger)
            url == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = p.accentText, strokeWidth = 2.dp)
                Text("  Getting your link…", style = body(14), color = p.muted)
            }
            else -> {
                SleekButton("Send it to yourself", kind = SleekKind.SAFFRON, height = 54.dp) {
                    PlaceLinks.share(context, "My link for $title (open on my computer): $url")
                }
                SleekButton(if (copied) "Copied" else "Copy link", kind = SleekKind.PLAIN, height = 50.dp) {
                    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clip.setPrimaryClip(ClipData.newPlainText("Tablewhere link", url))
                    copied = true
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = p.muted, modifier = Modifier.size(14.dp))
            Text("  This link is you. Don’t share it with others.", style = body(13), color = p.muted)
        }
    }
}
