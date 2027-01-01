package com.expdeath.coach.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.expdeath.coach.BuildConfig
import com.expdeath.coach.account.Account
import com.expdeath.coach.account.ProRegion
import com.expdeath.coach.account.Subscriptions
import com.expdeath.coach.app.AppSheet
import com.expdeath.coach.app.AppState
import com.expdeath.coach.app.CoachApplication
import com.expdeath.coach.app.Diagnostics
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.parseDouble
import com.expdeath.coach.persistence.AIConsent
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.persistence.Prefs
import com.expdeath.coach.stats.Dashboard
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.sync.Cloud
import com.expdeath.coach.sync.GitHubSync
import com.expdeath.coach.sync.HealthConnectSync
import com.expdeath.coach.sync.HealthWorkouts
import com.expdeath.coach.sync.WearBridge
import com.expdeath.coach.ui.Avatar
import com.expdeath.coach.ui.BigButton
import com.expdeath.coach.ui.CIconButton
import com.expdeath.coach.ui.CapsText
import com.expdeath.coach.ui.Caption
import com.expdeath.coach.ui.Chevron
import com.expdeath.coach.ui.Chip
import com.expdeath.coach.ui.CoachScreen
import com.expdeath.coach.ui.CoachSheet
import com.expdeath.coach.ui.CoachSwitch
import com.expdeath.coach.ui.CoachTextField
import com.expdeath.coach.ui.ErrorBox
import com.expdeath.coach.ui.Fill
import com.expdeath.coach.ui.FitText
import com.expdeath.coach.ui.HealthChips
import com.expdeath.coach.ui.IconLabel
import com.expdeath.coach.ui.IconWell
import com.expdeath.coach.ui.InfoButton
import com.expdeath.coach.ui.LocalTabBarSpace
import com.expdeath.coach.ui.OutlineButton
import com.expdeath.coach.ui.QLabel
import com.expdeath.coach.ui.RowGroup
import com.expdeath.coach.ui.SectionHead
import com.expdeath.coach.ui.SettingsRow
import com.expdeath.coach.ui.StatusPill
import com.expdeath.coach.ui.Stepper
import com.expdeath.coach.ui.T
import com.expdeath.coach.ui.TabHeader
import com.expdeath.coach.ui.TextButtonC
import com.expdeath.coach.ui.Theme
import com.expdeath.coach.ui.Title
import com.expdeath.coach.ui.ToggleRow
import com.expdeath.coach.ui.VGap
import com.expdeath.coach.ui.exportsDir
import com.expdeath.coach.ui.openUrl
import com.expdeath.coach.ui.panel
import com.expdeath.coach.ui.sf
import com.expdeath.coach.ui.shareFile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val titles = mapOf(
    "coach" to "AI Coach", "target" to "Weekly target", "watch" to "Health Connect", "gym" to "Plates & Bar",
    "sync" to "Cloud backup", "data" to "Your data", "account" to "Feedback", "about" to "About", "alerts" to "Alerts & reports",
    "delete" to "Delete account", "pro" to "COACH Pro", "privacy" to "Privacy",
)

private data class PrefRow(val key: String, val title: String, val icon: String)

private val prefRows = listOf(
    "Rest timer" to listOf(
        PrefRow("restSound", "Sound", "speaker.wave.2.fill"),
        PrefRow("restVibrate", "Vibration", "vibration"),
        PrefRow("restNotify", "Notification", "bell.fill"),
    ),
    "During a workout" to listOf(PrefRow("keepAwake", "Keep screen awake", "sun.max.fill")),
    "AI reports" to listOf(
        PrefRow("weeklyReview", "Weekly review", "text.magnifyingglass"),
        PrefRow("monthlyReport", "Monthly report", "calendar"),
        PrefRow("debrief", "Post-workout debrief", "brain.head.profile"),
    ),
)

/** Ports Settings.jsx — a profile card, then grouped rows (preferences,
 *  devices, data & account); each row opens its form in a sheet. Sign out
 *  and Delete account at the end. */
