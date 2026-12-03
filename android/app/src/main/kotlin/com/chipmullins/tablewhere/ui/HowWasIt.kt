package com.chipmullins.tablewhere.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.data.Visit
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.VisitFollowUp
import kotlinx.coroutines.launch

/** "How was it?" after directions: Loved it / It was fine / Never again / We didn't go. Swipe away = skipped. */
@Composable
fun HowWasItSheet(visit: Visit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = T
    fun reply(a: VisitFollowUp.Answer) { scope.launch { VisitFollowUp.reply(context, visit, a) }; onDone() }
    Sheet("How was ${visit.name}?", onDismiss = { reply(VisitFollowUp.Answer.SKIPPED) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SleekRow(Icons.Rounded.Favorite, "Loved it", subtitle = "Adds to Favorites", showsChevron = false) { reply(VisitFollowUp.Answer.LOVED) }
            SleekRow(Icons.Rounded.ThumbUp, "It was fine", subtitle = "No changes", showsChevron = false) { reply(VisitFollowUp.Answer.FINE) }
            SleekRow(Icons.Rounded.Block, "Never again", subtitle = "Blacklists it", showsChevron = false) { reply(VisitFollowUp.Answer.NEVER) }
        }
        Text("We didn’t go", style = body(15, FontWeight.SemiBold), color = p.accentText,
            modifier = Modifier.fillMaxWidth().clickable { reply(VisitFollowUp.Answer.DIDNT_GO) }.padding(12.dp),
        )
    }
}
