package com.chipmullins.tablewhere.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.RestaurantMenu
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.maps.MapKitMap
import com.chipmullins.tablewhere.maps.MapPin
import com.chipmullins.tablewhere.maps.MapRegion
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.IconAction
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.lists.CustomPlaceForm
import com.chipmullins.tablewhere.ui.theme.DialogSystemBars
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.util.PlaceLinks
import com.chipmullins.tablewhere.util.VisitFollowUp

/**
 * Restaurant detail (PlaceDetailView.swift): a map hero, icon actions (Call,
 * Favorite, Try later, Blacklist/Edit, Share), one primary "Let's go ·
 * directions", Apple's place card (hours, photos, reviews), menu, Leave out
 * of spins, and your note.
 */
@Composable
fun PlaceDetailScreen(model: AppViewModel, nav: Navigator, place: Place) =
    PlaceDetail(model, place, onBack = { nav.pop() })

/** Opened from a group's place picker: the button that picks this place, in place of directions. */
data class DetailPick(
    val title: String,
    val blockedReason: String? = null,
    val enabled: Boolean = true,
    val onPick: () -> Unit,
)

/**
 * A group picker's restaurant: the same screen, full window over the picker,
 * with the pick button. Back closes it.
 */
@Composable
fun PlaceDetailDialog(model: AppViewModel, place: Place, pick: DetailPick, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        PlaceDetail(model, place, onBack = onClose, pick = pick)
    }
}

@Composable
fun PlaceDetail(model: AppViewModel, place: Place, onBack: () -> Unit, pick: DetailPick? = null) {
    val p = T
    val context = LocalContext.current
    val saved by model.saved.collectAsState()
    val record = saved.firstOrNull { it.placeId == place.id }
    val onList = record?.list
    val hasAddress = record == null || !record.isCustom || record.hasExactLocation
    var blacklistChoice by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var appleCard by rememberSaveable { mutableStateOf(false) }
    // Your own places aren't in Apple Maps.
    val hasAppleCard = hasAddress && record?.isCustom != true && !place.id.startsWith("custom|")
    var note by rememberSaveable(record?.note) { mutableStateOf(record?.note ?: "") }
    val distance = if (place.distanceMeters > 0) place.distanceLabel else String.format(java.util.Locale.US, "%.1f mi", model.distanceMiles(place))

    LaunchedEffect(note) {
        if (record != null && note != record.note) { kotlinx.coroutines.delay(600); model.actions.setNote(place.id, note) }
    }

    Column(Modifier.fillMaxSize().background(p.night).imePadding().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(300.dp)) {
            if (hasAddress) MapKitMap(Modifier.fillMaxSize(), MapRegion(place.latitude, place.longitude, 0.8),
                listOf(MapPin(place.id, place.name, place.latitude, place.longitude)), interactive = false)
            else Box(Modifier.fillMaxSize().background(p.accentSoft), contentAlignment = Alignment.Center) {
                Text("No address yet. Tap Edit to add one for directions.", style = body(14), color = p.muted, modifier = Modifier.padding(32.dp))
            }
            RoundIconButton("Back", Icons.AutoMirrored.Rounded.ArrowBack, Modifier.statusBarsPadding().padding(12.dp), background = p.floating, bordered = false) { onBack() }
        }
        Column(
            Modifier.fillMaxWidth().offset(y = (-28).dp).clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet))
                .background(p.night).padding(horizontal = 24.dp).padding(top = 24.dp, bottom = TabBarClearance + 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(place.name, style = display(30, (-0.6).sp), color = p.text)
                Text(buildString {
                    append(place.category)
                    if (hasAddress) append(" · $distance")
                    if (record?.isCustom == true) append(" · added by you")
                }, style = body(15), color = p.muted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconAction("Call", Icons.Rounded.Phone, enabled = place.phoneNumber != null) { PlaceLinks.call(context, place) }
                IconAction("Favorite", if (onList == SavedList.FAVORITES) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    isOn = onList == SavedList.FAVORITES) { model.actions.toggle(place, SavedList.FAVORITES) }
                IconAction("Try later", if (onList == SavedList.INTERESTED) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    isOn = onList == SavedList.INTERESTED) { model.actions.toggle(place, SavedList.INTERESTED) }
                if (record?.isCustom == true) IconAction("Edit", Icons.Rounded.Edit) { editing = true }
                else IconAction("Blacklist", Icons.Rounded.Block) { blacklistChoice = true }
                IconAction("Share", Icons.Rounded.Share, enabled = hasAddress) {
                    com.chipmullins.tablewhere.util.ShareCard.start(context, place, com.chipmullins.tablewhere.util.ShareCard.Kind.Place)
                }
            }
            if (pick != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SleekButton(pick.title, enabled = pick.enabled && pick.blockedReason == null) { pick.onPick(); onBack() }
                pick.blockedReason?.let { Text(it, style = body(13), color = p.muted) }
            }
            else if (hasAddress) SleekButton("Let’s go · directions", icon = Icons.Rounded.Navigation) {
                PlaceLinks.directions(context, place); VisitFollowUp.record(context, place)
            }
            if (hasAppleCard) SleekRow(Icons.Rounded.Schedule, "Hours, photos & reviews", subtitle = "From Apple Maps") { appleCard = true }
            // With Apple's card showing hours, the website is just the menu.
            place.websiteUrl?.let { url -> SleekRow(Icons.Rounded.RestaurantMenu, if (hasAppleCard) "View menu" else "View menu & hours",
                subtitle = android.net.Uri.parse(url).host) { PlaceLinks.open(context, url) } }
            if (GroupService.isConfigured && hasAddress && pick == null) SleekRow(Icons.Rounded.Group, "Make it a group plan", subtitle = "Send the link, pick a time") {
                onBack(); model.startPlan(place)
            }
            place.address?.let { addr ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel("Address")
                    SelectionContainer { Text(addr, style = body(15), color = p.text) }
                }
            }
            if (record != null) {
                ToggleRow("Leave out of spins", record.skipInSpins, "Stays in your ${record.list.title}, but the wheel skips it.") {
                    model.actions.setSkippedInSpins(place.id, it)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Your note")
                    SleekField(note, { note = it.take(300) }, "Like “get the spicy miso” or “cash only”", icon = null, singleLine = false)
                }
            }
        }
    }

    if (blacklistChoice) Sheet("Blacklist", { blacklistChoice = false }) {
        Text("It won’t come up in Discover or spins. You can undo.", style = body(14), color = p.muted)
        SleekButton("Just ${place.name}") { model.actions.block(place); blacklistChoice = false; onBack() }
        if (place.category !in setOf("Restaurant", "Your pick", "Home"))
            SleekButton("All ${place.category} places", kind = SleekKind.PLAIN) { model.actions.blockCategory(place.category); blacklistChoice = false; onBack() }
        SleekButton("Cancel", kind = SleekKind.PLAIN, height = 48.dp) { blacklistChoice = false }
    }
    if (editing && record != null) CustomPlaceForm(model, record.list, record) { editing = false }
    if (appleCard) ApplePlaceCard(place) { appleCard = false }
}
