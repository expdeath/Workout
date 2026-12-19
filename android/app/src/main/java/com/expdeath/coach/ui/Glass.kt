package com.expdeath.coach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

// Liquid Glass on Android (Haze). Same rule as the iPhone app: glass is the
// control layer floating over content — the tab bar, top bars, the rest
// timer, toolbar buttons — while content cards stay solid. The content
// under the glass is a Haze source; the glass refracts and blurs it on
// Android 12+ and falls back to a tinted translucent fill below that.

object Glass {
    /** Clear glass: the tab bar, toolbar button groups, the rest timer. */
    val clear: GlassStyle = GlassStyle {
        shape(RoundedCornerShape(percent = 50))
        // dark glass, like iOS's in dark mode: the page shows through, dimmed
        tint(Theme.bg.copy(alpha = 0.55f))
        backgroundColor(Theme.bg)
        fallbackColor(Color(0xFF1A2133).copy(alpha = 0.94f))
    }

    /** The strip behind a pinned top bar: a blur that fades out downwards,
     *  so content dissolves under the title instead of hitting an edge. */
    val edge: HazeBlurStyle = HazeBlurStyle {
        blurRadius(20.dp)
        backgroundColor(Theme.bg)
        colorEffects(listOf(HazeColorEffect.tint(Theme.bg.copy(alpha = 0.55f))))
        progressive(HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f))
    }

    /** Height of a pinned top bar below the status bar. */
    val topBarHeight: Dp = 56.dp
}

/** The Haze source glass in this part of the tree samples (CoachScreen's
 *  content, or the whole app for the tab bar). */
val LocalGlassSource = staticCompositionLocalOf<HazeState?> { null }

/** Bottom space a tab screen leaves so its last card can scroll clear of
 *  the floating tab bar (RootScreen sets it). */
val LocalTabBarSpace = staticCompositionLocalOf { 0.dp }

/** Draws this element as glass over whatever scrolls beneath it. */
@Composable
fun Modifier.glass(style: GlassStyle = Glass.clear): Modifier {
    val source = LocalGlassSource.current ?: return this.background(Color(0xFF1A2133).copy(alpha = 0.94f), RoundedCornerShape(percent = 50))
    val input = remember(source) { HazeInput.Sources(source) }
    return this.hazeGlass(input, style)
}

/** The app's page: near-black with two soft glows, so the glass has some
 *  colour to bend. Static — drawn once. */
@Composable
fun Backdrop() {
    Box(
        Modifier.fillMaxSize().background(Theme.bg)
            .background(Brush.radialGradient(listOf(Theme.amber.copy(alpha = 0.13f), Color.Transparent), center = Offset.Zero, radius = 1300f))
            .background(Brush.radialGradient(listOf(Theme.green.copy(alpha = 0.06f), Color.Transparent), center = Offset.Infinite, radius = 1600f)),
    )
}

/** Where a screen's pinned top bar is published (CoachScreen draws it). */
internal class ScreenChrome {
    var top by mutableStateOf<(@Composable () -> Unit)?>(null)
}

internal val LocalScreenChrome = staticCompositionLocalOf<ScreenChrome?> { null }

/** The screen root: the backdrop, the content as a glass source, the
 *  pinned top bar (TabHeader / ScreenHeader / PinnedBar) over it, and an
 *  optional floating overlay (the rest timer). Content scrolls edge to
 *  edge, under the status bar and the bars. */
@Composable
fun CoachScreen(
    modifier: Modifier = Modifier,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val chrome = remember { ScreenChrome() }
    val haze = rememberHazeState()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            Backdrop()
            CompositionLocalProvider(LocalScreenChrome provides chrome) { content() }
        }
        CompositionLocalProvider(LocalGlassSource provides haze) {
            // published by the content above, in this same composition pass
            chrome.top?.let { bar ->
                val input = remember(haze) { HazeInput.Sources(haze) }
                Box(Modifier.fillMaxWidth().hazeBlur(input, Glass.edge).statusBarsPadding().height(Glass.topBarHeight + 8.dp)) {
                    Box(Modifier.fillMaxWidth().height(Glass.topBarHeight).align(Alignment.TopStart)) { bar() }
                }
            }
            overlay?.invoke(this)
        }
    }
}

/** A pinned glass top bar for this screen. Call it where the header used
 *  to sit in the scrolling column: it reserves the bar's height there, and
 *  CoachScreen draws the bar itself, fixed, with the content scrolling
 *  under it. */
@Composable
fun PinnedBar(reserve: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val chrome = LocalScreenChrome.current
    if (chrome == null) {
        Row(Modifier.fillMaxWidth().height(Glass.topBarHeight), verticalAlignment = Alignment.CenterVertically, content = content)
        return
    }
    val latest by rememberUpdatedState(content)
    val bar: @Composable () -> Unit = remember {
        { Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { latest(this) } }
    }
    chrome.top = bar
    if (reserve) Spacer(Modifier.statusBarsPadding().height(Glass.topBarHeight))
}
