package com.expdeath.coach.sync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.expdeath.coach.BuildConfig
import com.expdeath.coach.app.CoachApplication
import com.expdeath.coach.models.HealthRow
import com.expdeath.coach.models.JSONValue
import com.expdeath.coach.models.Session
import com.expdeath.coach.models.jobj
import com.expdeath.coach.models.lenientBool
import com.expdeath.coach.models.lenientInt
import com.expdeath.coach.models.lenientString
import com.expdeath.coach.persistence.Defaults
import com.expdeath.coach.persistence.LocalStore
import com.expdeath.coach.stats.Helpers
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Workouts between Health Connect and COACH, both ways, plus the daily
 *  numbers from before COACH was connected (decided 2026-12-26: all of the
 *  history, everything counts, old COACH workouts included). Port of
 *  HealthWorkouts.swift.
 *
 *   Health Connect → COACH: a workout recorded elsewhere (a watch,
 *   Strava…) becomes a session named by its start time, so it can only
 *   ever arrive once, and one deleted in COACH stays deleted. One that is
 *   really a session logged in COACH isn't added: its measured energy and
 *   heart rate go onto that session instead.
 *
 *   COACH → Health Connect: finished sessions with a known length that it
 *   doesn't already have. No energy is written: COACH only estimates it.
 *
 *  The decisions are in `WorkoutMatch`. Main thread only. */
object HealthWorkouts {
    /** Totals, not what the last run added: a second sync adds nothing. */
    data class Result(
        val imported: Int = 0, val exported: Int = 0, val days: Int = 0,
        /** workouts beyond `MAX_IMPORT`, not added */
        val leftOut: Int = 0,
        /** Health Connect is open to COACH only from this day on */
        val from: String? = null,
        /** it stopped answering part-way: the rest comes the next time COACH opens */
        val unfinished: Boolean = false,
        val tries: Int = 0,
    ) {
        fun toJson(): JSONValue = jobj {
            put("imported", imported); put("exported", exported); put("days", days); put("leftOut", leftOut)
            putIfPresent("from", from); put("unfinished", unfinished); put("tries", tries)
        }

        companion object {
            fun fromJson(v: JSONValue?): Result? {
                val c = v?.obj ?: return null
                return Result(
                    c.lenientInt("imported") ?: 0, c.lenientInt("exported") ?: 0, c.lenientInt("days") ?: 0, c.lenientInt("leftOut") ?: 0,
                    c.lenientString("from"), c.lenientBool("unfinished") ?: false, c.lenientInt("tries") ?: 0,
                )
            }
        }
    }

    private const val ACCOUNT = "health-workouts-account"
    private const val RESULT = "health-full-result"

    /** More than this and the newest are kept: every session is loaded
     *  whenever the app opens. */
    const val MAX_IMPORT = 1500

    var busy by mutableStateOf(false)
        private set

    private val lastState by lazy { mutableStateOf(Defaults.string(RESULT)?.let { Result.fromJson(JSONValue.parse(it)) }) }

    /** What the last full sync did, for Settings. */
    var last: Result?
        get() = lastState.value
        private set(v) {
            lastState.value = v
            Defaults.set(v?.toJson()?.toJsonString(), RESULT)
        }

    /** Turned on for this account on this phone (one Health Connect, one account). */
    var isOn: Boolean
        get() = busy.let { Cloud.account != null && Defaults.string(ACCOUNT) == Cloud.account?.accountId }
        set(on) {
            // another account starts from nothing
            if (on && Defaults.string(ACCOUNT) != Cloud.account?.accountId) last = null
            Defaults.set(if (on) Cloud.account?.accountId else null, ACCOUNT)
        }

    private val client get() = HealthConnectSync.client

    // ── Sync ─────────────────────────────────────────────────────

    /** Everything Health Connect has: the daily numbers, then all
     *  workouts. Null when it couldn't be read. */
    suspend fun syncAll(): Result? {
        if (!isOn || !HealthConnectSync.isAvailable || busy) return last
        busy = true
        try {
            val account = Cloud.account?.accountId
            val granted = HealthConnectSync.granted()
            val history = HealthConnectSync.readHistory(granted)
            if (Cloud.account?.accountId != account) return null // signed out meanwhile
            storeHistory(history.rows)
            val since = HealthConnectSync.readableFrom(granted)
            val w = syncWorkouts(since, granted) ?: return null
            val unfinished = !history.complete || w.waiting > 0
            val r = Result(
                imported = w.imported, exported = w.exported, days = history.rows.size, leftOut = w.leftOut,
                from = since?.atZone(Helpers.zone)?.toLocalDate()?.toString(),
                unfinished = unfinished, tries = if (unfinished) (last?.tries ?: 0) + 1 else 0,
            )
            last = r
            LocalStore.logEvent("health_full_sync", mapOf(
                "days" to JSONValue.Num(r.days.toDouble()), "imported" to JSONValue.Num(r.imported.toDouble()), "exported" to JSONValue.Num(r.exported.toDouble()),
            ))
            return r
        } finally { busy = false }
    }

