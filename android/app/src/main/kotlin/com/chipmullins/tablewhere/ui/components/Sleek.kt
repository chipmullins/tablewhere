package com.chipmullins.tablewhere.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.ui.theme.Outfit
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.ui.theme.nameHash
import com.chipmullins.tablewhere.ui.theme.tileColors

// The sleek layout's building blocks (ported from Shared/UI/Sleek.swift).

enum class SleekKind { INK, SAFFRON, PLAIN }

/** Pressed: shrink a little and dim, like iOS `.pressable`. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.97f else 1f, label = "press")
    return this
        .scale(s)
        .alpha(if (pressed) 0.85f else 1f)
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** The one big action on a screen: ink fill (saffron in dark), or saffron, or plain. 60 dp tall. */
@Composable
fun SleekButton(
    text: String,
    modifier: Modifier = Modifier,
    kind: SleekKind = SleekKind.INK,
    height: Dp = 60.dp,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = T
    val bg = when (kind) { SleekKind.INK -> p.primaryFill; SleekKind.SAFFRON -> p.saffron; SleekKind.PLAIN -> p.surface }
    val fg = when (kind) { SleekKind.INK -> p.onPrimary; SleekKind.SAFFRON -> p.onSaffron; SleekKind.PLAIN -> p.text }
    val shape = RoundedCornerShape(Radius.button + 2.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(bg, shape)
            .then(if (kind == SleekKind.PLAIN) Modifier.border(1.dp, p.hairline, shape) else Modifier)
            .pressable(enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, color = fg, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
            style = if (kind == SleekKind.SAFFRON) display(17) else body(17, FontWeight.Bold),
        )
    }
}

/** A square, icon-only action (Call, Favorite, Try, Blacklist). `isOn` makes it a toggle. */
@Composable
fun IconAction(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    isOn: Boolean? = null,
    tint: Color = T.text,
    size: Dp = 56.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = T
    val on = isOn == true
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(Radius.button)
    val bg by animateColorAsState(if (on) p.saffron else p.surface, label = "iconBg")
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, if (on) Color.Transparent else p.hairline, shape)
            .pressable(enabled) {
                if (isOn != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics {
                contentDescription = label
                if (isOn != null) { stateDescription = if (on) "On" else "Off"; selected = on }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (on) p.onSaffron else tint, modifier = Modifier.size(size * 0.4f))
    }
}

/** A round icon button on a card or over a map (Share, Settings, Close). */
@Composable
fun RoundIconButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    background: Color = T.surface,
    bordered: Boolean = true,
    tint: Color = T.text,
    onClick: () -> Unit,
) {
    val p = T
    Box(modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp).pressable(onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size).clip(CircleShape).background(background, CircleShape)
                .then(if (bordered) Modifier.border(1.dp, p.hairline, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.46f)) }
    }
}

/** True when the phone's text size is turned well up: rows and labels then wrap instead of cutting off. */
val largeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

/** Holds text at [max] times its normal size, for the few spots with no room to grow (the tab bar, the Spin button). */
@Composable
fun CapTextScale(max: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, max)), content = content)
}

/**
 * A pill segmented control: soft track, white thumb (Eat out / Eat in,
 * sources, Lists tabs). Labels shrink a little to fit, like iPhone; at very
 * large text sizes the control scrolls sideways instead.
 */
@Composable
fun <V> SleekSegmented(
    title: String,
    options: List<Pair<String, V>>,
    selection: V,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    onSelect: (V) -> Unit,
) {
    val p = T
    val haptics = LocalHapticFeedback.current
    val scrolls = largeText && options.size > 2
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.segmentTrack)
            .then(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(4.dp)
            .semantics { contentDescription = title },
    ) {
        options.forEach { (label, value) ->
            val on = value == selection
            val thumb by animateColorAsState(if (on) p.segmentThumb else Color.Transparent, label = "thumb")
            Box(
                (if (scrolls) Modifier else Modifier.weight(1f)).heightIn(min = height)
                    .then(if (on) Modifier.shadow(1.5.dp, RoundedCornerShape(12.dp), clip = false) else Modifier)
                    .clip(RoundedCornerShape(12.dp)).background(thumb)
                    .clickable(role = Role.Tab) {
                        if (!on) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(value) }
                    }
                    .semantics { selected = on }
                    .padding(horizontal = if (scrolls) 14.dp else 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                val style = body(14, if (on) FontWeight.Bold else FontWeight.SemiBold).copy(color = if (on) p.text else p.muted)
                if (scrolls) Text(label, style = style, maxLines = 1)
                else BasicText(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.5.sp, maxFontSize = 14.sp, stepSize = 0.5.sp))
            }
        }
    }
}

/** A white pill that floats over a map (location, filters). */
@Composable
fun FloatingPill(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val p = T
    Box(
        modifier.heightIn(min = 48.dp).shadow(9.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.1f))
            .clip(CircleShape).background(p.floating)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) { content() }
}

/** A tappable row card: tinted icon tile, title, subtitle, chevron ("Make it a group plan"). */
@Composable
fun SleekRow(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showsChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val p = T
    val shape = RoundedCornerShape(Radius.button + 2.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.hairline, shape)
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.small)).background(p.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.accentText, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = body(15, FontWeight.Bold), color = p.text)
            if (subtitle != null) Text(subtitle, style = body(13), color = p.muted)
        }
        if (showsChevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = p.muted)
    }
}