@Composable
fun SettingsScreen(app: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = Account.current()
    var detail by remember { mutableStateOf<String?>(null) }
    var confirmOut by remember { mutableStateOf(false) }
    var signOutMsg by remember { mutableStateOf("") }
    var eventCount by remember { mutableStateOf<Int?>(null) }
    var healthRequested by remember { mutableStateOf(HealthConnectSync.requested) }
    LaunchedEffect(Unit) {
        eventCount = Cloud.countEvents()
    }
    val settings = LocalStore.backup.aiSettings

    val coachStatus = when {
        !AIConsent.allowed -> "Off — nothing is sent to Google Gemini"
        Cloud.proActive -> "Ready · COACH Pro"
        Cloud.geminiKey.isEmpty() -> "Not set up — needs COACH Pro"
        else -> if (settings.profile.isEmpty()) "Ready · add your profile" else "Ready · profile set"
    }
    val watchStatus = when {
        LocalStore.backup.health.any { it.date == Helpers.todayStr() } -> "Synced today"
        healthRequested -> "Connected · nothing today yet"
        else -> "Not connected"
    }
    val alertsOn = prefRows.flatMap { it.second }.count { Prefs.isOn(it.key) }

    CoachScreen {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp + LocalTabBarSpace.current), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            TabHeader(app, "Settings")
            if (account != null) {
                Row(Modifier.fillMaxWidth().panel().clickable { app.sheet = AppSheet.Profile }.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box {
                        Avatar(app.displayName, 54.dp)
                        Box(Modifier.align(Alignment.BottomEnd).size(14.dp).clip(CircleShape).background(Theme.bgCard).padding(2.dp).clip(CircleShape).background(Theme.green))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            T(app.displayName, Theme.body(18f, FontWeight.Bold), maxLines = 1)
                            if (account.admin) Icon(sf("checkmark.seal.fill"), null, tint = Theme.amberText, modifier = Modifier.size(16.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(if (account.admin) "Admin" else "Member", Theme.amberText, dot = false)
                            T(account.email, Theme.meta(12.5f), Theme.muted, maxLines = 1)
                        }
                    }
                    Box(Modifier.size(38.dp).clip(CircleShape).background(Theme.bgHigh), contentAlignment = Alignment.Center) {
                        Icon(sf("pencil"), null, tint = Theme.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Group("Preferences") {
                RowGroup(listOf(
                    {
                        SettingsRow("crown", "COACH Pro", tint = if (Cloud.proActive) Theme.green else Theme.amberText, onClick = { detail = "pro" }) {
                            if (Cloud.proActive) Status(true, if (Cloud.proTrial) "Active, free trial" else "Active")
                        }
                    },
                    { SettingsRow("brain.head.profile", "AI Coach", onClick = { detail = "coach" }) { Status(AIConsent.allowed && Cloud.aiReady, coachStatus) } },
                    { SettingsRow("bell.badge", "Alerts & reports", onClick = { detail = "alerts" }) { CapsText("$alertsOn/7", Theme.amberText, 14f) } },
                    { SettingsRow("target", "Weekly target", tint = Theme.green, onClick = { detail = "target" }) { CapsText("${Dashboard.weeklyTarget(settings)}/wk", Theme.amberText, 14f) } },
                ))
            }
            Group("Devices") {
                RowGroup(listOf(
                    { SettingsRow("applewatch", "Watch & Health Connect", tint = Theme.green, onClick = { detail = "watch" }) { Status(watchStatus == "Synced today", watchStatus) } },
                    { SettingsRow("scalemass", "Barbell & plate setup", onClick = { detail = "gym" }) { CapsText("${Helpers.fmtKg(settings.barKg ?: Helpers.defaultBarKg)}kg", Theme.textBody, 13f) } },
                ))
            }
            Group("Data & account") {
                val rows = mutableListOf<@Composable () -> Unit>()
                if (GitHubSync.enabled) rows.add { SettingsRow("icloud", "Cloud backup", tint = Theme.green, onClick = { detail = "sync" }) { val b = backupStatus(); Status(!b.startsWith("Backup failed"), b) } }
                rows.add { SettingsRow("square.and.arrow.up", "Export workout log", onClick = { detail = "data" }) }
                rows.add { SettingsRow("hand.raised", "Privacy", onClick = { detail = "privacy" }) }
                if (account != null) rows.add { SettingsRow("bubble.left.and.text.bubble.right", "Send feedback", onClick = { detail = "account" }) }
                rows.add { SettingsRow("info.circle", "About COACH", tint = Theme.muted, onClick = { detail = "about" }) }
                RowGroup(rows)
            }
            if (account != null) {
                OutlineButton(if (confirmOut) "Tap again — this wipes this device" else "Sign out", Modifier.fillMaxWidth(), "rectangle.portrait.and.arrow.right", Theme.red) {
                    if (confirmOut) scope.launch {
                        val refusal = app.signOut()
                        if (refusal != null) { signOutMsg = refusal; confirmOut = false }
                    } else confirmOut = true
                }
                if (signOutMsg.isNotEmpty()) T(signOutMsg, Theme.body(13.5f), Theme.amberText)
                // said when it matters, not all the time
                if (confirmOut) IconLabel("photo.badge.exclamationmark", "Exercise photos on this phone go too. Your log stays in the cloud.", Theme.muted, Theme.body(13f))
                Row(Modifier.clickable { detail = "delete" }.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(sf("trash"), null, tint = Theme.red, modifier = Modifier.size(16.dp))
                    T("Delete account", Theme.body(14f, FontWeight.Medium), Theme.red)
                }
            }
            CapsText("COACH · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Theme.dim, 11f, Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
    }

    detail?.let { id ->
        CoachSheet({ detail = null }, full = true) {
            Row(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Title(titles[id] ?: "", 26f, tracking = 0.6f, modifier = Modifier.weight(1f))
                CIconButton("xmark", "Close") { detail = null }
            }
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (id) {
                    "coach" -> CoachSection { detail = "pro" }
                    "target" -> TargetSection { detail = null }
                    "watch" -> WatchSection(watchStatus) { healthRequested = HealthConnectSync.requested }
                    "gym" -> GymSection()
                    "sync" -> BackupSection()
                    "data" -> DataSection(app, eventCount)
                    "account" -> FeedbackSection()
                    "alerts" -> AlertsSection()
                    "privacy" -> PrivacySection()
                    "delete" -> DeleteSection(app) { detail = null }
                    "pro" -> ProSection()
                    else -> {
                        T("COACH plans each session with Google Gemini from your check-in, history and recovery data. Your log lives in Firestore${if (GitHubSync.enabled) ", backed up to your GitHub repo" else ", synced across your devices"}.", Theme.body(14f), Theme.muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            TextButtonC("Privacy policy") { openUrl(ctx, Subscriptions.privacyURL) }
                            TextButtonC("Terms of service") { openUrl(ctx, Subscriptions.termsURL) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHead(title, modifier = Modifier.padding(horizontal = 4.dp))
        content()
    }
}

/** A tick when it's working, an amber mark when it needs you; TalkBack
 *  reads the detail, which is also inside the row's sheet. */
@Composable
private fun Status(ok: Boolean, detail: String) =
    Icon(sf(if (ok) "checkmark.circle.fill" else "exclamationmark.circle"), detail, tint = if (ok) Theme.green else Theme.amberText, modifier = Modifier.size(20.dp))

private fun backupStatus(): String {
    val last = GitHubSync.lastSync()
    val cfg = GitHubSync.config()
    if (last?.status == "ok") {
        val at = try { Instant.parse(last.at) } catch (_: Exception) { null }
        if (at != null) return "Live sync · backed up " + DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(at)
    }
    if (last?.status == "error") return "Backup failed: ${last.message ?: ""}"
    return if (cfg.repo.isEmpty() || cfg.token.isEmpty()) "Live sync · no GitHub backup" else "Live sync · backup pending"
}

/** "✓ Saved" for two seconds. */
@Composable
private fun rememberFlash(): Pair<Boolean, () -> Unit> {
    var on by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) { if (tick > 0) { on = true; delay(2000); on = false } }
    return on to { tick += 1 }
}

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, placeholder: String) {
    var show by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CoachTextField(value, onChange, placeholder, Modifier.weight(1f), password = !show, capitalization = KeyboardCapitalization.None, keyboard = if (show) KeyboardType.Ascii else KeyboardType.Password)
        TextButtonC(if (show) "Hide" else "Show", Theme.muted, Theme.meta(13f)) { show = !show }
    }
}

@Composable
private fun ColumnScope.CoachSection(openPro: () -> Unit) {
    var ai by remember { mutableStateOf(LocalStore.backup.aiSettings) }
    var whatShared by remember { mutableStateOf(false) }
    val (saved, flash) = rememberFlash()
    ToggleRow(
        "Use the AI coach (Google Gemini)",
        if (AIConsent.allowed) "Sends your workouts, check-ins, chats and Health data to Google Gemini to plan sessions."
        else "Off — nothing goes to Gemini. You can still log workouts and run saved ones as written.",
        AIConsent.allowed,
    ) { on ->
        AIConsent.set(on)
        LocalStore.logEvent("ai_consent", mapOf("allowed" to JSONValue.Bool(on), "from" to JSONValue.Str("settings")))
    }
    if (AIConsent.allowed) {
        Row(Modifier.clickable { whatShared = !whatShared }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            T("What's shared", Theme.body(13.5f), Theme.amberText)
            Chevron(whatShared, Theme.amberText, 16.dp)
        }
        if (whatShared) for ((_, title, sub) in aiShared) T("$title — $sub", Theme.meta(12.5f), Theme.muted)
    }
    if (Cloud.proActive) {
        IconLabel("crown.fill", "Included in COACH Pro", Theme.green, Theme.meta(13f))
    }
    if (!Cloud.proActive && !Cloud.aiReady) {
        VGap(4.dp)
        BigButton("Get COACH Pro") { openPro() }
    }
    // hidden: OWN_KEY_FORM in Cloud.kt
    if (Cloud.canSetGeminiKey && !Cloud.proActive) Disclosure("Advanced — your own Gemini key") { OwnKeyForm() }
    QLabel("About you")
    CoachTextField(ai.profile, { ai = ai.copy(profile = it.take(1500)) }, "e.g. Desk job, lower back gets tight", singleLine = false, minLines = 3)
    QLabel("Goals (one per line)")
    CoachTextField(ai.goals, { ai = ai.copy(goals = it.take(600)) }, "e.g.\nBench Press 80kg\n4 sessions a week", singleLine = false, minLines = 3)
    QLabel("Equipment")
    CoachTextField(ai.equipment, { ai = ai.copy(equipment = it.take(600)) }, "e.g. no cable tower, dumbbells to 40kg", singleLine = false, minLines = 3)
    QLabel("Base routine")
    CoachTextField(ai.routine, { ai = ai.copy(routine = it.take(4000)) }, "Empty = built-in Push/Pull/Legs", singleLine = false, minLines = 3)
    VGap(10.dp)
    BigButton(if (saved) "✓ Saved" else "Save coach setup") {
        LocalStore.updateAISettings { s -> s.copy(profile = ai.profile.trim(), goals = ai.goals.trim(), equipment = ai.equipment.trim(), routine = ai.routine.trim()) }
        LocalStore.logEvent("ai_settings_saved")
        flash()
    }
}

@Composable
private fun ColumnScope.TargetSection(close: () -> Unit) {
    var target by remember { mutableIntStateOf(Dashboard.weeklyTarget(LocalStore.backup.aiSettings)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T("$target", Theme.head(48f, FontWeight.Bold), Theme.amberText)
        T("/ week", Theme.body(16f), Theme.muted)
        InfoButton("Your streak counts weeks that hit this, and Progress measures consistency against it.")
        Fill()
        Stepper(target, 1..14) { target = it }
    }
    VGap(10.dp)
    BigButton("Save target") {
        LocalStore.updateAISettings { it.copy(weeklyTarget = target) }
        LocalStore.logEvent("weekly_target_saved", mapOf("target" to JSONValue.Num(target.toDouble())))
        close()
    }
}

@Composable
private fun ColumnScope.WatchSection(watchStatus: String, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var connecting by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    IconLabel("applewatch", watchStatus, if (watchStatus == "Synced today") Theme.green else Theme.muted, Theme.body(15f, FontWeight.Medium), 18.dp)
    Cloud.stateValue("healthText-${Helpers.todayStr()}")?.string?.let { HealthChips(it) }
    GitHubSync.lastInbox()?.let { inbox ->
        T("Last delivery " + DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(inbox.at.toLong())),
            Theme.meta(13f), Theme.muted)
    }
    when {
        HealthConnectSync.needsUpdate -> {
            T("Health Connect needs an update before COACH can read it.", Theme.body(13f), Theme.muted)
            BigButton("Update Health Connect") { openUrl(ctx, "market://details?id=com.google.android.apps.healthdata") }
        }
        !HealthConnectSync.isAvailable -> {
            T("Health Connect isn't on this device yet.", Theme.body(13f), Theme.muted)
            BigButton("Get Health Connect") { openUrl(ctx, "market://details?id=com.google.android.apps.healthdata") }
        }
        else -> {
            val on = HealthWorkouts.isOn
            val last = HealthWorkouts.last.takeIf { on }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HealthTile("arrow.down.heart.fill", last?.imported, "From Health")
                HealthTile("arrow.up.heart.fill", last?.exported, "In Health")
                HealthTile("calendar", last?.days, "Days")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                T(if (on) "Syncs each time you open COACH" else "All your workouts and health data", Theme.body(13.5f), Theme.muted)
                InfoButton(
                    "In: workouts from your watch and other apps, and every day's sleep, HRV, steps, weight and more. They count toward your week and streak, and sync to your COACH account.\n\n" +
                        "Out: workouts you finish in COACH. Calories COACH only estimates are left out.\n\n" +
                        "The same workout is never added twice, and one you delete in COACH stays deleted. Your watch's app (Samsung Health, Fitbit, Garmin…) needs to share with Health Connect too.",
                    "What syncs?",
                )
            }
            last?.from?.let { from ->
                T("Only since ${Helpers.fmtDate(from)}." + if (HealthConnectSync.historyAvailable) " For all years, allow “Access past data” and sync again." else " Health Connect on this phone doesn't share more.", Theme.body(13.5f), Theme.amber)
            }
            val busy = connecting || HealthWorkouts.busy
            BigButton(if (busy) "Syncing…" else if (on) "Sync everything again" else "Sync with Health Connect", enabled = !busy) {
                scope.launch {
                    connecting = true; msg = ""
                    msg = try {
                        if (!HealthConnectSync.granted().containsAll(HealthConnectSync.wanted)) HealthConnectSync.requestAccess()
                        if (HealthConnectSync.grantedCount() == 0) "COACH has no access yet. Tap “Change access” to allow it."
                        else {
                            HealthConnectSync.requested = true
                            HealthWorkouts.isOn = true
                            HealthConnectSync.sync()
                            val r = HealthWorkouts.syncAll()
                            when {
                                r == null -> "Health Connect didn't answer. Try again in a moment."
                                r.imported + r.exported + r.days == 0 -> "Nothing found. Check that your watch's app shares with Health Connect."
                                r.unfinished -> "✓ Synced so far. The rest comes the next time you open COACH."
                                else -> "✓ Synced" + if (r.leftOut > 0) " · ${r.leftOut} of the oldest workouts left out" else ""
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        "Couldn't open Health Connect: ${e.message}"
                    }
                    onChanged()
                    connecting = false
                }
            }
            if (msg.isNotEmpty()) T(msg, Theme.body(13.5f), if (msg.startsWith("✓")) Theme.green else Theme.amber)
            if (HealthConnectSync.requested) TextButtonC("Change access", Theme.muted, Theme.body(13.5f)) { HealthConnectSync.openAccess(ctx) }
        }
    }
    if (BuildConfig.WATCH_APP) WatchAppBlock()
}

@Composable
private fun RowScope.HealthTile(icon: String, value: Int?, word: String) {
    val n = value?.let { "%,d".format(it) }
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(Theme.radius)).background(Theme.bgPill).padding(vertical = 12.dp)
            .clearAndSetSemantics { contentDescription = "$word: ${n ?: "not synced yet"}" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(sf(icon), null, tint = if (value == null) Theme.dim else Theme.green, modifier = Modifier.size(24.dp))
        FitText(n ?: "–", Theme.head(20f, FontWeight.Bold))
        Caption(word)
    }
}

/** COACH on a Wear OS watch: log sets, rest and finish from the wrist. */
@Composable
private fun WatchAppBlock() {
    var withApp by remember { mutableStateOf<List<String>?>(null) }
    var connected by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        connected = WearBridge.connectedWatches().map { it.displayName }
        withApp = WearBridge.watchesWithApp().map { it.displayName }
    }
    VGap(6.dp)
    T("COACH on your watch", Theme.head(16f, FontWeight.SemiBold))
    val apps = withApp
    when {
        apps == null -> T("Looking for your watch…", Theme.body(13f), Theme.muted)
        apps.isNotEmpty() -> {
            T("Connected to ${apps.joinToString()}. During a workout it shows the next set, logs it with a tap, runs the rest timer on your wrist and records heart rate.", Theme.body(13f), Theme.green)
            BigButton("Open COACH on the watch") { WearBridge.openOnWatch() }
        }
        connected.isNotEmpty() -> T("${connected.first()} is connected, but COACH isn't on it yet. Install COACH from the Play Store on the watch.", Theme.body(13f), Theme.muted)
        else -> T("No Wear OS watch connected. With one, you can log sets and run the rest timer from your wrist, without taking out your phone.", Theme.body(13f), Theme.muted)
    }
}

@Composable
private fun ColumnScope.GymSection() {
    val s = LocalStore.backup.aiSettings
    var barKg by remember { mutableStateOf(Helpers.fmtKg(s.barKg ?: Helpers.defaultBarKg)) }
    var plates by remember { mutableStateOf(s.plates ?: Helpers.defaultPlates.joinToString(", ") { Helpers.fmtKg(it) }) }
    val (saved, flash) = rememberFlash()
    QLabel("Bar weight (kg)")
    CoachTextField(barKg, { v -> barKg = v.filter { it.isDigit() || it == '.' } }, keyboard = KeyboardType.Decimal)
    QLabel("Plates (kg, per pair)")
    CoachTextField(plates, { plates = it }, Helpers.defaultPlates.joinToString(", ") { Helpers.fmtKg(it) })
    VGap(10.dp)
    BigButton(if (saved) "✓ Saved" else "Save gym setup") {
        LocalStore.updateAISettings { it.copy(barKg = (parseDouble(barKg) ?: Helpers.defaultBarKg).coerceIn(0.0, 40.0), plates = plates.trim()) }
        LocalStore.logEvent("gym_settings_saved")
        flash()
    }
}

@Composable
private fun ColumnScope.BackupSection() {
    val scope = rememberCoroutineScope()
    val cfg = GitHubSync.config()
    var repo by remember { mutableStateOf(cfg.repo) }
    var token by remember { mutableStateOf(cfg.token) }
    var msg by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    val (saved, flash) = rememberFlash()
    T(backupStatus(), Theme.meta(13.5f), Theme.green)
    QLabel("GitHub backup")
    CoachTextField(repo, { repo = it }, "your-username/workout-data", capitalization = KeyboardCapitalization.None, keyboard = KeyboardType.Uri)
    SecretField(token, { token = it }, "github_pat_…")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton(if (saved) "✓ Saved" else "Save settings", Modifier.weight(1f)) {
            GitHubSync.setConfig(token, repo)
            LocalStore.logEvent("sync_config_saved", mapOf("repo" to JSONValue.Str(repo)))
            flash()
        }
        BigButton(if (syncing) "Backing up…" else "Back up now", Modifier.weight(1f), enabled = !syncing) {
            scope.launch {
                syncing = true; msg = "Backing up…"
                msg = try {
                    val r = GitHubSync.syncNow(force = true)
                    if (r.status == GitHubSync.Status.Unconfigured) "Add your token and repo first, then Save." else "✓ Backed up — ${r.sessions} sessions on GitHub"
                } catch (e: Exception) { "Backup failed: ${e.message}" }
                syncing = false
            }
        }
    }
    if (msg.isNotEmpty()) T(msg, Theme.body(13.5f), Theme.amber)
    T("Fine-grained token, your data repo only, Contents: read & write.", Theme.body(13f), Theme.muted)
}

@Composable
private fun ColumnScope.DataSection(app: AppState, eventCount: Int?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            msg = try {
                val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: throw IllegalStateException("Couldn't read that file.")
                app.importBackup(text)
            } catch (e: Exception) { "Import failed: ${e.message}" }
        }
    }

    T("${app.history.size} sessions · ${eventCount?.toString() ?: "…"} events", Theme.meta(13f), Theme.muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Export") { scope.launch { try { shareFile(ctx, app.exportBackupFile(exportsDir(ctx)), "application/json") } catch (e: Exception) { msg = "Export failed: ${e.message}" } } }
        Chip("Import") { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        Chip("Export CSV") { try { shareFile(ctx, app.exportCsvFile(exportsDir(ctx)), "text/csv") } catch (e: Exception) { msg = "Export failed: ${e.message}" } }
    }
    if (msg.isNotEmpty()) T(msg, Theme.body(13.5f), Theme.amber)
    VGap(6.dp)
    BigButton(if (confirmClear) "Tap again to confirm" else "Clear all history", danger = true) {
        if (confirmClear) { confirmClear = false; scope.launch { app.clearHistory() } } else confirmClear = true
    }
}

@Composable
private fun ColumnScope.FeedbackSection() {
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    CoachTextField(feedback, { feedback = it.take(2000) }, "Bugs, ideas, anything…", singleLine = false, minLines = 3, maxLines = 8)
    BigButton(if (sending) "Sending…" else "Send feedback", enabled = !sending && feedback.isNotBlank()) {
        scope.launch {
            sending = true; msg = ""
            try {
                GitHubSync.sendFeedback(feedback)
                LocalStore.logEvent("feedback_sent", mapOf("chars" to JSONValue.Num(feedback.length.toDouble())))
                feedback = ""
                msg = "✓ Sent — thank you!"
            } catch (e: Exception) { msg = e.message ?: "" }
            sending = false
        }
    }
    if (msg.isNotEmpty()) T(msg, Theme.body(13.5f), Theme.amberText)
}

@Composable
private fun ColumnScope.AlertsSection() {
    for ((group, rows) in prefRows) {
        QLabel(group)
        for (r in rows) {
            val on = Prefs.isOn(r.key)
            fun set(v: Boolean) {
                Prefs.set(r.key, v)
                LocalStore.logEvent("pref_changed", mapOf("key" to JSONValue.Str(r.key), "on" to JSONValue.Bool(v)))
            }
            Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconWell(r.icon, size = 34.dp)
                T(r.title, Theme.body(15f, FontWeight.Medium), modifier = Modifier.weight(1f))
                CoachSwitch(on, r.title, ::set)
            }
        }
    }
}

@Composable
private fun ColumnScope.PrivacySection() {
    val ctx = LocalContext.current
    var crash by remember { mutableStateOf(Diagnostics.crashReports) }
    ToggleRow("Crash reports", "Anonymous: device, Android version, where it failed. No name, email or workouts.", crash) { on ->
        Diagnostics.crashReports = on
        crash = on
        LocalStore.logEvent("pref_changed", mapOf("key" to JSONValue.Str("crashReports"), "on" to JSONValue.Bool(on)))
    }
    TextButtonC("Privacy policy") { openUrl(ctx, Subscriptions.privacyURL) }
}

@Composable
private fun ColumnScope.DeleteSection(app: AppState, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    T("This permanently deletes your COACH account and everything in it:", Theme.body(14.5f))
    for (line in listOf(
        "every logged session, set and personal record",
        "Health Connect / watch data, check-ins, coach chats and reports",
        if (GitHubSync.enabled) "saved workouts, settings and your GitHub token" else "saved workouts and settings",
        "your sign-in — signing in again starts a brand-new, empty account",
    )) T("• $line", Theme.meta(13f), Theme.muted)
    T((if (GitHubSync.enabled) "Your GitHub backup repository is yours and isn't touched — delete it on github.com if you want it gone too. " else "") + "You'll sign in once more to confirm it's you.", Theme.meta(12.5f), Theme.dim)
    QLabel("Type DELETE to confirm")
    CoachTextField(typed, { typed = it }, capitalization = KeyboardCapitalization.Characters)
    if (msg.isNotEmpty()) ErrorBox(msg)
    BigButton(if (deleting) "Deleting…" else "Delete my account", danger = true, enabled = !deleting && typed.trim() == "DELETE") {
        val act = CoachApplication.activity ?: return@BigButton
        scope.launch {
            deleting = true; msg = ""
            val err = app.deleteAccount(act)
            if (err != null) msg = err else close()
            deleting = false
        }
    }
}

private val proFeatures = listOf(
    "The AI coach, with nothing to set up",
    "Session plans, check-ins, coach chat, reviews and “Build with coach”",
    "Up to 60 coach requests a day",
    "Everything else in COACH stays free",
)

/** Settings → COACH Pro (port of Pro.jsx / ProView.swift). Shows the
 *  subscription when active; otherwise the offer with price, free trial,
 *  auto-renewal, Restore, Terms and Privacy. */
@Composable
private fun ColumnScope.ProSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var offers by remember { mutableStateOf(if (Subscriptions.enabled) emptyList() else Subscriptions.plannedOffers(ProRegion.here())) }
    var yearly by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(Subscriptions.enabled) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    if (Subscriptions.enabled) LaunchedEffect(Unit) {
        offers = try { Subscriptions.offers() } catch (_: Exception) { emptyList() }
        loading = false
    }
    val o = offers.firstOrNull { it.yearly == yearly } ?: offers.firstOrNull() // the picked plan
    if (Cloud.proActive) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(if (Cloud.proTrial) "Pro · free trial" else "Pro", Theme.green)
            if (Cloud.proStore.isNotEmpty()) CapsText(when (Cloud.proStore) { "play_store" -> "via Google Play"; "app_store" -> "via App Store"; else -> "via the website" }, Theme.muted, 11f)
        }
        val exp = Cloud.proExpires?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it.toLong())) }
        T("The AI coach runs on COACH's server." + (exp?.let { " ${if (Cloud.proWillRenew) "Renews" else "Ends"} $it." } ?: ""), Theme.body(14.5f))
        T("Up to 60 coach requests a day.", Theme.meta(12.5f), Theme.muted)
        when (Cloud.proStore) {
            "play_store" -> OutlineButton("Manage or cancel") { CoachApplication.activity?.let { Subscriptions.manage(it) } }
            "app_store" -> T("Bought on the App Store — manage it on your iPhone (Settings → Apple ID → Subscriptions).", Theme.meta(12.5f), Theme.muted)
            else -> T("Bought on the website — manage it there (Settings → COACH Pro).", Theme.meta(12.5f), Theme.muted)
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(Theme.radius))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Theme.amberBg, androidx.compose.ui.graphics.Color.Transparent)))
            .border(1.dp, Theme.amber.copy(alpha = 0.35f), androidx.compose.foundation.shape.RoundedCornerShape(Theme.radius)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Title("COACH Pro", 26f)
            if (o != null && o.trialDays > 0) StatusPill("${o.trialDays}-day free trial", Theme.green, dot = false)
        }
        if (offers.isNotEmpty()) SideBySide(10.dp, Modifier.padding(vertical = 4.dp).selectableGroup()) {
            for (p in offers) PlanCard(p, p == o, Subscriptions.saving(offers)) { yearly = p.yearly }
        }
        for (f in proFeatures) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(sf("checkmark.circle.fill"), null, tint = Theme.green, modifier = Modifier.size(18.dp))
            T(f, Theme.body(14f), Theme.textBody)
        }
    }
    when {
        !Subscriptions.enabled -> T("Coming soon.", Theme.body(14f), Theme.amberText)
        o != null -> {
            BigButton(if (busy) "Opening Google Play…" else if (o.trialDays > 0) "Start ${o.trialDays}-day free trial" else "Subscribe for ${o.pricePerPeriod}", enabled = !busy) {
                val act = CoachApplication.activity ?: return@BigButton
                scope.launch {
                    busy = true; msg = ""
                    try {
                        if (Subscriptions.purchase(act, o)) {
                            LocalStore.logEvent("pro_purchased", mapOf("via" to JSONValue.Str("play_store")))
                            msg = "Welcome to COACH Pro!"
                        }
                    } catch (_: Exception) { msg = "The purchase didn't go through — you weren't charged." }
                    busy = false
                }
            }
            T("${if (o.trialDays > 0) "Free for ${o.trialDays} days, then " else ""}${o.pricePerPeriod}. Renews automatically until you cancel in Google Play → Payments & subscriptions${if (o.trialDays > 0) " — cancel during the trial and you won't be charged" else ""}.", Theme.meta(12f), Theme.muted)
        }
        loading -> androidx.compose.material3.CircularProgressIndicator(color = Theme.amber)
        else -> T("COACH Pro isn't available right now — try again later.", Theme.body(14f), Theme.muted)
    }
    if (msg.isNotEmpty()) T(msg, Theme.body(14f), Theme.amberText)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (Subscriptions.enabled) TextButtonC("Restore purchases", style = Theme.body(13.5f)) {
            scope.launch {
                busy = true
                msg = try { Subscriptions.restore(); if (Cloud.proActive) "Restored — you're on Pro." else "No COACH Pro subscription found for this Google account." }
                catch (_: Exception) { "Couldn't reach Google Play — try again." }
                busy = false
            }
        }
        TextButtonC("Terms", style = Theme.body(13.5f)) { openUrl(ctx, Subscriptions.termsURL) }
        TextButtonC("Privacy", style = Theme.body(13.5f)) { openUrl(ctx, Subscriptions.privacyURL) }
    }
}