    /** Each time the app opens: the last 30 days (or everything, if the
     *  first full sync never finished). */
    suspend fun sync() {
        if (!isOn || !HealthConnectSync.isAvailable || busy) return
        val r = last
        if (r == null || (r.unfinished && r.tries < 4)) { syncAll(); return }
        busy = true
        try {
            val granted = HealthConnectSync.granted()
            val month = Instant.now().minus(30, ChronoUnit.DAYS)
            val w = syncWorkouts(maxOf(month, HealthConnectSync.readableFrom(granted) ?: month), granted) ?: return
            val now = last ?: return
            if (w.imported > 0 || w.new > 0) last = now.copy(imported = w.imported, exported = now.exported + w.new)
        } finally { busy = false }
    }

    private class Counts(val imported: Int, val exported: Int, val leftOut: Int, val new: Int, val waiting: Int)

    private suspend fun match(items: List<WorkoutMatch.Item>, since: Instant?): WorkoutMatch.Outcome {
        val backup = LocalStore.backup
        val current = Cloud.stateValue("today")?.let { Session.fromJson(it) }?.takeIf { !it.finished }
        return withContext(Dispatchers.Default) {
            WorkoutMatch.plan(items, backup.sessions, current, backup.deletedIds.mapTo(HashSet()) { it.id }, since?.toEpochMilli(), MAX_IMPORT)
        }
    }

    private suspend fun syncWorkouts(since: Instant?, granted: Set<String>): Counts? {
        val account = Cloud.account?.accountId
        // null = it couldn't be read: change nothing
        val found = workouts(since) ?: return null
        // energy, heart rate and distance take a question per workout: only for the ones that need them
        val items = numbers(found, match(found, since).wants, granted)
        if (Cloud.account?.accountId != account) return null
        val p = match(items, since)
        LocalStore.add(p.add)
        for (e in p.enrich) {
            // (as it is now: it may have been edited while Health Connect was being read)
            val s = LocalStore.backup.sessions.firstOrNull { it.id == e.id && it.kcal == null } ?: continue
            LocalStore.upsert(s.copy(kcal = e.kcal, avgHr = s.avgHr ?: e.avgHr))
        }
        p.dropImported.forEach { LocalStore.hardDelete(it) }
        if (p.add.isNotEmpty() || p.enrich.isNotEmpty() || p.dropImported.isNotEmpty()) Cloud.onChange?.invoke("sessions")

        val inCoach = LocalStore.backup.sessions.count { it.isFromHealth }
        if (HealthConnectSync.writeWorkouts !in granted) return Counts(inCoach, p.known, p.leftOut, 0, p.waiting)
        if (p.removeFromHealth.isNotEmpty()) delete(uids = p.removeFromHealth.toList())
        val new = save(p.export)
        return Counts(inCoach, p.known + new, p.leftOut, new, p.waiting)
    }

    /** Deleted in COACH: take back the copies COACH put in Health Connect. */
    suspend fun removeCopies(sessionIds: List<String>) {
        if (sessionIds.isEmpty() || !isOn || !HealthConnectSync.isAvailable) return
        if (HealthConnectSync.writeWorkouts !in HealthConnectSync.granted()) return
        delete(clientIds = sessionIds.map { PREFIX + it })
    }

    // ── Daily numbers ────────────────────────────────────────────

    /** The last year as day rows (what Progress can show); older years as
     *  one compact document each. */
    private suspend fun storeHistory(rows: List<HealthRow>) {
        val split = Helpers.daysAgoStr(365)
        val today = Helpers.todayStr()
        LocalStore.fillHealth(rows.filter { it.date >= split && it.date < today })
        val years = withContext(Dispatchers.Default) { HealthDays.archives(rows.filter { it.date < split }) }
        for ((year, text) in years) {
            val key = "healthArchive-$year"
            if (Cloud.stateValue(key)?.string != text) Cloud.setState(key, JSONValue.Str(text), notify = false)
        }
    }

    // ── Health Connect ───────────────────────────────────────────

    /** The id COACH's copies carry; the watch app's recordings start with
     *  "coach-watch-" (HealthConnectSync.saveWatchWorkout). */
    private const val PREFIX = "coach-"
    private const val WATCH_PREFIX = "coach-watch-"
    /** debug builds only: written by DebugSeed, but treated as another app's */
    const val DEBUG_PREFIX = "debug-"