/** Small caps label above a section ("THIS WEEK"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = T.muted) {
    Text(text.uppercase(), modifier = modifier, style = body(12, FontWeight.Bold).copy(letterSpacing = 1.4.sp), color = color)
}

/** A big screen title in Outfit, with an optional eyebrow above it. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, eyebrow: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (eyebrow != null) SectionLabel(eyebrow)
        Text(title, style = display(34, (-0.8).sp), color = T.text, modifier = Modifier.semantics { heading() })
    }
}

/** A colored tile with the place's first letter (rows, pins). */
@Composable
fun InitialTile(name: String, modifier: Modifier = Modifier, size: Dp = 52.dp) {
    val (bg, ink) = tileColors(name, T.isDark)
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.31f)).background(bg), contentAlignment = Alignment.Center) {
        Text(initialOf(name), color = ink, style = androidx.compose.ui.text.TextStyle(
            fontFamily = Outfit, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.42f).sp))
    }
}

/** Skips a leading "The" so "The Local Taco" gets an L. */
fun initialOf(name: String): String {
    var words = name.split(" ").filter { it.isNotEmpty() }
    if (words.size > 1 && words.first().lowercase() == "the") words = words.drop(1)
    return words.firstOrNull()?.first()?.uppercase() ?: "?"
}

/** One person's round initial, in a color picked from their name. */
@Composable
fun PersonDot(name: String, modifier: Modifier = Modifier, size: Dp = 34.dp) {
    Box(modifier.size(size).clip(CircleShape).background(personColor(name)), contentAlignment = Alignment.Center) {
        Text(name.split(" ").firstOrNull()?.firstOrNull()?.uppercase() ?: "?", color = Color.White,
            style = androidx.compose.ui.text.TextStyle(fontFamily = Outfit, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.4f).sp))
    }
}

fun personColor(name: String): Color {
    val palette = longArrayOf(0x2E7D4F, 0x4A5BD9, 0xB5521B, 0x8A3FA0, 0x257070, 0xA33A55, 0x5C6470)
    return Color(0xFF000000 or palette[nameHash(name) % palette.size])
}

/** Overlapping round avatars with initials. */
@Composable
fun AvatarStack(names: List<String>, modifier: Modifier = Modifier, size: Dp = 36.dp, ring: Color = T.ink, limit: Int = 4) {
    val p = T
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(-(size * 0.28f))) {
        names.take(limit).forEach { n ->
            PersonDot(n, Modifier.border(3.dp, ring, CircleShape), size)
        }
        if (names.size > limit) {
            Box(Modifier.size(size).clip(CircleShape).background(p.trackFill).border(3.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
                Text("+${names.size - limit}", color = Color.White, style = body((size.value * 0.34f).toInt(), FontWeight.Bold))
            }
        }
    }
}

/** A thin rounded progress bar. */
@Composable
fun SleekProgressBar(value: Float, modifier: Modifier = Modifier, tint: Color = T.saffron, height: Dp = 6.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(T.segmentTrack)) {
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(height).clip(CircleShape).background(tint))
    }
}

/** The grabber at the top of a bottom sheet drawn in the page. */
@Composable
fun SheetGrabber(modifier: Modifier = Modifier) {
    Box(modifier.width(40.dp).height(5.dp).clip(CircleShape).background(T.muted.copy(alpha = 0.3f)))
}

/** The standard card: surface fill and a hairline. */
@Composable
fun Card(modifier: Modifier = Modifier, radius: Dp = Radius.card, padding: PaddingValues = PaddingValues(16.dp), content: @Composable () -> Unit) {
    val p = T
    val shape = RoundedCornerShape(radius)
    Box(modifier.fillMaxWidth().clip(shape).background(p.surface).border(BorderStroke(1.dp, p.hairline), shape).padding(padding)) { content() }
}

/** One row of a grouped card in a list: the first and last round the card's corners, the rest get a hairline above. */
@Composable
fun Modifier.groupedRow(first: Boolean, last: Boolean): Modifier {
    val p = T
    val r = Radius.card
    return clip(RoundedCornerShape(topStart = if (first) r else 0.dp, topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp, bottomEnd = if (last) r else 0.dp))
        .background(p.surface)
        .drawBehind { if (!first) drawRect(p.hairline, Offset(16.dp.toPx(), 0f), Size(size.width - 16.dp.toPx(), 1.dp.toPx())) }
}

/** A small selectable chip (cuisines, diet, "No fast food"). */
@Composable
fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val p = T
    val shape = CircleShape
    Row(
        modifier.heightIn(min = 40.dp).clip(shape).background(if (selected) p.saffron else p.surface)
            .border(1.dp, if (selected) Color.Transparent else p.hairline, shape)
            .clickable(role = Role.Checkbox, onClick = onClick).semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (selected) p.onSaffron else p.accentText, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = body(14, FontWeight.SemiBold), color = if (selected) p.onSaffron else p.text, maxLines = if (largeText) 2 else 1)
    }
}

/** A count badge (filters). */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    val p = T
    Box(modifier.offset(2.dp, (-2).dp).sizeIn(minWidth = 18.dp, minHeight = 18.dp).clip(CircleShape).background(p.saffron), contentAlignment = Alignment.Center) {
        Text("$count", style = body(11, FontWeight.Bold), color = p.onSaffron)
    }
}

/** "1 place", "2 places". */
fun plural(count: Int, word: String, pluralWord: String = word + "s"): String = "$count ${if (count == 1) word else pluralWord}"
