package dev.heartline.app.health

import dev.heartline.app.ActivityDayUi
import dev.heartline.app.HealthDayUi
import dev.heartline.app.HrPoint
import dev.heartline.app.MinuteState
import dev.heartline.app.MinuteUi
import dev.heartline.app.ProfileUi
import dev.heartline.app.RoutePoint
import dev.heartline.app.SeriesPoint
import dev.heartline.app.StepsUi
import dev.heartline.app.TodayUi
import dev.heartline.app.TrendsUi
import dev.heartline.app.WorkoutUi
import dev.heartline.app.capture.GYM_LOG_KEY
import dev.heartline.app.capture.LoggedSet
import dev.heartline.app.capture.StoredWorkoutDetail
import dev.heartline.app.capture.gaitWorkout
import dev.heartline.app.capture.gpsCheck
import dev.heartline.app.capture.gymLogFromJson
import dev.heartline.app.capture.learnedStepLengths
import dev.heartline.app.capture.loggedSpans
import dev.heartline.app.capture.profileMaxHr
import dev.heartline.app.capture.storedWorkoutDetails
import dev.heartline.app.capture.treadmillEfforts
import dev.heartline.app.capture.watchRefs
import dev.heartline.app.capture.withWorkoutDetail
import dev.heartline.app.capture.workoutGait
import dev.heartline.app.kept
import dev.heartline.app.perfLog
import dev.heartline.app.rows
import dev.heartline.app.throttleLatest
import dev.heartline.app.ui
import dev.heartline.BuildConfig
import dev.heartline.analytics.*
import dev.heartline.data.AppSettings
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.model.ActivityRow
import dev.heartline.data.model.Workout
import dev.heartline.protocol.StepsNow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.round

private typealias StoredProfile = dev.heartline.data.model.Profile

/**
 * Everything worked out from the stored minutes and readings: Today, the trends and each day's pages.
 *
 * The last 40 days are read once and kept, and a sync only tops them up. Each day's page is worked out from that day and
 * the one before, once for every page showing it. [phoneTrack] is the phone's own GPS over a stretch of time, when a
 * capture recorded it.
 */
