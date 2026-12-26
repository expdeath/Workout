package com.expdeath.coach.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.expdeath.coach.app.AppSheet
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.Screen
import com.expdeath.coach.ui.screens.AIConsentScreen
import com.expdeath.coach.ui.screens.AddPastScreen
import com.expdeath.coach.ui.screens.CheckInScreen
import com.expdeath.coach.ui.screens.CoachChatSheet
import com.expdeath.coach.ui.screens.FinishScreen
import com.expdeath.coach.ui.screens.GeneratingScreen
import com.expdeath.coach.ui.screens.HistoryDetailScreen
import com.expdeath.coach.ui.screens.HistoryScreen
import com.expdeath.coach.ui.screens.HomeScreen
import com.expdeath.coach.ui.screens.LoginScreen
import com.expdeath.coach.ui.screens.NotificationsSheet
import com.expdeath.coach.ui.screens.ProSheet
import com.expdeath.coach.ui.screens.ProfileSheet
import com.expdeath.coach.ui.screens.ProgressScreen
import com.expdeath.coach.ui.screens.RecordsScreen
import com.expdeath.coach.ui.screens.SearchSheet
import com.expdeath.coach.ui.screens.SettingsScreen
import com.expdeath.coach.ui.screens.WorkoutScreen
import com.expdeath.coach.ui.screens.WorkoutsScreen
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.io.File

/** Switches on AppState.screen (RootView.swift): screens slide in and out
 *  like a navigation stack, the five tab screens share a floating glass
 *  tab bar, and the app-wide sheets sit on top. */
@Composable
fun RootScreen(app: AppState) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Theme.amber, background = Theme.bg, surface = Theme.bg, onSurface = Theme.text)) {
        CompositionLocalProvider(LocalContentColor provides Theme.text) {
            val tab = TabBar.tabs.any { it.screen == app.screen }
            val glass = rememberHazeState()
            val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Box(Modifier.fillMaxSize().background(Theme.bg)) {
                Box(Modifier.fillMaxSize().hazeSource(glass)) {
                    CompositionLocalProvider(LocalTabBarSpace provides TabBar.height + 20.dp + navBar) {
                        AnimatedContent(
                            targetState = app.screen,
                            transitionSpec = { screenTransition(initialState, targetState) },
                            label = "screen",
                        ) { screen -> ScreenFor(app, screen) }
                    }
                }
                AnimatedVisibility(
                    tab, Modifier.align(Alignment.BottomCenter),
                    enter = slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
                    exit = slideOutVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it } + fadeOut(),
                ) {
                    CompositionLocalProvider(LocalGlassSource provides glass) { TabBar(app) }
                }
            }

            // system back: pushed screens return where they came from; tabs go to Today
            val back: Screen? = when (app.screen) {
                Screen.CheckIn, Screen.Workout, Screen.History, Screen.Progress, Screen.Records, Screen.Settings -> Screen.Home
                Screen.Finish -> Screen.Workout
                Screen.HistoryDetail, Screen.AddPast -> Screen.History
                Screen.Workouts -> app.workoutsFrom
                else -> null
            }
            BackHandler(enabled = back != null) { app.screen = back!! }

            if (app.chatOpen) CoachChatSheet(app) { app.chatOpen = false }
            when (app.sheet) {
                AppSheet.Notifications -> NotificationsSheet(app) { app.sheet = null }
                AppSheet.Profile -> ProfileSheet(app) { app.sheet = null }
                AppSheet.Search -> SearchSheet(app) { app.sheet = null }
                AppSheet.Pro -> ProSheet { app.sheet = null }
                null -> {}
            }
        }
    }
}