    private suspend fun workouts(since: Instant?): List<WorkoutMatch.Item>? = try {
        val out = ArrayList<WorkoutMatch.Item>()
        var token: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(
                ExerciseSessionRecord::class, TimeRangeFilter.between(since ?: Instant.EPOCH, Instant.now().plusSeconds(60)), pageToken = token,
            ))
            r.records.mapTo(out, ::item)
            token = r.pageToken
        } while (token != null)
        out
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private val wearables = setOf(Device.TYPE_WATCH, Device.TYPE_FITNESS_BAND, Device.TYPE_RING, Device.TYPE_CHEST_STRAP)

    private fun item(r: ExerciseSessionRecord): WorkoutMatch.Item {
        val kind = WorkoutMatch.kind(r.exerciseType)
        val m = r.metadata
        val id = m.clientRecordId.orEmpty()
        val ours = m.dataOrigin.packageName == CoachApplication.context.packageName && !(BuildConfig.DEBUG && id.startsWith(DEBUG_PREFIX))
        val paused = r.segments.filter { it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE }.sumOf { it.endTime.toEpochMilli() - it.startTime.toEpochMilli() }
        val start = r.startTime.toEpochMilli()
        val end = r.endTime.toEpochMilli()
        return WorkoutMatch.Item(
            uid = m.id, start = start, end = end, minutes = (end - start - paused) / 60_000.0, type = kind.type, name = kind.name,
            source = appName(m.dataOrigin.packageName) ?: m.device?.model.orEmpty(),
            rank = when {
                ours || m.device?.type in wearables -> 0
                m.recordingMethod == Metadata.RECORDING_METHOD_MANUAL_ENTRY -> 2
                else -> 1
            },
            fromCoach = ours,
            sessionId = id.takeIf { ours && it.startsWith(PREFIX) && !it.startsWith(WATCH_PREFIX) }?.removePrefix(PREFIX),
            travels = kind.travels,
        )
    }

    private val appNames = HashMap<String, String?>()

    /** (the manifest's <queries> let COACH see apps that use Health Connect) */
    private fun appName(pkg: String): String? = appNames.getOrPut(pkg) {
        val pm = CoachApplication.context.packageManager
        try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { null }
    }

    /** What was measured during each of these workouts, a few at a time. */
    private suspend fun numbers(items: List<WorkoutMatch.Item>, wants: Set<String>, granted: Set<String>): List<WorkoutMatch.Item> = coroutineScope {
        val metrics = mapOf<KClass<out Record>, AggregateMetric<*>>(
            ActiveCaloriesBurnedRecord::class to ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
            HeartRateRecord::class to HeartRateRecord.BPM_AVG,
            DistanceRecord::class to DistanceRecord.DISTANCE_TOTAL,
        )
        val gate = Semaphore(4)
        items.map { i ->
            async {
                val ask = HealthConnectSync.allowed(if (i.travels) metrics else metrics - DistanceRecord::class, granted)
                if (i.uid !in wants || ask.isEmpty()) return@async i
                gate.withPermit {
                    repeat(2) { n ->
                        try {
                            val v = client.aggregate(AggregateRequest(ask, TimeRangeFilter.between(Instant.ofEpochMilli(i.start), Instant.ofEpochMilli(i.end))))
                            return@async i.copy(
                                kcal = v[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories,
                                heartRate = v[HeartRateRecord.BPM_AVG]?.toDouble(),
                                km = v[DistanceRecord.DISTANCE_TOTAL]?.inKilometers,
                            )
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { if (n == 0) delay(400) }
                    }
                }
                i.copy(waiting = true)
            }
        }.awaitAll()
    }

    /** Returns how many were saved. */
    private suspend fun save(list: List<WorkoutMatch.Export>): Int {
        val account = Cloud.account?.accountId
        var n = 0
        for (part in list.chunked(200)) {
            if (Cloud.account?.accountId != account) break
            try {
                client.insertRecords(part.map { e ->
                    val start = Instant.ofEpochMilli(e.start)
                    val end = Instant.ofEpochMilli(e.end)
                    ExerciseSessionRecord(
                        startTime = start, startZoneOffset = Helpers.zone.rules.getOffset(start), endTime = end, endZoneOffset = Helpers.zone.rules.getOffset(end),
                        // (the same id again replaces the first copy, never doubles it)
                        metadata = Metadata.manualEntry(clientRecordId = PREFIX + e.sessionId, clientRecordVersion = 1),
                        exerciseType = HealthConnectSync.exerciseType(e.type), title = "COACH · ${e.type}",
                    )
                })
                n += part.size
            } catch (e: CancellationException) { throw e } catch (_: Exception) { break }
        }
        return n
    }

    private suspend fun delete(uids: List<String> = emptyList(), clientIds: List<String> = emptyList()) {
        for (part in uids.chunked(500)) quietly { client.deleteRecords(ExerciseSessionRecord::class, part, emptyList()) }
        for (part in clientIds.chunked(500)) quietly { client.deleteRecords(ExerciseSessionRecord::class, emptyList(), part) }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }
}