internal class Figures(
    private val scope: CoroutineScope, private val db: HeartlineDatabase, private val settings: AppSettings,
    private val friends: StateFlow<Friends>, private val steps: StateFlow<StepsUi?>,
    /** Where the last figures are kept between starts. */ private val kept: File,
    private val phoneTrack: suspend (start: Long, end: Long) -> List<RoutePoint>,
) {
    val today = MutableStateFlow<TodayUi?>(null)
    val trends = MutableStateFlow<TrendsUi?>(null)
    /** When you usually sleep, so every page picks the same night; null until the daily figures are in. */
    private val sleepHabit = MutableStateFlow<SleepHabit?>(null)
    /** Read each time: the phone's time zone can change while the app runs (travel), and "today" must follow it. */
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun start() { scope.launch(Dispatchers.Default) {
        launch { val began = System.nanoTime(); readKept()?.let { (t, tr) -> today.compareAndSet(null, t); trends.compareAndSet(null, tr); perfLog("kept figures", began, always = true) } }
        // The habit found last time, so the day's pages don't start with a guess and work everything out again.
        db.meta.get(HABIT_KEY)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { (start, length) -> sleepHabit.value = SleepHabit(start, length) }
        observeDaily()
    } }

    // ---- Today and the trends, from the last 40 days ----

    private suspend fun observeDaily() {
        val from = LocalDate.now(zone).minusDays(DAYS).atStartOfDay(zone).toEpochSecond()
        // The clock only moves "today" along; new data wakes it at once. A sync writes in many small batches, so the
        // 40-day sums are worked out at most every 5 s while one runs, not once per batch.
        val tick = flow { while (currentCoroutineContext().isActive) { emit(ZonedDateTime.now(zone)); delay(5 * 60_000L) } }
        combine(db.activity.observeSince(from.toDouble()).throttleLatest(5_000), db.health.observeSince(from.toDouble(), READ_EXTRA).throttleLatest(5_000),
            db.insights.observeAll(), settings.profile, tick.combine(friends) { now, f -> now to f }) { rows, readings, insights, p, (now, f) ->
            val began = System.nanoTime()
            daily(from, rows, readings, insights, p, now, f).also { perfLog("observeDaily", began) }
        }.collect { (t, tr) -> today.value = t; trends.value = tr; writeKept(t, tr) }
    }

    // ---- The last figures, so the app opens on today's numbers while the new ones are worked out ----

    /** They hold for one day and one version of the app: another may have changed the classes they are stored as. */
    private fun keptFor() = "${LocalDate.now(zone)} ${BuildConfig.VERSION_CODE}"

    private fun readKept(): Pair<TodayUi, TrendsUi>? = runCatching {
        ObjectInputStream(kept.inputStream().buffered()).use { if (it.readUTF() != keptFor()) null else it.readObject() as TodayUi to it.readObject() as TrendsUi }
    }.getOrNull()

    private fun writeKept(t: TodayUi, tr: TrendsUi) {
        val part = File(kept.path + ".part")
        runCatching { ObjectOutputStream(part.outputStream().buffered()).use { it.writeUTF(keptFor()); it.writeObject(t); it.writeObject(tr) }; part.renameTo(kept) }
            .onFailure { android.util.Log.w("Heartline", "keeping the figures", it); part.delete() }
    }

    private suspend fun daily(from: Long, rows: List<ActivityRow>, readings: List<dev.heartline.data.model.HealthPoint>, insights: List<dev.heartline.data.model.InsightSession>,
                              p: StoredProfile, now: ZonedDateTime, f: Friends): Pair<TodayUi, TrendsUi> = coroutineScope {
        val profile = p.forAnalytics()
        val workouts = async { workoutFigures(from.toDouble(), f) }
        val previousKind = db.activity.prevKind(from.toDouble())
        val minutes = analyticsMinutes(friendFree(rows, f, previousKind), previousKind)
        sleepHabitOf(minutes, zone).let { habit ->
            if (sleepHabit.value != habit) { sleepHabit.value = habit; db.meta.set(HABIT_KEY, "${habit.startMin},${habit.lengthMin}") }
        }
        val values = dailyValues(ownHealth(readings, f, zone), minutes)
        val checks = insights.filter { i -> i.start?.let { !f.covers(it.toLong()) } ?: true }
            .mapNotNull { i -> i.start?.let { CheckSummary(it, i.rmssd, i.hr, i.quality ?: 0.0, i.usableS ?: 0.0, i.rhythm) } }
        val w = workouts.await()
        val result = computeDaily(minutes, values, checks, profile, 28, now, workouts = w.spans + loggedSpans(w.log))
        // Workout captures score their load against the same resting heart rate, so it is kept for them.
        result.trends.hrRestUsed?.let { round(it).toInt().toString() }?.let { keep(dev.heartline.service.capture.HR_REST_KEY, it) }
        // VO2max: outdoor runs and walks when there are any, else the heart-rate estimate from awake resting heart rate.
        val awakeRest = result.days.takeLast(7).mapNotNull { it.awakeRestingHr }.takeIf { it.isNotEmpty() }?.average()
        val vo2 = vo2max(w.efforts, now.toEpochSecond(), awakeRest, maxHeartRate(profile), profile.sex, treadmill = treadmillEfforts(w.log, watchRefs(w.rows), zone))
        // Health age, and this week's value kept for its weekly line.
        val age = runCatching { healthAgeFrom(result, minutes, vo2, profile, strengthSpansOf(w.rows) + loggedSpans(w.log), now.toLocalDate(), zone) }
            .onFailure { android.util.Log.w("Heartline", "health age", it) }.getOrNull()
        val kept = db.meta.get(HEALTH_AGE_WEEKS_KEY)
        val weeks = age?.let { withThisWeek(kept, now.toLocalDate(), it.healthAge) }?.also { keep(HEALTH_AGE_WEEKS_KEY, it) } ?: kept
        result.todayUi(now.toLocalDate()) to result.trendsUi(healthByDay(values, zone = zone)).copy(vo2max = vo2.value, fitnessAge = vo2.fitnessAge,
            hrRest = result.trends.hrRestUsed, healthAge = age, healthAgeWeeks = healthAgeWeeks(weeks),
            vo2FromWorkouts = vo2.fromWorkouts, vo2StandIn = vo2.fromHeartRates, vo2Used = vo2.used, vo2Skipped = skippedNotes(vo2.skipped))
    }

    /** Stores [value] unless it is there already: a write wakes everyone watching the key. */
    private suspend fun keep(key: String, value: String) { if (db.meta.get(key) != value) db.meta.set(key, value) }

    /** The readings the daily figures count: skin temperature only when it is one, and oxygen without pressure on the sensor. */
    private fun dailyValues(readings: List<dev.heartline.data.model.HealthPoint>, minutes: List<MinuteSample>): List<HealthValue> {
        val warmth = ArrayList<TempReading>(); val oxygen = ArrayList<DayHealthValue>()
        for (r in readings) { val v = r.value ?: continue
            when (r.type) { "temperature" -> warmth += TempReading(r.ts, v, sensor2(r.extra)); "spo2_sleep" -> oxygen += DayHealthValue(r.type, r.ts, v, r.extra) }
        }
        val hrMinutes = HashSet<Long>(minutes.size * 2).apply { for (m in minutes) if (m.hr != null && m.hr!! in 30..220) add(m.ts / 60) }
        val pressed = cleanSleepSpo2(oxygen, minutes).second.mapTo(HashSet()) { it.ts }
        val values = ArrayList<HealthValue>(readings.size)
        for (r in readings) { val v = r.value ?: continue
            if (r.type != "temperature" && !(r.type == "spo2_sleep" && r.ts in pressed)) values += HealthValue(r.type, r.ts, v)
        }
        skinTemperatures(warmth, hrMinutes).mapTo(values) { HealthValue("temperature", it.ts, it.value) }
        return values
    }

    private class WorkoutFigures(val rows: List<Workout>, val log: List<LoggedSet>, val efforts: List<WorkoutEffort>, val spans: List<Pair<Long, Long>>)

    private suspend fun workoutFigures(from: Double, f: Friends): WorkoutFigures {
        val rows = db.health.workouts(from).filter { !f.dropsWorkout(it.start) }
        val data = rows.mapNotNull { w -> runCatching { JSONObject(w.data) }.getOrNull()?.let { w to it } }
        // Runs and walks: how much of the distance was run, from the watch's per-second cadence, so a run-walk's VO2max
        // costs its walks as walking.
        val onFoot = data.filter { (_, j) -> gaitWorkout(j.optString("type")) }.mapTo(HashSet()) { it.first.start }
        val (details, lengths) = if (onFoot.isEmpty()) NO_DETAILS else workoutDetails.first()
        fun runShare(start: Long, durationS: Int): Double? {
            val d = details[start]?.details ?: return null
            if (d.cadence.size < 60) return null
            val g = workoutGait(d.cadence, d.speedMs, d.strideCm, d.hr, durationS) ?: return null
            val run = g.runDistanceM ?: return null; val walk = g.walkDistanceM ?: return null
            return if (run + walk >= 500) run / (run + walk) else null
        }
        val efforts = data.map { (w, j) ->
            val start = j.optLong("start", w.start); val type = j.optString("type")
            val activeS = j.optInt("active_s", j.optInt("duration_s")); val durationS = j.optInt("duration_s", j.optInt("active_s"))
            val distance = j.optInt("distance_m").takeIf { it > 0 }
            WorkoutEffort(start, type, activeS, distance, j.optInt("avg_hr").takeIf { it > 0 }, if (w.start in onFoot) runShare(start, durationS) else null,
                gpsWandered = details[start]?.gpsCheck(type, durationS, distance, j.optInt("steps").takeIf { it > 0 }, lengths) != null) to (start to j.optLong("end", w.start))
        }
        return WorkoutFigures(rows, gymLogFromJson(db.meta.get(GYM_LOG_KEY)), efforts.map { it.first }, efforts.map { it.second })
    }

    /** Runs, walks and treadmill sessions that didn't qualify for VO2max say why; other workouts (gym and so on) are just counted. */
    private fun skippedNotes(skipped: List<Pair<WorkoutEffort, String>>): List<String> {
        val (paced, others) = skipped.partition { it.first.type in PACED }
        val day = DateTimeFormatter.ofPattern("d MMM")
        return paced.map { (w, why) -> "${w.type.lowercase()} on ${Instant.ofEpochSecond(w.start).atZone(zone).toLocalDate().format(day)}: $why" } +
            listOfNotNull(others.size.takeIf { it > 0 }?.let { "$it gym and other workouts, which have no pace to measure" })
    }

    /**
     * Every watch workout's stored details, parsed once for all days and again only when a new transfer arrives, with
     * the step lengths learnt from the ones whose GPS held (to check the others' distance against their steps).
     */
    private val workoutDetails = db.health.observeRawFetches(setOf("workouts", "workout_details"))
        .map { fetches -> val began = System.nanoTime(); storedWorkoutDetails(fetches).let { it to learnedStepLengths(it) }.also { perfLog("workout details", began) } }
        .flowOn(Dispatchers.Default).shareIn(scope, SharingStarted.WhileSubscribed(30_000), 1)

    // ---- One day ----

    /** A day's minutes and the night before it, the part both kinds of day page start from. */
    private class Stretch(val day: List<MinuteUi>, val minutes: List<MinuteSample>, val result: DayResult?)

    private val stretches = ConcurrentHashMap<LocalDate, Flow<Stretch>>()
    private val healthDays = ConcurrentHashMap<LocalDate, Flow<HealthDayUi>>()
    private val activityDays = ConcurrentHashMap<LocalDate, Flow<ActivityDayUi>>()

    /** Shared by every page showing the same thing, and kept for a while after the last one closes, so going back and forth doesn't start again. */
    private fun <T> Flow<T>.shared(): Flow<T> = flowOn(Dispatchers.Default).shareIn(scope, SharingStarted.WhileSubscribed(15_000), 1)

    private fun LocalDate.startS() = atStartOfDay(zone).toEpochSecond()

    private fun stretch(date: LocalDate): Flow<Stretch> = stretches.getOrPut(date) {
        val from = date.startS(); val to = date.plusDays(1).startS() - 1
        combine(db.activity.observeRange(from - 86_400.0, to.toDouble()).throttleLatest(2_000), friends, sleepHabit) { rows, f, habit ->
            val began = System.nanoTime()
            val prevKind = db.activity.prevKind(from.toDouble())
            val minutes = analyticsMinutes(friendFree(rows, f))
            val result = computeDaily(minutes, emptyList(), emptyList(), Profile(), 2, date.atTime(23, 59).atZone(zone), sleepHabit = habit)
            Stretch(mappedMinutes(friendFree(rows.dropWhile { it.ts < from }, f, prevKind), prevKind), minutes, result.days.lastOrNull { it.date == date.toString() }).also { perfLog("day $date", began) }
        }.shared()
    }

    fun activityDay(date: LocalDate): Flow<ActivityDayUi> = activityDays.getOrPut(date) {
        val from = date.startS(); val to = date.plusDays(1).startS() - 1
        // The day's active minutes come from the trends once they're worked out; only that number is watched.
        val activeFromTrends = trends.map { t -> t?.series?.firstOrNull { it.key == "active" }?.points?.firstOrNull { it.date == date }?.value?.toInt() }.distinctUntilChanged()
        combine(stretch(date), workoutsOf(from, to), activeFromTrends) { s, workouts, active ->
            val hr = s.day.mapNotNull { it.hr }
            ActivityDayUi(date, s.day, s.day.sumOf { it.steps }, active ?: s.result?.activeMinutes ?: 0,
                s.day.count { it.state in ASLEEP }, s.day.count { it.state != MinuteState.NOT_WORN && it.state != MinuteState.CHARGING },
                hr.minOrNull(), hr.takeIf { it.isNotEmpty() }?.average()?.toInt(), hr.maxOrNull(), s.result?.sleepUi(), workouts, naps = s.result?.naps.orEmpty())
        }.shared()
    }

    /** The workouts that started in [from]..[to]: deleted ones go; a friend's stays on the day's list, marked. A day without any waits for nothing. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun workoutsOf(from: Long, to: Long): Flow<List<WorkoutUi>> =
        db.health.observeWorkouts(from.toDouble(), to.toDouble()).combine(friends) { all, f -> all.filter { it.start !in f.hiddenWorkouts } to f }.flatMapLatest { (workouts, f) ->
            if (workouts.isEmpty()) flowOf(emptyList())
            else combine(workoutDetails, settings.profile) { (details, stepLengths), p ->
                // Workout load on the daily scale wants the same resting heart rate the daily figures use.
                val profile = ProfileUi(age = p.age, maxHr = p.maxHr, sex = p.sex?.name?.lowercase(), restingHr = p.restingHr ?: dev.heartline.service.capture.captureRest(db))
                workouts.map { w -> val ui = w.ui()
                    ui.withWorkoutDetail(details[w.start], profile, stepLengths, phoneTrack(ui.start, ui.start + ui.durationS)).copy(friend = f.covers(w.start))
                }
            }
        }

    /** What a day's page needs that is slow to work out: kept until the day's own data or the profile changes. */
    private class DayBase(val day: ActivityDayUi, val values: List<DayHealthValue>, val spo2Aside: List<DayHealthValue>, val result: DayResult?, val profile: StoredProfile)

    fun healthDay(date: LocalDate): Flow<HealthDayUi> = healthDays.getOrPut(date) {
        val from = date.startS(); val to = date.plusDays(1).startS() - 1
        val base = combine(stretch(date), activityDay(date), db.health.observeByType(from.toDouble(), to.toDouble()).throttleLatest(2_000),
            combine(settings.profile, friends, sleepHabit) { p, f, h -> Triple(p, f, h) }) { s, day, health, (p, f, habit) ->
            val began = System.nanoTime()
            val earlierPai = if (f.marks.isEmpty()) emptyList() else db.health.series("pai", from - 7 * 86_400.0, from - 1.0)
            val (values, spo2Aside) = cleanSleepSpo2(ownHealth(health.values.flatten(), f, zone, earlierPai).mapNotNull { h -> h.value?.let { DayHealthValue(h.type, h.ts, it, h.extra) } }, s.minutes)
            val daily = computeDaily(s.minutes, values.map { HealthValue(it.type, it.ts, it.value) }, emptyList(), p.forAnalytics(), 2, date.atTime(23, 59).atZone(zone), sleepHabit = habit)
            DayBase(day, values, spo2Aside, daily.days.lastOrNull { it.date == date.toString() }, p).also { perfLog("healthDay $date", began) }
        }
        // Whether the day is today is asked on each reading, not once: this flow is cached for the process's life, so one
        // made today is reused tomorrow, when the watch's live distance belongs to another day. Past days never were today.
        val distanceToday = if (date < LocalDate.now(zone)) flowOf(null)
            else steps.map { if (date == LocalDate.now(zone)) it?.distanceM else null }.distinctUntilChanged()
        combine(base, db.heartRate.observeRange(from.toDouble(), to.toDouble()).throttleLatest(2_000), friends, distanceToday) { b, live, f, distance ->
            val p = b.profile
            buildHealthDay(date, from, b.day, live.mapNotNull { h -> HrPoint(h.ts.toLong(), h.bpm).takeIf { !f.covers(it.ts) } }, b.values, profileMaxHr(p.maxHr, p.age) ?: 190,
                (b.result?.restingHr ?: p.restingHr?.toDouble())?.let { round(it).toInt() }, b.result?.caloriesActive, p.heightCm?.takeIf { it > 0 }?.let { it / 100 * 0.415 } ?: 0.72, distance)
                .copy(awakeRestingHr = b.result?.awakeRestingHr?.let { round(it).toInt() }, naps = b.day.naps, spo2SetAside = b.spo2Aside.map { SeriesPoint(it.ts.toDouble(), it.value) })
        }.shared()
    }

    /**
     * Today's count from the watch's own step counter, which counts whoever wears it: a friend's synced steps come off
     * it. While a friend's time is still going, or not yet synced, the count can't be split, so there is none and the
     * pages use the synced minutes, which leave the friend out. Distance and calories then come from the minutes too.
     */
    suspend fun liveSteps(s: StepsNow, f: Friends): StepsUi? {
        val now = System.currentTimeMillis() / 1000
        val dayStart = LocalDate.now(zone).startS()
        val marks = f.marks.filter { it.to >= dayStart && it.from <= now }
        if (marks.isEmpty()) return StepsUi(s.steps, s.distanceM, s.calories)
        val synced = db.activity.lastTs() ?: 0L
        if (marks.any { it.to >= now - 120 || it.to > synced }) return null
        val theirs = db.activity.range(dayStart.toDouble(), now.toDouble())
            .filter { r -> marks.any { r.ts + 59 >= it.from && r.ts <= it.to } }.sumOf { it.steps ?: 0 }
        return StepsUi(maxOf(0, s.steps - theirs), null, null)
    }

    private companion object {
        const val DAYS = 40L
        const val HABIT_KEY = "sleep_habit"
        /** The readings whose extra the daily figures look at; [dev.heartline.data.HealthRepository.observeSince] leaves the rest behind. */
        val READ_EXTRA = setOf("temperature", "spo2_sleep", "pai", "hrv_sleep")
        val ASLEEP = setOf(MinuteState.SLEEP_DEEP, MinuteState.SLEEP_LIGHT, MinuteState.SLEEP_REM)
        val PACED = setOf("Outdoor running", "Walking", "Hiking", "Treadmill", "Treadmill (logged)")
        val NO_DETAILS = emptyMap<Long, StoredWorkoutDetail>() to learnedStepLengths(emptyMap())
    }
}

private fun StoredProfile.forAnalytics() = Profile(age, sex?.name?.lowercase(), weightKg, heightCm, maxHr, restingHr)