@Composable
private fun ScreenFor(app: AppState, screen: Screen) {
    // pushed screens keep clear of the gesture bar themselves; tab screens
    // scroll under the floating tab bar instead
    val inset = if (TabBar.tabs.any { it.screen == screen }) Modifier else Modifier.navigationBarsPadding()
    Box(Modifier.fillMaxSize().then(inset)) {
        when (screen) {
            Screen.Loading -> CoachScreen {
                CircularProgressIndicator(color = Theme.amber, modifier = Modifier.align(Alignment.Center))
            }
            Screen.Login -> LoginScreen(app)
            Screen.Home -> HomeScreen(app)
            Screen.CheckIn -> CheckInScreen(app)
            Screen.Generating -> GeneratingScreen(app)
            Screen.Workout -> WorkoutScreen(app)
            Screen.Finish -> FinishScreen(app)
            Screen.History -> HistoryScreen(app)
            Screen.HistoryDetail -> HistoryDetailScreen(app)
            Screen.AddPast -> AddPastScreen(app)
            Screen.Settings -> SettingsScreen(app)
            Screen.Records -> RecordsScreen(app)
            Screen.Progress -> ProgressScreen(app)
            Screen.AIConsent -> AIConsentScreen(app)
            Screen.Workouts -> androidx.compose.runtime.key(app.workoutsOpenId ?: "list") { WorkoutsScreen(app, app.workoutsOpenId) }
        }
    }
}

/** How deep a screen sits: tab roots 0, then each push one more. */
private fun depth(s: Screen): Int = when (s) {
    Screen.Loading, Screen.Login, Screen.AIConsent -> -1
    Screen.Home, Screen.History, Screen.Progress, Screen.Records, Screen.Settings -> 0
    Screen.CheckIn, Screen.HistoryDetail, Screen.AddPast, Screen.Workouts -> 1
    Screen.Generating, Screen.Workout -> 2
    Screen.Finish -> 3
}

/** Deeper slides in from the right, back slides out to the right, tab to
 *  tab (and sign-in) cross-fades. */
private fun AnimatedContentTransitionScope<Screen>.screenTransition(from: Screen, to: Screen): ContentTransform {
    val a = depth(from)
    val b = depth(to)
    val slide = spring<IntOffset>(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)
    val fade = tween<Float>(220)
    return when {
        a < 0 || b < 0 || a == b -> fadeIn(fade) togetherWith fadeOut(tween(160))
        b > a -> (slideInHorizontally(slide) { it / 3 } + fadeIn(fade)) togetherWith (slideOutHorizontally(slide) { -it / 8 } + fadeOut(fade))
        else -> (slideInHorizontally(slide) { -it / 8 } + fadeIn(fade)) togetherWith (slideOutHorizontally(slide) { it / 3 } + fadeOut(fade))
    }
}

/** The floating glass tab bar on the five top-level screens. */
object TabBar {
    data class Tab(val screen: Screen, val icon: String, val label: String)

    val height = 66.dp

    val tabs = listOf(
        Tab(Screen.Home, "bolt", "Today"),
        Tab(Screen.History, "calendar", "Log"),
        Tab(Screen.Progress, "chart.bar.xaxis", "Progress"),
        Tab(Screen.Records, "trophy", "Records"),
        Tab(Screen.Settings, "slider.horizontal.3", "Settings"),
    )

    @Composable
    operator fun invoke(app: AppState) {
        Row(
            Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().height(height)
                .glass().padding(4.dp),
        ) {
            for (t in tabs) {
                val on = app.screen == t.screen
                val c by animateColorAsState(if (on) Theme.amberText else Theme.textBody, label = "tab")
                val bg by animateColorAsState(if (on) Color.White.copy(alpha = 0.12f) else Color.Transparent, label = "tabBg")
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(bg)
                        .clickable { if (!on) app.screen = t.screen }
                        .semantics { contentDescription = t.label; selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Icon(sf(if (on && t.icon == "trophy") "trophy.fill" else t.icon), null, tint = c, modifier = Modifier.size(22.dp))
                    FitText(t.label, Theme.body(11f, FontWeight.Medium), c, Modifier.padding(horizontal = 6.dp))
                }
            }
        }
    }
}

// ── Platform helpers (share sheet, links) ───────────────────────────

fun openUrl(ctx: Context, url: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

fun shareText(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Where exported files go before the share sheet hands them on. */
fun exportsDir(ctx: Context): File = File(ctx.cacheDir, "exports").also { it.mkdirs() }

fun shareFile(ctx: Context, file: File, mime: String) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
