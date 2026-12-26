package com.expdeath.coach.sync

import android.content.Context
import android.content.Intent
import android.health.connect.HealthConnectManager
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import com.expdeath.coach.BuildConfig
import com.expdeath.coach.app.CoachApplication
import com.expdeath.coach.models.HealthRow
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.persistence.Defaults
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Helpers
import com.expdeath.coach.stats.fmt
import com.expdeath.coach.stats.rounded
import com.expdeath.coach.watchlink.WorkoutSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

/** Health Connect → the account's health rows — the Android twin of
 *  HealthKitSync.swift (which replaced the Gym Check-in Shortcut → GitHub
 *  health-inbox pipeline; the inbox is still drained, so both can run side
 *  by side).
 *
 *  Reads the same metrics per calendar day and writes them the way the rest
 *  of the system already understands: typed fields on the day's HealthRow
 *  (mergeHealth — never clobbers fields another source wrote) plus the same
 *  "HRVavg(ms): … SleepHrs: …" text the Shortcut produced, which pre-fills
 *  today's check-in (healthText-<date>) and feeds the AI. Health Connect's
 *  aggregates de-duplicate sources, and sleep intervals are merged — so a
 *  night recorded by both a watch and the phone counts once.
 *
 *  Differences from HealthKit, by necessity: HRV is RMSSD (Health Connect
 *  has no SDNN), and wrist temperature is skin temperature — read only
 *  when the watch reports its baseline, since Health Connect stores the
 *  night's change from it rather than the temperature itself.
 *
 *  Workouts go both ways: see HealthWorkouts. The COACH watch app's own
 *  recordings are filed here (saveWatchWorkout) — the Wear OS twin of the
 *  Apple Watch app saving its HKWorkout. */
object HealthConnectSync {
    private val ctx get() = CoachApplication.context

    val isAvailable: Boolean
        get() = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    /** Health Connect is on the device but needs installing/updating. */
    val needsUpdate: Boolean
        get() = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED

    internal val client: HealthConnectClient get() = HealthConnectClient.getOrCreate(ctx)

    /** Whether the permission sheet has been shown on this device. */
    var requested: Boolean
        get() = Defaults.string("healthconnect-requested") == "1"
        set(v) = Defaults.set(if (v) "1" else null, "healthconnect-requested")

    private val recordTypes: List<KClass<out Record>> = listOf(
        HeartRateVariabilityRmssdRecord::class, RestingHeartRateRecord::class, StepsRecord::class, Vo2MaxRecord::class,
        ActiveCaloriesBurnedRecord::class, ExerciseSessionRecord::class, DistanceRecord::class, RespiratoryRateRecord::class,
        WeightRecord::class, OxygenSaturationRecord::class, SleepSessionRecord::class, SkinTemperatureRecord::class,
        HeartRateRecord::class, // a workout's average
    )

    /** What a COACH watch workout writes on top of the session itself. */
    private val watchTypes: List<KClass<out Record>> = listOf(ActiveCaloriesBurnedRecord::class, HeartRateRecord::class)

    val permissions: Set<String> = recordTypes.map { HealthPermission.getReadPermission(it) }.toSet()
    val writeWorkouts: String = HealthPermission.getWritePermission(ExerciseSessionRecord::class)

