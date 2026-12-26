package com.expdeath.coach.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.RestNotifier
import com.expdeath.coach.app.Screen
import com.expdeath.coach.models.PRRecord
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.Stats
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.BodyPicker
import com.expdeath.coach.ui.CIconButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.CoachCard
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.CoachTextField
import com.expdeath.coach.ui.EffortSlider
import com.expdeath.coach.ui.ExercisePicture
import com.expdeath.coach.ui.Hairline
import com.expdeath.coach.ui.ScreenHeader
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.Title
import com.expdeath.coach.ui.VGap
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ports Finish.jsx — 20-second post-session log: session RPE (a face), pain
 *  (tap the body), too easy/hard, with a PR celebration when today beat an
 *  all-time record. Save → AppState.finishSession (Firestore + debrief). */
@Composable
fun FinishScreen(app: AppState) {
    val ctx = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    var confetti by remember { mutableStateOf(false) }
    // all-time records beaten today, vs everything before this session
    val prs = remember(app.todayPlan?.id) { app.todayPlan?.let { t -> Stats.detectPRs(t, app.history.filter { it.id != t.id }) } ?: emptyList() }
    LaunchedEffect(Unit) {
        if (prs.isEmpty()) return@LaunchedEffect
        confetti = true
        RestNotifier.buzz(ctx)
        delay(3200)
        confetti = false
    }
    Box(Modifier.fillMaxSize()) {
        CoachScreen {
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                ScreenHeader("How did it go?", onBack = { app.screen = Screen.Workout })
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (prs.isNotEmpty()) Records(prs)
                    CoachCard {
                        EffortSlider(app.fin.rpe) { app.fin = app.fin.copy(rpe = it) }
                        Hairline(Modifier.padding(vertical = 6.dp))
                        val pain = app.fin.pain
                        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(sf("bandage.fill"), null, tint = if (pain.isEmpty()) Theme.muted else Theme.red, modifier = Modifier.size(24.dp))
                            T("Pain?", Theme.body(15f, FontWeight.Medium), Theme.textBody, Modifier.weight(1f))
                            if (pain.isNotEmpty()) CIconButton("xmark.circle.fill", "No pain") { app.fin = app.fin.copy(pain = "") }
                        }
                        BodyPicker(pain, height = 230.dp) { app.fin = app.fin.copy(pain = it) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(sf("text.bubble.fill"), null, tint = Theme.muted, modifier = Modifier.width(30.dp).size(22.dp))
                        CoachTextField(app.fin.feedback, { app.fin = app.fin.copy(feedback = it) }, "Too easy? Too hard?", Modifier.weight(1f))
                    }
                }
                VGap(22.dp)
                BigButton(if (saving) "Saving…" else "Save session", enabled = !saving) {
                    saving = true
                    app.finishSession()
                }
                VGap(24.dp)
            }
        }
        if (confetti) ConfettiBurst()
    }
}

/** The records beaten today: what, and from → to. */
@Composable
private fun Records(prs: List<PRRecord>) {
    Column(Modifier.fillMaxWidth().panel(Theme.amberBg, Theme.amber).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(sf("trophy.fill"), null, tint = Theme.amberText, modifier = Modifier.size(22.dp))
            Title("New record${if (prs.size > 1) "s" else ""}", 19f, Theme.amberText, tracking = 0.8f)
        }
        for (p in prs) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ExercisePicture(p.name, size = 44.dp)
            T(p.name, Theme.body(15f, FontWeight.Medium), modifier = Modifier.weight(1f).padding(horizontal = 7.dp), maxLines = 2)
            val number = Theme.head(19f, FontWeight.Bold)
            T(Helpers.fmtKg(p.from), number, Theme.muted)
            Icon(sf("arrow.right"), "to", tint = Theme.muted, modifier = Modifier.size(14.dp))
            T("${Helpers.fmtKg(p.to)} kg", number, Theme.amberText)
            if (p.kind != "weight") CapsText("1RM", Theme.muted, 11f)
        }
    }
}

/** One burst of falling pieces — the web app's .confetti-burst. */
@Composable
private fun ConfettiBurst() {
    val colors = listOf(Theme.amber, Theme.green, Theme.red, Color(0xFF7EA6F5), Color(0xFFE4C1F9))
    val progress = remember { List(28) { Animatable(0f) } }
    LaunchedEffect(Unit) {
        progress.forEachIndexed { i, a ->
            launch {
                delay((i % 7) * 120L)
                a.animateTo(1f, tween((2000 + (i * 13 % 10) * 100), easing = LinearEasing))
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        progress.forEachIndexed { i, a ->
            val f = a.value
            val x = size.width * ((i * 37 + 13) % 100) / 100f
            val y = -20f + (size.height + 40f) * f * f
            rotate((i * 47 % 360 + 360 * f), Offset(x, y)) {
                drawRoundRect(colors[i % colors.size], Offset(x - 4.dp.toPx(), y - 6.dp.toPx()), Size(8.dp.toPx(), 12.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
        }
    }
}