/** One plan on the Pro offer: a radio button with its price. */
@Composable
private fun PlanCard(offer: Subscriptions.Offer, on: Boolean, saving: Int, pick: () -> Unit) {
    val shape = RoundedCornerShape(Theme.radiusSm)
    Column(
        Modifier.clip(shape).background(if (on) Theme.amberBg else Color.Transparent).border(1.5.dp, if (on) Theme.amber else Theme.border, shape)
            .selectable(on, role = Role.RadioButton, onClick = pick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            CapsText(if (offer.yearly) "Yearly" else "Monthly", modifier = Modifier.weight(1f))
            Icon(sf(if (on) "largecircle.fill.circle" else "circle"), null, Modifier.size(20.dp), if (on) Theme.amber else Theme.dim)
        }
        // a plain space, so a price too wide for the card wraps after the currency
        T(offer.price.replace('\u00A0', ' '), Theme.head(28f, FontWeight.Bold), if (on) Theme.amberText else Theme.text)
        T(if (offer.yearly) "${offer.perMonth()} a month" else "a month", Theme.meta(13.5f), Theme.muted)
        if (offer.yearly && saving > 0) StatusPill("Save $saving%", Theme.amberText, dot = false)
    }
}

/** Equal columns; under each other when one needs more width than that. */
@Composable
private fun SideBySide(spacing: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxWidth()) { items, room ->
    val gap = spacing.roundToPx()
    val column = (room.maxWidth - gap * (items.size - 1)) / items.size
    if (items.all { it.maxIntrinsicWidth(Constraints.Infinity) <= column }) {
        val height = items.maxOf { it.maxIntrinsicHeight(column) }
        val placed = items.map { it.measure(Constraints.fixed(column, height)) }
        layout(room.maxWidth, height) { placed.forEachIndexed { i, p -> p.placeRelative(i * (column + gap), 0) } }
    } else {
        val placed = items.map { it.measure(Constraints.fixedWidth(room.maxWidth)) }
        layout(room.maxWidth, placed.sumOf { it.height } + gap * (placed.size - 1)) {
            var y = 0
            for (p in placed) { p.placeRelative(0, y); y += p.height + gap }
        }
    }
}