    /** Everything asked for. Without the history permission Health Connect
     *  only shows the last 30 days; older versions of it don't have one. */
    val wanted: Set<String>
        get() = permissions + writeWorkouts +
            (if (historyAvailable) setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY) else emptySet()) +
            (if (BuildConfig.WATCH_APP) watchTypes.map { HealthPermission.getWritePermission(it) } else emptyList())

    /** Older versions of Health Connect only ever show the last 30 days. */
    val historyAvailable: Boolean
        get() = try {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        } catch (_: Exception) { false }

    /** Bump when the permission list grows: the next Connect asks again
     *  (Health Connect only shows what isn't granted yet). */
    private const val PERMISSIONS_VERSION = "3" // 3: all of the history, heart rate, saving workouts
    val newPermissions: Boolean get() = requested && Defaults.string("healthconnect-perms-version") != PERMISSIONS_VERSION

    /** MainActivity's permission launcher — set while the activity lives. */
    var launcher: ((Set<String>) -> Unit)? = null
    private var pending: CompletableDeferred<Set<String>>? = null

    /** Called by MainActivity with what the user granted. */
    fun onPermissionResult(granted: Set<String>) {
        pending?.complete(granted)
        pending = null
    }

    /** Shows Health Connect's permission screen. Returns true when anything was granted. */
    suspend fun requestAccess(): Boolean {
        if (!isAvailable) return false
        val launch = launcher ?: return false
        val d = CompletableDeferred<Set<String>>()
        pending = d
        launch(wanted)
        val granted = d.await()
        requested = true
        Defaults.set(PERMISSIONS_VERSION, "healthconnect-perms-version")
        return granted.isNotEmpty()
    }

    /** Health Connect's page with what COACH may read and save. */
    fun openAccess(ctx: Context) {
        val page = if (Build.VERSION.SDK_INT >= 34) Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME, ctx.packageName)
        else Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
        try { ctx.startActivity(page) } catch (_: Exception) {}
    }

    internal suspend fun granted(): Set<String> = try {
        if (!isAvailable) emptySet() else client.permissionController.getGrantedPermissions()
    } catch (e: CancellationException) { throw e } catch (_: Exception) { emptySet() }

    suspend fun grantedCount(): Int = granted().intersect(permissions).size

    /** The first day Health Connect shows; null: all of them. */
    internal fun readableFrom(granted: Set<String>): Instant? =
        if (HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted) null else startOf(LocalDate.now(Helpers.zone).minusDays(29))

    // ── Sync ─────────────────────────────────────────────────────

    /** Bump when how a day is read changes: the next sync re-reads every
     *  day in range once (not only missing ones), fixing stored rows. */
    private const val READ_VERSION = "2" // 2: skin temperature

    /** Today plus any of the last `days` days with no row yet. Returns how
     *  many days were written. */
    suspend fun sync(days: Int = 7): Int {
        if (!isAvailable || !requested || (Cloud.account == null && !Cloud.offline)) return 0
        if (grantedCount() == 0) return 0
        val reread = Defaults.string("healthconnect-read-version") != READ_VERSION
        val today = LocalDate.now(Helpers.zone)
        val have = LocalStore.backup.health.map { it.date }.toSet()
        var written = 0
        for (back in 0 until days) {
            val day = today.minusDays(back.toLong())
            val iso = day.toString()
            // past days: only fill gaps (a finished day doesn't change);
            // today: always refresh — steps/kcal keep climbing
            if (back > 0 && iso in have && !reread) continue
            val m = try { readDay(day) } catch (_: Exception) { continue }
            if (m.isEmpty) continue
            val text = m.shortcutText
            LocalStore.mergeHealth(HealthRow(
                date = iso, hrv = m.hrv, rhr = m.rhr, steps = m.steps, sleepH = m.sleepH, weightKg = m.weightKg,
                respRate = m.respRate, wristC = m.wristC, vo2max = m.vo2max, kcal = m.kcal,
                exerciseMin = m.exerciseMin, distKm = m.distKm, spo2 = m.spo2, raw = text.take(300),
            ))
            if (back == 0) Cloud.setState("healthText-$iso", JSONValue.Str(text))
            written += 1
        }
        if (reread && days >= 7) Defaults.set(READ_VERSION, "healthconnect-read-version")
        if (written > 0) LocalStore.logEvent("healthconnect_synced", mapOf("days" to JSONValue.Num(written.toDouble())))
        return written
    }

    // ── One day ──────────────────────────────────────────────────

    data class DayMetrics(
        val hrv: Double? = null, val rhr: Double? = null, val steps: Double? = null, val sleepH: Double? = null,
        val vo2max: Double? = null, val kcal: Double? = null, val exerciseMin: Double? = null, val distKm: Double? = null,
        val respRate: Double? = null, val wristC: Double? = null, val weightKg: Double? = null, val spo2: Double? = null,
    ) {
        val isEmpty: Boolean
            get() = listOf(hrv, rhr, steps, sleepH, vo2max, kcal, exerciseMin, distKm, respRate, wristC, weightKg, spo2).all { it == null }

        /** The Gym Check-in Shortcut's text format, so parseHealthNumbers
         *  (every app) reads it exactly like a Shortcut delivery. */
        val shortcutText: String
            get() {
                fun f(v: Double?, digits: Int = 1) = v?.let { fmt("%.${digits}f", it) } ?: ""
                return listOf(
                    "HRVavg(ms): ${f(hrv)}", "RHRavg(bpm): ${f(rhr)}", "StepsToday: ${f(steps, 0)}",
                    "SleepHrs: ${f(sleepH, 2)}", "VO2Max: ${f(vo2max)}", "ActiveKcal: ${f(kcal, 0)}",
                    "ExerciseMin: ${f(exerciseMin, 0)}", "DistanceKm: ${f(distKm, 2)}",
                    "RespRate(brpm): ${f(respRate)}", "WristTemp: ${f(wristC, 2)}",
                    weightKg?.let { "Weight ${fmt("%.1f", it)}kg" } ?: "",
                    spo2?.let { "SpO2 ${fmt("%.0f", it)}%" } ?: "",
                ).filter { !it.endsWith(": ") && it.isNotEmpty() }.joinToString(" ")
            }
    }

    private fun startOf(day: LocalDate): Instant = day.atStartOfDay(Helpers.zone).toInstant()

    private val dayMetrics: Map<KClass<out Record>, AggregateMetric<*>> = mapOf(
        StepsRecord::class to StepsRecord.COUNT_TOTAL,
        ActiveCaloriesBurnedRecord::class to ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
        DistanceRecord::class to DistanceRecord.DISTANCE_TOTAL,
        ExerciseSessionRecord::class to ExerciseSessionRecord.EXERCISE_DURATION_TOTAL,
        RestingHeartRateRecord::class to RestingHeartRateRecord.BPM_AVG,
        WeightRecord::class to WeightRecord.WEIGHT_AVG,
    )

    /** One metric that isn't allowed makes Health Connect refuse them all. */
    internal fun allowed(metrics: Map<KClass<out Record>, AggregateMetric<*>>, granted: Set<String>): Set<AggregateMetric<*>> =
        metrics.filterKeys { HealthPermission.getReadPermission(it) in granted }.values.toSet()

    private suspend fun <T : Record> records(type: KClass<T>, start: Instant, end: Instant): List<T> = try {
        val out = ArrayList<T>()
        var token: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.between(start, end), pageToken = token))
            out.addAll(r.records)
            token = r.pageToken
        } while (token != null)
        out
    } catch (_: Exception) { emptyList() }

    suspend fun readDay(day: LocalDate): DayMetrics {
        val start = startOf(day)
        val end = startOf(day.plusDays(1))
        val metrics = allowed(dayMetrics - WeightRecord::class, granted())
        val agg = if (metrics.isEmpty()) null else try {
            client.aggregate(AggregateRequest(metrics, TimeRangeFilter.between(start, end)))
        } catch (_: Exception) { null }

        val hrv = records(HeartRateVariabilityRmssdRecord::class, start, end).map { it.heartRateVariabilityMillis }.averageOrNull()
        val resp = records(RespiratoryRateRecord::class, start, end).map { it.rate }.averageOrNull()
        val spo2 = records(OxygenSaturationRecord::class, start, end).map { it.percentage.value }.averageOrNull()
        // VO₂max is measured every few days — the latest value up to this day
        val vo2 = records(Vo2MaxRecord::class, end.minusSeconds(30 * 86400L), end).maxByOrNull { it.time }?.vo2MillilitersPerMinuteKilogram
        val weight = records(WeightRecord::class, end.minusSeconds(86400L), end).maxByOrNull { it.time }?.weight?.inKilograms

        return DayMetrics(
            hrv = hrv,
            rhr = agg?.get(RestingHeartRateRecord.BPM_AVG)?.toDouble(),
            steps = agg?.get(StepsRecord.COUNT_TOTAL)?.toDouble()?.rounded(),
            kcal = agg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories?.takeIf { it > 0 },
            exerciseMin = agg?.get(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)?.toMillis()?.let { it / 60000.0 }?.takeIf { it > 0 },
            distKm = agg?.get(DistanceRecord.DISTANCE_TOTAL)?.inKilometers?.takeIf { it > 0 },
            respRate = resp,
            wristC = wristTemp(day),
            spo2 = spo2,
            vo2max = vo2,
            weightKg = weight,
            sleepH = sleepHours(day),
        )
    }

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    /** The night ending on this day, like HealthKit's sleeping wrist
     *  temperature: baseline + the night's average change, °C. */
    private suspend fun wristTemp(day: LocalDate): Double? {
        val dayStart = startOf(day)
        val nights = records(SkinTemperatureRecord::class, dayStart.minusSeconds(6 * 3600L), dayStart.plusSeconds(14 * 3600L))
            .mapNotNull(::nightTemp)
        return nights.averageOrNull()?.let { (it * 100).rounded() / 100 }
    }

    private fun nightTemp(r: SkinTemperatureRecord): Double? {
        val base = r.baseline?.inCelsius ?: return null
        return r.deltas.map { it.delta.inCelsius }.averageOrNull()?.let { base + it }
    }

    // ── All of it ────────────────────────────────────────────────

    /** `complete` is false when Health Connect stopped answering part-way
     *  (it limits how much an app may read in a quarter of an hour). */
    class History(val rows: List<HealthRow>, val complete: Boolean)

    /** Every day Health Connect has, oldest first: a year at a time, back
     *  to where two years in a row are empty. */
    internal suspend fun readHistory(granted: Set<String>): History = withContext(Dispatchers.Default) {
        val rows = HashMap<String, HealthRow>()
        val first = readableFrom(granted)?.atZone(Helpers.zone)?.toLocalDate()
        var to = LocalDate.now(Helpers.zone).plusDays(1)
        var complete = true
        var empty = 0
        while (empty < 2 && to.year > 2009 && (first == null || to > first)) {
            val from = to.minusYears(1).let { if (first != null && it < first) first else it }
            val before = rows.size
            if (!readDays(from, to, granted, rows)) { complete = false; break }
            empty = if (rows.size == before) empty + 1 else 0
            to = from
        }
        History(rows.values.sortedBy { it.date }, complete)
    }

    private class Mean { var sum = 0.0; var n = 0; fun add(v: Double) { sum += v; n += 1 } }

    /** One bucket per day for what Health Connect adds up itself; the rest
     *  is averaged here, a page at a time. False: it stopped answering. */
    private suspend fun readDays(from: LocalDate, to: LocalDate, granted: Set<String>, rows: HashMap<String, HealthRow>): Boolean {
        fun put(date: String, set: (HealthRow) -> HealthRow) { rows[date] = set(rows[date] ?: HealthRow(date)) }
        fun r2(v: Double) = (v * 100).rounded() / 100
        val zone = Helpers.zone
        val metrics = allowed(dayMetrics, granted)
        try {
            if (metrics.isNotEmpty()) {
                val days = client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(
                    metrics, TimeRangeFilter.between(from.atStartOfDay(), to.atStartOfDay()), Period.ofDays(1),
                ))
                for (d in days) {
                    val v = d.result
                    val row = HealthRow(
                        date = d.startTime.toLocalDate().toString(),
                        steps = v[StepsRecord.COUNT_TOTAL]?.toDouble(),
                        kcal = v[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.rounded()?.takeIf { it > 0 },
                        exerciseMin = v[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.toMillis()?.let { (it / 60000.0).rounded() }?.takeIf { it > 0 },
                        distKm = v[DistanceRecord.DISTANCE_TOTAL]?.inKilometers?.let(::r2)?.takeIf { it > 0 },
                        rhr = v[RestingHeartRateRecord.BPM_AVG]?.toDouble(),
                        weightKg = v[WeightRecord.WEIGHT_AVG]?.inKilograms?.let(::r2),
                    )
                    if (row.hasMetrics) put(row.date) { it.patchedWith(row) }
                }
            }
            suspend fun <T : Record> mean(type: KClass<T>, value: (T) -> Pair<Instant, Double>, set: HealthRow.(Double) -> HealthRow) {
                val byDay = HashMap<String, Mean>()
                pages(type, startOf(from), startOf(to), granted) { r ->
                    val (at, v) = value(r)
                    byDay.getOrPut(at.atZone(zone).toLocalDate().toString()) { Mean() }.add(v)
                }
                for ((d, m) in byDay) put(d) { it.set(r2(m.sum / m.n)) }
            }
            mean(HeartRateVariabilityRmssdRecord::class, { it.time to it.heartRateVariabilityMillis }) { copy(hrv = it) }
            mean(RespiratoryRateRecord::class, { it.time to it.rate }) { copy(respRate = it) }
            mean(OxygenSaturationRecord::class, { it.time to it.percentage.value }) { copy(spo2 = it) }
            mean(Vo2MaxRecord::class, { it.time to it.vo2MillilitersPerMinuteKilogram }) { copy(vo2max = it) }

            val asleep = ArrayList<Pair<Long, Long>>()
            pages(SleepSessionRecord::class, startOf(from).minusSeconds(6 * 3600L), startOf(to), granted) { s ->
                for ((a, b) in asleepParts(s)) asleep.add(a.toEpochMilli() to b.toEpochMilli())
            }
            for ((d, h) in HealthDays.nights(asleep)) if (h > 0 && d >= from.toString() && d < to.toString()) put(d) { it.copy(sleepH = r2(h)) }

            val skin = HashMap<String, Mean>()
            pages(SkinTemperatureRecord::class, startOf(from).minusSeconds(6 * 3600L), startOf(to), granted) { r ->
                val t = r.startTime.atZone(zone).plusHours(6)
                val c = nightTemp(r)
                if (c != null && t.hour < 20) skin.getOrPut(t.toLocalDate().toString()) { Mean() }.add(c)
            }
            for ((d, m) in skin) if (d >= from.toString() && d < to.toString()) put(d) { it.copy(wristC = r2(m.sum / m.n)) }
            return true
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return false }
    }

    /** Every record of one kind, 5,000 at a time (the most Health Connect
     *  hands out at once) without keeping them all. Nothing when this phone
     *  or the person doesn't allow the kind. */
    private suspend fun <T : Record> pages(type: KClass<T>, start: Instant, end: Instant, granted: Set<String>, each: (T) -> Unit) {
        if (HealthPermission.getReadPermission(type) !in granted) return
        var token: String? = null
        do {
            val r = try {
                client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.between(start, end), pageSize = 5000, pageToken = token))
            } catch (_: SecurityException) { return } catch (_: UnsupportedOperationException) { return }
            r.records.forEach(each)
            token = r.pageToken
        } while (token != null)
    }

    // ── Watch workouts ───────────────────────────────────────────

    /** Health Connect's activity for a COACH session type. */
    internal fun exerciseType(sessionType: String): Int = when (sessionType.lowercase()) {
        "run" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
        "cycle" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
        "walk" -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
        "hike" -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
        "stretch & mobility", "active recovery" -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING
        "cardio" -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        else -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
    }

    /** Files a workout the COACH watch app recorded — session, energy and
     *  heart rate, each only when that write is allowed. The client ids
     *  make a redelivered summary overwrite itself, not duplicate. Then
     *  today's row is re-read, so the workout's minutes and energy count. */
    suspend fun saveWatchWorkout(w: WorkoutSummary, title: String): Boolean {
        if (!isAvailable || w.end <= w.start) return false
        val granted = try { client.permissionController.getGrantedPermissions() } catch (_: Exception) { return false }
        fun can(type: KClass<out Record>) = HealthPermission.getWritePermission(type) in granted
        if (!can(ExerciseSessionRecord::class)) return false
        val start = Instant.ofEpochMilli(w.start)
        val end = Instant.ofEpochMilli(w.end)
        val zone = ZoneId.systemDefault().rules.getOffset(start)
        fun meta(kind: String) = Metadata.activelyRecorded(Device(type = Device.TYPE_WATCH), "coach-watch-$kind-${w.start}", 1)
        val out = mutableListOf<Record>(
            ExerciseSessionRecord(
                startTime = start, startZoneOffset = zone, endTime = end, endZoneOffset = zone,
                metadata = meta("session"), exerciseType = exerciseType(w.type), title = title,
            ),
        )
        val kcal = w.kcal
        if (kcal != null && kcal > 0 && can(ActiveCaloriesBurnedRecord::class)) {
            out.add(ActiveCaloriesBurnedRecord(start, zone, end, zone, Energy.kilocalories(kcal), meta("kcal")))
        }
        val samples = w.hr.filter { (t, bpm) -> t in w.start..w.end && bpm in 1..300 }
            .map { (t, bpm) -> HeartRateRecord.Sample(Instant.ofEpochMilli(t), bpm.toLong()) }
        if (samples.isNotEmpty() && can(HeartRateRecord::class)) {
            out.add(HeartRateRecord(start, zone, end, zone, samples, meta("hr")))
        }
        return try {
            client.insertRecords(out)
            LocalStore.logEvent("watch_workout_saved", mapOf("minutes" to JSONValue.Num(((w.end - w.start) / 60000).toDouble())))
            sync(1)
            true
        } catch (_: Exception) { false }
    }

    private val asleepStages = setOf(
        SleepSessionRecord.STAGE_TYPE_SLEEPING, SleepSessionRecord.STAGE_TYPE_LIGHT,
        SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_REM,
    )

    /** A session without stages counts as asleep throughout. */
    private fun asleepParts(s: SleepSessionRecord): List<Pair<Instant, Instant>> =
        if (s.stages.isEmpty()) listOf(s.startTime to s.endTime) else s.stages.filter { it.stage in asleepStages }.map { it.startTime to it.endTime }

    /** The night ending on this day: asleep intervals between 18:00 the
     *  evening before and 14:00 this day, from every source, merged so
     *  watch + phone overlap is counted once. */
    private suspend fun sleepHours(day: LocalDate): Double? {
        val dayStart = startOf(day)
        val start = dayStart.minusSeconds(6 * 3600L)
        val end = dayStart.plusSeconds(14 * 3600L)
        val intervals = ArrayList<Pair<Instant, Instant>>()
        for (s in records(SleepSessionRecord::class, start, end)) {
            for ((a, b) in asleepParts(s)) intervals.add(maxOf(a, start) to minOf(b, end))
        }
        val hours = mergedDurationSec(intervals.map { it.first.toEpochMilli() / 1000.0 to it.second.toEpochMilli() / 1000.0 }) / 3600
        return if (hours > 0) (hours * 100).rounded() / 100 else null
    }

    /** Total seconds covered by possibly-overlapping (start, end) intervals. */
    fun mergedDurationSec(intervals: List<Pair<Double, Double>>): Double {
        var total = 0.0
        var cur: Pair<Double, Double>? = null
        for (iv in intervals.sortedBy { it.first }) {
            if (iv.second - iv.first <= 0) continue
            val c = cur
            if (c != null && iv.first <= c.second) {
                cur = c.first to maxOf(c.second, iv.second)
            } else {
                if (c != null) total += c.second - c.first
                cur = iv
            }
        }
        return total + (cur?.let { it.second - it.first } ?: 0.0)
    }
}
