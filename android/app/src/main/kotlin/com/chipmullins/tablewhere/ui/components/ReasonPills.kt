package com.chipmullins.tablewhere.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.PickReason
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body

/**
 * Why it was picked (ReasonPills.swift): short facts as pills under a pick's name
 * ("One of your favorites", "3 of 4 votes"). Translucent white on saffron; on the
 * dark meet-time card, translucent light.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReasonPills(reasons: List<PickReason>, modifier: Modifier = Modifier, onDark: Boolean = false) {
    if (reasons.isEmpty()) return
    val p = T
    val ink = if (onDark) p.onInk else p.onSaffron
    val fill = if (onDark) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.62f)
    FlowRow(
        modifier.clearAndSetSemantics { contentDescription = reasons.joinToString(", ") { it.text } },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        reasons.forEach { reason ->
            Row(
                Modifier.clip(CircleShape).background(fill).padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(icon(reason.icon), null, tint = ink, modifier = Modifier.size(13.dp))
                Text(reason.text, style = body(13, FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun icon(icon: PickReason.Icon): ImageVector = when (icon) {
    PickReason.Icon.HEART -> Icons.Rounded.Favorite
    PickReason.Icon.BOOKMARK -> Icons.Rounded.Bookmark
    PickReason.Icon.CHECK -> Icons.Rounded.Check
    PickReason.Icon.FILTER -> Icons.Rounded.FilterList
    PickReason.Icon.PERSON -> Icons.Rounded.Person
    PickReason.Icon.LIST -> Icons.AutoMirrored.Rounded.List
}