/** A tap-to-open group (SwiftUI DisclosureGroup). */
@Composable
private fun ColumnScope.Disclosure(title: String, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.clickable { open = !open }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        T(title, Theme.body(14.5f, FontWeight.Medium), Theme.amberText)
        Chevron(open, Theme.amberText, 16.dp)
    }
    AnimatedVisibility(open) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } }
}

/** The bring-your-own-key form (Settings → AI Coach → Advanced, and the
 *  bottom of ProSheet) — hidden for now: OWN_KEY_FORM in Cloud.kt.
 *  Self-serve accounts set their own key; the admin sets the one invited
 *  accounts share. */
@Composable
private fun ColumnScope.OwnKeyForm() {
    val selfServe = Account.current()?.selfServe == true
    var key by remember { mutableStateOf(Cloud.geminiKey) }
    val (saved, flash) = rememberFlash()
    QLabel(if (selfServe) "Your Gemini API key" else "Gemini API key (shared)", top = 4.dp)
    SecretField(key, { key = it }, "AIzaSy…")
    T("${if (selfServe) "Only your account uses it." else "Shared by everyone you invited."} Free at aistudio.google.com/apikey.", Theme.body(13f), Theme.muted)
    OutlineButton(if (saved) "✓ Saved" else "Save key", enabled = key.trim() != Cloud.geminiKey) {
        if (selfServe) Cloud.setOwnGeminiKey(key.trim()) else Cloud.setSharedGeminiKey(key.trim())
        LocalStore.logEvent("api_key_saved")
        flash()
    }
}

/** Shown when someone without the AI coach reaches for it (generating a
 *  session, the chat, "Build with coach"): the Pro offer. */
@Composable
fun ProSheet(onDismiss: () -> Unit) {
    CoachSheet(onDismiss, full = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Title("AI Coach", 26f)
            T("Planning sessions, the coach chat and reviews run on the AI coach. Saved workouts and everything you log stay free.", Theme.body(14.5f), Theme.muted)
            ProSection()
            if (Cloud.canSetGeminiKey && !Cloud.proActive) Disclosure("Or use your own Gemini key — free") { OwnKeyForm() }
        }
    }
}
