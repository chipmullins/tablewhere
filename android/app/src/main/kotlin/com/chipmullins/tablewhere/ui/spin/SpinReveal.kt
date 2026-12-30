package com.chipmullins.tablewhere.ui.spin

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.ui.theme.Outfit
import com.chipmullins.tablewhere.ui.theme.SaffronStatusBar
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.delay

/**
 * The full-screen reveal (SpinReveal.swift): names fly past on saffron,
 * slowing down, then the winner lands with a haptic. Tap to skip.
 */
@Composable
fun SpinReveal(names: List<String>, winner: String, onDone: () -> Unit) {
    val p = T
    val haptics = LocalHapticFeedback.current
    var shown by remember { mutableStateOf(names.firstOrNull() ?: winner) }
    var landed by remember { mutableStateOf(false) }
    val pop = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) {
        var wait = 60L
        var i = 0
        val list = names.ifEmpty { listOf(winner) }
        while (wait < 320) {
            shown = list[i % list.size]; i++
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(wait); wait = (wait * 1.16).toLong()
        }
        shown = winner
        landed = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        pop.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        delay(900)
        onDone()
    }
    SaffronStatusBar()
    Box(Modifier.fillMaxSize().background(p.saffron).clickable(remember { MutableInteractionSource() }, null) { onDone() }, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text(if (landed) "YOUR PICK" else "SPINNING…", style = body(13, FontWeight.Bold).copy(letterSpacing = 2.sp), color = p.onSaffron, modifier = Modifier.alpha(0.8f))
            Text(shown, color = p.onSaffron, textAlign = TextAlign.Center, modifier = Modifier.scale(if (landed) pop.value else 1f).padding(top = 12.dp),
                style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, lineHeight = 46.sp, letterSpacing = (-1.5).sp))
        }
    }
}
