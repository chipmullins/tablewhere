package com.chipmullins.tablewhere.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.largeText
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import java.util.Locale

/** A clean place row: initial tile, name, "Mexican · 0.4 mi", optional trailing content. */
@Composable
fun PlaceRow(place: Place, modifier: Modifier = Modifier, subtitle: String? = null, onClick: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    val p = T
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).pressable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InitialTile(place.name, size = 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(place.name, style = body(16, FontWeight.Bold), color = p.text, maxLines = if (largeText) 3 else 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle ?: "${place.category} · ${place.distanceLabel}", style = body(13), color = p.muted, maxLines = if (largeText) 3 else 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** The heart on rows. */
@Composable
fun HeartButton(on: Boolean, name: String, onClick: () -> Unit) {
    val p = T
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Checkbox, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (on) "Unfavorite $name" else "Favorite $name",
            tint = if (on) p.brandOrange else p.muted)
    }
}

/** A friendly empty state with an optional action. */
@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
               primary: Pair<String, () -> Unit>? = null, secondary: Pair<String, () -> Unit>? = null) {
    val p = T
    Column(modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) Box(Modifier.size(64.dp).clip(RoundedCornerShape(Radius.card)).background(p.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.accentText, modifier = Modifier.size(30.dp))
        }
        Text(title, style = display(22), color = p.text, textAlign = TextAlign.Center)
        Text(message, style = body(15), color = p.muted, textAlign = TextAlign.Center)
        if (primary != null) { Spacer(Modifier.height(4.dp)); SleekButton(primary.first, height = 52.dp, onClick = primary.second) }
        if (secondary != null) SleekButton(secondary.first, kind = SleekKind.PLAIN, height = 48.dp, onClick = secondary.second)
    }
}

/** One-time hints (Hints.swift): spinFirst, myWheel, eatIn, discoverMap. */
enum class Hint(val id: String, val text: String) {
    SPIN_FIRST("spinFirst", "Tap Spin and the wheel picks a place nearby. It skips your blacklist and places you’ve had lately."),
    MY_WHEEL("myWheel", "Custom: build your own wheel from any places, or type your own (like “Leftovers”)."),
    EAT_IN("eatIn", "Cooking tonight? Switch to Eat in and spin your home meals."),
    DISCOVER_MAP("discoverMap", "Tap Map to see everything nearby. Tap anywhere on it to search there."),
    GROUP_START("groupStart", "Vote, spin, or just pick and send the plan. Friends join from a link, no app needed (but they should) 😉"),
    /** Discover's "Can't agree on where to eat?" card (PlanWithFriendsCard), for people who've never made or joined a plan. */
    DISCOVER_PLAN("discoverPlan", "Start a plan, send the link, and everyone votes. No app needed to join."),
}

@Composable
fun HintCard(hint: Hint, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { Prefs.get(context) }
    var dismissed by remember { mutableStateOf(prefs.hintDismissed(hint.id)) }
    if (dismissed) return
    val p = T
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).background(p.accentSoft).padding(14.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Lightbulb, null, tint = p.accentText, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(hint.text, style = body(14), color = p.text, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.Close, "Dismiss tip", tint = p.muted, modifier = Modifier.size(20.dp).clickable { prefs.dismissHint(hint.id); dismissed = true })
    }
}

/**
 * Material bottom sheet with the cream background and a title. [full] opens it
 * at full height: use it for sheets whose results load after they open (place
 * pickers, searches). Otherwise the sheet sizes itself to the first, short
 * content and stays there when the list arrives.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String?, onDismiss: () -> Unit, full: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val p = T
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.night, shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet)) {
        Column(Modifier.fillMaxWidth().then(if (full) Modifier.fillMaxHeight() else Modifier).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (title != null) Text(title, style = display(24), color = p.text)
            content()
        }
    }
}

/** A labeled switch row. */
@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    val p = T
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = body(16, FontWeight.SemiBold), color = p.text)
            if (subtitle != null) Text(subtitle, style = body(13), color = p.muted)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = p.saffron, checkedThumbColor = p.onSaffron,
            uncheckedTrackColor = p.track, uncheckedThumbColor = if (p.isDark) p.muted else Color.White, uncheckedBorderColor = Color.Transparent))
    }
}

/** A search / text field in the sleek style. */
@Composable
fun SleekField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
               icon: ImageVector? = Icons.Rounded.Search, singleLine: Boolean = true, onDone: (() -> Unit)? = null) {
    val p = T
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), singleLine = singleLine,
        placeholder = { Text(placeholder, style = body(16), color = p.muted) },
        leadingIcon = if (icon != null) { { Icon(icon, null, tint = p.muted) } } else null,
        trailingIcon = {
            if (value.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = p.muted, modifier = Modifier.clickable { onChange("") })
        },
        textStyle = body(16), shape = RoundedCornerShape(Radius.button),
        keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = p.surface, unfocusedContainerColor = p.surface,
            focusedBorderColor = p.saffron, unfocusedBorderColor = p.hairline, cursorColor = p.accentText, focusedTextColor = p.text, unfocusedTextColor = p.text),
    )
}

/** Radius 0.5–10 mi with presets (RadiusSlider.swift). */
object Radii {
    val presets = listOf(0.5, 1.0, 2.0, 5.0, 10.0)
    fun label(miles: Double): String = if (miles < 1) String.format(Locale.US, "%.1f mi", miles)
        else if (miles % 1.0 == 0.0) "${miles.toInt()} mi" else String.format(Locale.US, "%.1f mi", miles)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RadiusSlider(miles: Double, onChange: (Double) -> Unit) {
    val p = T
    // Slider position 0..1 maps to 0.5..10 mi on a gentle curve so short distances get room.
    fun toPos(m: Double) = ((m - 0.5) / 9.5).coerceIn(0.0, 1.0).let { Math.sqrt(it) }.toFloat()
    fun fromPos(x: Float): Double { val m = 0.5 + 9.5 * x * x; return if (m < 1) Math.round(m * 2) / 2.0 else Math.round(m).toDouble() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("How far", style = body(16, FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f))
            Text(Radii.label(miles), style = body(16, FontWeight.Bold), color = p.accentText)
        }
        Slider(toPos(miles), { onChange(fromPos(it)) }, colors = SliderDefaults.colors(thumbColor = p.saffron, activeTrackColor = p.saffron, inactiveTrackColor = p.segmentTrack))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Radii.presets.forEach { m ->
                com.chipmullins.tablewhere.ui.components.Chip(Radii.label(m), m == miles) { onChange(m) }
            }
        }
    }
}

