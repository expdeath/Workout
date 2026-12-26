package com.expdeath.coach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Everything these exercises work, on both sides. */
@Composable
fun WorksPair(exercises: List<String>, height: Dp = 120.dp, color: Color = Theme.amber, modifier: Modifier = Modifier) {
    val m = MuscleMap.ofSession(exercises)
    val names = m.main.map { it.spoken }.distinct().sorted()
    BodyPair(Body.lit(m.main, m.helps, color), height, if (names.isEmpty()) "" else "Works " + andList(names), modifier)
}

/** What a session works — or, when it isn't about muscles, what it was. */
@Composable
fun SessionPicture(exercises: List<String>, sessionType: String, height: Dp, color: Color = Theme.amber) {
    if (exercises.isNotEmpty() && MuscleMap.ofSession(exercises).main.isEmpty()) ExercisePicture(exercises.first(), sessionType, height * 0.75f, done = color == Theme.green)
    else WorksPair(exercises, height, color)
}

/** "chest, shoulders and triceps" */
fun andList(words: List<String>): String =
    if (words.size < 2) words.joinToString() else words.dropLast(1).joinToString(", ") + " and " + words.last()

/** One small figure for a day: the side that shows more of what it works.
 *  No names = a rest day, faded. */
@Composable
fun DayBody(names: List<String>, height: Dp, color: Color = Theme.amber) {
    val m = MuscleMap.ofSession(names)
    BodyFigure(height, Body.bestSide(m.main), Body.lit(m.main, m.helps, color), modifier = Modifier.alpha(if (names.isEmpty()) 0.35f else 1f))
}

/** Tap where it's sore or where it hurts. The answer is kept as words
 *  ("chest, lower back") — what the web app shows and the coach reads.
 *  Words typed elsewhere that aren't on the picture stay in the answer. */
@Composable
fun BodyPicker(text: String, color: Color = Theme.red, height: Dp = 210.dp, onChange: (String) -> Unit) {
    val words = Body.words(text)
    val lit = BodySpot.entries.filter { it.spoken in words }.associateWith { color }
    val haptics = LocalHapticFeedback.current
    val toggle by rememberUpdatedState { spot: BodySpot ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onChange(Body.toggled(spot.spoken, text))
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(height * 0.16f)) {
            for (side in BodySide.entries) {
                Box {
                    BodyFigure(height, side, lit, modifier = Modifier.pointerInput(side) {
                        val k = Body.whole.height / size.height
                        detectTapGestures { at -> Body.spotAt(at * k + Body.whole.topLeft, side)?.let { toggle(it) } }
                    })
                    // the same spots as buttons, for TalkBack
                    val unit = height / Body.whole.height
                    for (part in Body.named(side)) {
                        val r = part.outline.bounds
                        val spot = part.spot!!
                        Box(
                            Modifier.offset(unit * (r.left - Body.whole.left), unit * (r.top - Body.whole.top)).size(unit * r.width, unit * r.height)
                                .semantics {
                                    contentDescription = spot.spoken; role = Role.Button; selected = spot in lit
                                    onClick { toggle(spot); true }
                                },
                        )
                    }
                }
            }
        }
        if (words.isNotEmpty()) T(words.joinToString(" · "), Theme.body(14f, FontWeight.Medium), color, align = TextAlign.Center)
    }
}

/** The picture of an exercise: the muscles it works, or — for cardio and
 *  anything the map doesn't know — someone doing it. */
@Composable
fun ExercisePicture(name: String, sessionType: String? = null, size: Dp = 46.dp, done: Boolean = false, modifier: Modifier = Modifier) {
    val m = remember(name) { MuscleMap.of(name) }
    Box(
        modifier.size(size).clip(RoundedCornerShape(Theme.radiusSm)).background(Theme.bgInput),
        contentAlignment = if (m != null) Alignment.BottomCenter else Alignment.Center,
    ) {
        if (m != null) BodyFigure(size * 0.94f, m.side, Body.lit(m.main, m.helps, if (done) Theme.green else Theme.amber), m.crop)
        else Icon(sf(activityIcon(name, sessionType)), null, tint = if (done) Theme.green else Theme.amberText, modifier = Modifier.size(size * 0.56f))
    }
}
