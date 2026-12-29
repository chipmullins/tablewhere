package com.chipmullins.tablewhere.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.chipmullins.tablewhere.MainActivity
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.data.TablewhereDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Tonight's Pick (iOS: TonightsPickWidget). Shows a pick from your favorites
 * (or nearby), with Spin again right on the widget. Tapping the name opens
 * its details; the app picks fresh when it spins.
 */
class TonightsPickWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val pick = Prefs.get(context).tonightsPick ?: WidgetUpdater.newPick(context)
        provideContent { GlanceTheme { Content(pick) } }
    }

    @Composable
    private fun Content(pick: Place?) {
        val saffron = ColorProvider(Color(0xFFFFB23F))
        val ink = ColorProvider(Color(0xFF1B1306))
        Column(
            GlanceModifier.fillMaxSize().background(saffron).cornerRadius(22.dp).padding(16.dp),
            verticalAlignment = Alignment.Vertical.Top,
        ) {
            Text("TONIGHT’S PICK", style = TextStyle(color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(6.dp))
            val open = if (pick != null) actionStartActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("tablewhere://place?id=${Uri.encode(pick.id)}"), null, MainActivity::class.java))
            else actionStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse("tablewhere://spin?go=1"), null, MainActivity::class.java))
            Text(pick?.name ?: "Spin for dinner", maxLines = 2, modifier = GlanceModifier.clickable(open),
                style = TextStyle(color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold))
            if (pick != null) Text(pick.category, style = TextStyle(color = ink, fontSize = 13.sp))
            Spacer(GlanceModifier.defaultWeight())
            Box(
                GlanceModifier.fillMaxWidth().height(40.dp).background(ColorProvider(Color(0xFF15171A))).cornerRadius(14.dp)
                    .clickable(actionRunCallback<SpinAgainAction>()),
                contentAlignment = Alignment.Center,
            ) { Text("Spin again", style = TextStyle(color = ColorProvider(Color.White), fontWeight = FontWeight.Bold)) }
        }
    }
}

class SpinAgainAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Prefs.get(context).tonightsPick = WidgetUpdater.newPick(context)
        TonightsPickWidget().updateAll(context)
    }
}

class TonightsPickReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TonightsPickWidget()
}

object WidgetUpdater {
    /** A pick from favorites, else the last nearby results, following your blacklist. */
    suspend fun newPick(context: Context): Place? {
        val dao = TablewhereDb.get(context).lists()
        val prefs = Prefs.get(context)
        val favorites = dao.allSaved().filter { it.list == SavedList.FAVORITES && !it.skipInSpins && it.isShareable }
            .map { it.asPlace(it.latitude, it.longitude) }
        val pool = favorites.ifEmpty { prefs.cachedNearby }
        val rules = Randomizer.Rules(
            blockedPlaceIds = dao.allBlockedPlaces().map { it.placeId }.toSet(),
            excludeFastFood = prefs.excludeFastFood.value,
            localOnly = prefs.localOnly.value,
            includeBars = prefs.includeBars.value,
        )
        return Randomizer.pick(pool, rules).also { prefs.tonightsPick = it }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Lists changed: redraw any widgets on the home screen. */
    fun refresh(context: Context) {
        scope.launch {
            runCatching {
                if (GlanceAppWidgetManager(context).getGlanceIds(TonightsPickWidget::class.java).isNotEmpty()) TonightsPickWidget().updateAll(context)
            }
        }
    }
}
