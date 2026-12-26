package dev.heartline.app.watch

import dev.heartline.app.DayPoint
import dev.heartline.app.SeriesPoint
import dev.heartline.app.health.dayOfTs
import dev.heartline.app.health.hrvSources
import dev.heartline.app.health.sleepMinutes
import dev.heartline.app.numbers
import dev.heartline.app.rows
import android.content.Context
import dev.heartline.analytics.*
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.model.LogRow
import dev.heartline.protocol.*
import dev.heartline.service.phone.DiaryCollector
import dev.heartline.service.phone.DiaryStatus
import dev.heartline.service.hrv.OvernightHrv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Reads the watch log for its pages. Everything is worked out when a page asks, from the stored rows. */
class WatchLogReader(private val context: Context, private val db: HeartlineDatabase, private val collector: suspend () -> DiaryCollector) : WatchLogSource {
    override val version: Flow<Long> = db.watchLog.version()
    override val diary: StateFlow<DiaryStatus> = DiaryCollector.status
    override suspend fun saveDiary(): String = collector().save()
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private fun now() = System.currentTimeMillis() / 1000.0
    private fun LocalDate.start() = atStartOfDay(zone).toEpochSecond().toDouble()
    private fun day(ts: Double) = dayOfTs(ts, zone)
    private fun hour(ts: Double) = Instant.ofEpochSecond(ts.toLong()).atZone(zone).hour

    private class Span(val from: Double, val to: Double, val label: String)
    /** What ran and when, for everything that can be told without the diary. */
    private class Ran(val checks: List<Span>, val captures: List<Span>, val workouts: List<Span>, val saves: List<Span>, val screen: List<Span>)

    private suspend fun ran(from: Double, to: Double): Ran {
        // Each sample's extra holds every beat of it, so its length is picked out of the text and the rest let go.
        val checks = listOf(OvernightHrv.SAMPLE, OvernightHrv.DAY_SAMPLE).flatMap { type -> db.health.extras(type, from - 3600, to) { ts, extra ->
            val s = (LENGTH.find(extra) ?: DURATION.find(extra))?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: 120.0; Span(ts.toDouble(), ts + s, "HRV check") } }
        val recordings = db.recordings.list(withAnalysis = false).mapNotNull { r -> val a = r.start ?: return@mapNotNull null; val b = a + (r.durationS ?: 0.0)
            if (b < from || a > to || b <= a) null else Triple(a, b, r.sensors.orEmpty()) }
        val captures = recordings.filter { (_, _, s) -> "gyro" in s || "gps" in s }.map { (a, b, _) -> Span(a, b, "Capture") }
        // A heart check started by hand is a recording of its own, not one of the automatic samples.
        val byHand = recordings.filter { (a, b, s) -> "gyro" !in s && "gps" !in s && "mic" !in s && b - a > 15 && checks.none { it.from < b && it.to > a } }.map { (a, b, _) -> Span(a, b, "Heart check") }
        val workouts = db.health.workouts(from - 86_400, to).mapNotNull { w -> runCatching { JSONObject(w.data).let { Span(it.getDouble("start"), it.getDouble("end"), it.optString("type", "Workout")) } }.getOrNull() }
            .filter { it.to > from && it.to > it.from }
        val saves = db.watchLog.rows(LogKind.DIARY, from - 600, to).map { Span(it.ts, it.ts + (it.value ?: 0.0), "Saving the diary") }
        val screen = db.watchLog.rows(LogKind.SCREEN, from - 3600, to).map { Span(it.ts, it.ts + (it.value ?: 0.0), "Screen") }
        return Ran((checks + byHand).sortedBy { it.from }, captures.sortedBy { it.from }, workouts.sortedBy { it.from }, saves, screen)
    }

    private suspend fun powerRows(from: Double, to: Double) = db.watchLog.rows(LogKind.POWER, from, to).mapNotNull { PowerMinute.of(it.ts, it.value, it.extra) }
    /** Every reading of the percent the watch shows, from the phone, the charger events and the diary. */
    private suspend fun levels(from: Double, to: Double, power: List<PowerMinute>): List<BatteryLevel> =
        (db.watchLog.rows(setOf(LogKind.BATTERY, LogKind.CHARGER), from, to).let { rows ->
            val told = rows.filter { it.kind == LogKind.BATTERY }.map { (it.ts / 1800).toLong() }.toHashSet().also { s -> power.forEach { p -> s += (p.ts / 1800).toLong() } }
            // The charger event has the level and not which way it went, so it only fills in where nothing else was noted.
            rows.filter { it.value != null && (it.kind == LogKind.BATTERY || it.value!! > 0 && (-1..1).none { k -> (it.ts / 1800).toLong() + k in told }) }
        }.map { BatteryLevel(it.ts, it.value!!, it.extra == "1") } +
            // The diary repeats the level every minute; only where it moves, and every quarter of an hour, says anything.
            power.filterIndexed { i, p -> i == 0 || i == power.lastIndex || i % 15 == 0 || power[i - 1].shown != p.shown || (power[i - 1].mA < 0) != (p.mA < 0) }.map { BatteryLevel(it.ts, it.shown.toDouble(), it.mA < -5) }).sortedBy { it.ts }

    /**
     * A sample for every minute from [from] to [to] off the charger, the diary's where it has one ([PowerSample.mA]), and
     * for the rest what the event log, recordings and workouts say ran, with the heart sensor on for its usual share.
     */
    private fun samples(from: Double, to: Double, power: List<PowerMinute>, ran: Ran, charging: List<BatteryRun>): List<PowerSample> {
        val first = (from / 60).toLong(); val n = ((to / 60).toLong() - first).toInt().coerceAtLeast(0)
        fun fill(spans: List<Span>) = FloatArray(n).also { a -> spans.forEach { s ->
            var t = maxOf(s.from, first * 60.0); val end = minOf(s.to, (first + n) * 60.0)
            while (t < end) { val i = ((t / 60).toLong() - first).toInt(); val e = minOf(end, (first + i + 1) * 60.0); if (i in 0 until n) a[i] = minOf(1f, a[i] + ((e - t) / 60).toFloat()); t = maxOf(e, t + 0.001) }
        } }
        val screen = fill(ran.screen); val check = fill(ran.checks); val capture = fill(ran.captures); val workout = fill(ran.workouts); val save = fill(ran.saves)
        val off = fill(charging.filter { it.charging }.map { Span(it.from, it.to, "") })
        val measured = arrayOfNulls<PowerMinute>(n)
        // The chip's average looks back over about the last minute, so a reading belongs to the minute it ends.
        power.forEach { p -> val i = ((p.ts - 30) / 60).toLong() - first; if (i in 0 until n) measured[i.toInt()] = p }
        val usualSensor = power.filter { it.mA > 0 }.takeIf { it.size >= 60 }?.map { (it.sensorS - it.rawS).coerceAtLeast(0) / 60.0 }?.average() ?: 0.45
        return (0 until n).mapNotNull { i ->
            val p = measured[i]
            if (off[i] > 0.5f || p != null && p.mA <= 0) return@mapNotNull null
            val x = DoubleArray(PowerUse.entries.size)
            fun set(u: PowerUse, v: Double) { x[u.ordinal] = v.coerceIn(0.0, 1.0) }
            set(PowerUse.IDLE, 1.0); set(PowerUse.SCREEN, p?.let { it.screenS / 60.0 } ?: screen[i].toDouble())
            set(PowerUse.CAPTURE, capture[i].toDouble()); set(PowerUse.WORKOUT, if (capture[i] > 0) 0.0 else workout[i].toDouble()); set(PowerUse.TRANSFER, save[i].toDouble())
            val streaming = maxOf(check[i].toDouble(), (p?.rawS ?: 0) / 60.0).takeIf { capture[i] == 0f } ?: 0.0
            set(PowerUse.CHECK, streaming)
            val taken = maxOf(streaming, capture[i].toDouble(), workout[i].toDouble())
            set(PowerUse.SENSOR, ((p?.let { it.sensorS / 60.0 } ?: usualSensor) - taken).coerceAtLeast(0.0))
            x[PowerUse.BUZZ.ordinal] = (p?.buzzes ?: 0).toDouble()
            PowerSample((first + i) * 60.0, p?.mA, x)
        }
    }

    /** Points of battery used between readings, counting only falls off the charger. */
    private fun used(levels: List<BatteryLevel>, runs: List<BatteryRun>, from: Double, to: Double): Double = runs.filter { !it.charging }.sumOf { r ->
        val a = maxOf(from, r.from); val b = minOf(to, r.to)
        if (b <= a) return@sumOf 0.0
        // Off the charger it only falls, so between two readings a line is right however far apart they are (before the
        // phone noted every reading there were two or three a day).
        val start = levelAt(levels, a, Double.MAX_VALUE) ?: r.start; val end = levelAt(levels, b, Double.MAX_VALUE) ?: r.end
        (start - end).coerceAtLeast(0.0)
    }
    private fun usesOf(model: PowerModel, s: List<PowerSample>, usedPercent: Double): List<UseUi> =
        if (usedPercent <= 0) emptyList() else splitPower(model, s, usedPercent * BATTERY_MAH / 100).map { (u, mah) -> UseUi(u, mah, mah / BATTERY_MAH * 100, s.sumOf { it.share[u.ordinal] }) }
            .filter { it.percent >= 0.005 }.sortedByDescending { it.mah }

    private class Fitted(val model: PowerModel, val levels: List<BatteryLevel>, val runs: List<BatteryRun>, val power: List<PowerMinute>, val ran: Ran, val from: Double, val to: Double)
    private var fitted: Pair<Long, Fitted>? = null
    private val fitting = kotlinx.coroutines.sync.Mutex()
    /** The costs from the last 31 days, kept until there is new data (or for ten minutes, as rows arrive all day). */
    private suspend fun fit(): Fitted = fitting.withLock {
        val stamp = (now() / 600).toLong()
        fitted?.let { (at, f) -> if (at == stamp) return@withLock f }
        val to = now(); val from = to - 31 * 86_400.0
        val power = powerRows(from, to); val levels = levels(from, to, power); val runs = batteryRuns(levels); val ran = ran(from, to)
        val measuredFrom = power.firstOrNull()?.ts ?: to
        val model = fitPower(samples(measuredFrom, to, power, ran, runs).filter { it.mA != null })
        Fitted(model, levels, runs, power, ran, from, to).also { fitted = stamp to it }
    }

    override suspend fun battery(days: Int): BatteryPageUi = withContext(Dispatchers.Default) {
        val f = fit(); val levels = f.levels; val runs = f.runs
        val to = f.to; val from = to - days * 86_400.0
        val known = maxOf(from, levels.firstOrNull()?.ts ?: to)
        val s = samples(known, to, f.power, f.ran, runs)
        val total = used(levels, runs, known, to)
        val perDay = generateSequence(day(known)) { it.plusDays(1) }.takeWhile { it.start() < to }.map { d ->
            val a = maxOf(known, d.start()); val b = minOf(to, d.plusDays(1).start()); val pct = used(levels, runs, a, b)
            DayUseUi(d, pct, usesOf(f.model, s.filter { it.ts >= a && it.ts < b }, pct))
        }.filter { it.percent > 0 }.toList()
        val drains = (f.ran.workouts + f.ran.captures.filter { c -> f.ran.workouts.none { it.from < c.to && it.to > c.from } }).filter { it.to - it.from >= 300 }.sortedByDescending { it.from }.mapNotNull { w ->
            val minutes = ((w.to - w.from) / 60).roundToInt()
            val m = f.power.filter { it.ts >= w.from && it.ts <= w.to && it.mA > 0 }
            if (m.size >= minutes * 0.8) DrainUi(w.label, w.from.toLong(), minutes, m.sumOf { it.mA } / 60 / BATTERY_MAH * 100, true)
            else {
                // Levels come every half hour and in whole points, so a short workout says too little.
                val a = levelAt(levels, w.from, 40 * 60.0); val b = levelAt(levels, w.to, 40 * 60.0)
                if (a == null || b == null || b >= a || minutes < 20 || runs.any { it.charging && it.from < w.to && it.to > w.from }) null else DrainUi(w.label, w.from.toLong(), minutes, a - b, false)
            }
        }
        val lastCharge = runs.lastOrNull { it.charging && it.end - it.start >= 5 }
        val curve = lastCharge?.let { c -> f.power.filter { it.ts >= c.from - 120 && it.ts <= c.fullAt(levels) + 600 && it.mA < 0 } }.orEmpty()
        val saves = f.ran.saves.filter { it.from >= to - 7 * 86_400 }
        BatteryPageUi(
            level = levels.lastOrNull()?.percent?.roundToInt(), charging = levels.lastOrNull()?.charging == true, hoursLeft = hoursLeft(levels, runs),
            levels = levels.filter { it.ts >= from }.map { SeriesPoint(it.ts, it.percent) }.let { l -> if (l.size > 1500) l.filterIndexed { i, _ -> i % (l.size / 1000) == 0 || i == l.lastIndex } else l },
            charges = runs.filter { it.charging && it.to >= from }.map { SpanUi(it.from, it.to, "Charging") }, from = from, to = to,
            uses = usesOf(f.model, s, total), usedPercent = total, days = perDay,
            costs = PowerUse.entries.map { u -> CostUi(u, f.model.mA(u) / BATTERY_MAH * 100, f.model.sd[u.ordinal] / BATTERY_MAH * 100, f.model.minutes[u.ordinal]) }, measuredMin = f.model.samples,
            byHour = drainByHour(levels) { hour(it) }, drains = drains.take(30),
            lives = runs.mapNotNull { r -> fullLifeHours(r)?.takeIf { r.start >= 60 }?.let { LifeUi(r.from, r.to, r.start.roundToInt(), r.end.roundToInt(), it) } }.takeLast(12).reversed(),
            // Slower than any charger means nobody noted when it began.
            chargeLog = runs.filter { it.charging && it.end - it.start >= 3 && (it.end - it.start) / ((it.fullAt(levels) - it.from) / 3600) >= 10 }.takeLast(12).reversed().map { ChargeUi(it.from, it.fullAt(levels), it.start.roundToInt(), it.end.roundToInt()) },
            lastCharge = curve.map { SeriesPoint(it.ts, -it.mA) }, lastChargeLevel = curve.map { SeriesPoint(it.ts, it.shown.toDouble()) },
            volts = f.power.lastOrNull()?.volts, tempC = f.power.lastOrNull()?.tempC, tempMax = f.power.maxOfOrNull { it.tempC }, capacity = db.watchLog.last(LogKind.CAPACITY)?.value,
            diaryPerDay = saves.takeIf { it.size >= 4 }?.let { l -> l.sumOf { it.to - it.from } / 3600 * f.model.mA(PowerUse.TRANSFER) / BATTERY_MAH * 100 / ((to - l.first().from) / 86_400).coerceAtLeast(1.0) },
        )
    }

    override suspend fun batteryDay(date: LocalDate): BatteryDayUi = withContext(Dispatchers.Default) {
        val f = fit(); val a = date.start(); val b = minOf(date.plusDays(1).start(), now())
        val p = f.power.filter { it.ts >= a && it.ts < b }
        fun List<Span>.on(use: PowerUse) = filter { it.to > a && it.from < b }.map { use to SpanUi(maxOf(a, it.from), minOf(b, it.to), it.label) }
        val pct = used(f.levels, f.runs, a, b)
        BatteryDayUi(date, a, p.filter { it.mA > 0 }.map { SeriesPoint(it.ts, it.mA) }, f.levels.filter { it.ts >= a && it.ts < b }.map { SeriesPoint(it.ts, it.percent) },
            screen = f.ran.screen.filter { it.from >= a && it.from < b }.groupBy { ((it.from - a) / 300).toInt() }.toSortedMap().map { (k, v) -> SeriesPoint(a + k * 300, v.sumOf { it.to - it.from }) },
            running = f.ran.workouts.on(PowerUse.WORKOUT) + f.ran.captures.on(PowerUse.CAPTURE) + f.ran.checks.on(PowerUse.CHECK) + f.ran.saves.on(PowerUse.TRANSFER),
            charging = f.runs.filter { it.charging && it.to > a && it.from < b }.map { SpanUi(maxOf(a, it.from), minOf(b, it.to), "Charging") },
            asleep = sleepSpans(a, b), notes = db.watchLog.rows(LogKind.NOTE_IN, a, b).map { it.ts },
            uses = usesOf(f.model, samples(a, b, f.power, f.ran, f.runs), pct), usedPercent = pct)
    }
    /** Sleep by the watch's minute labels, joined across gaps of up to 20 minutes. */
    private suspend fun sleepSpans(a: Double, b: Double): List<SpanUi> {
        return sleepMinutes(db, a, b).asleep.spans(20).filter { (from, to) -> to - from >= 600 }.map { (from, to) -> SpanUi(from, minOf(to, b), "Asleep") }
    }

    override suspend fun diaryDay(date: LocalDate): DiaryDayUi = withContext(Dispatchers.Default) {
        val a = date.start(); val b = date.plusDays(1).start()
        val rows = db.watchLog.rows(setOf(LogKind.TOUCH, LogKind.RAISE, LogKind.LOWER, LogKind.FLIP, LogKind.PALM, LogKind.BUZZ, LogKind.BUTTON, LogKind.WAKE, LogKind.PAGE,
            LogKind.HRV, LogKind.REST_HR, LogKind.RHYTHM, LogKind.BREATH, LogKind.TOTALS, LogKind.POWER, LogKind.SLEEP_IN, LogKind.SLEEP_OUT), a, b).groupBy { it.kind }
        fun of(k: String) = rows[k].orEmpty()
        fun times(k: String) = of(k).map { it.ts }
        val minutes = of(LogKind.POWER).mapNotNull { PowerMinute.of(it.ts, it.value, it.extra) }
        val covered = ArrayList<SpanUi>()
        minutes.forEach { m -> val l = covered.lastOrNull(); if (l != null && m.ts - l.to <= 600) covered[covered.lastIndex] = l.copy(to = m.ts) else covered += SpanUi(m.ts - 60, m.ts, "Saved") }
        val onCharger = minutes.filter { it.mA < 0 }.map { (it.ts / 60).toLong() }.toHashSet()
        val sleep = ArrayList<SpanUi>()
        var inAt: Double? = db.watchLog.rows(setOf(LogKind.SLEEP_IN, LogKind.SLEEP_OUT), a - 14 * 3600, a).lastOrNull()?.takeIf { it.kind == LogKind.SLEEP_IN }?.let { a }
        (of(LogKind.SLEEP_IN) + of(LogKind.SLEEP_OUT)).sortedBy { it.ts }.forEach { r ->
            if (r.kind == LogKind.SLEEP_IN) { if (inAt == null) inAt = r.ts } else { inAt?.let { if (r.ts - it >= 60) sleep += SpanUi(it, r.ts, "Asleep, said the watch") }; inAt = null }
        }
        inAt?.let { sleep += SpanUi(it, minOf(b, now()), "Asleep, said the watch") }
        val totals = of(LogKind.TOTALS).lastOrNull { it.extra != null }
        val (copies, bytes) = DiaryCollector.copies(context)
        DiaryDayUi(date, a, covered,
            of(LogKind.TOUCH).mapNotNull(::touch),
            times(LogKind.RAISE), times(LogKind.LOWER), times(LogKind.FLIP), times(LogKind.PALM), times(LogKind.BUZZ), times(LogKind.BUTTON),
            of(LogKind.WAKE).groupingBy { WAKE_REASONS[it.value?.toInt()] ?: "Something else" }.eachCount().toList().sortedByDescending { it.second },
            of(LogKind.PAGE).map { r -> MarkUi(r.ts, WATCH_PAGES[r.value?.toInt()] ?: "Page ${Integer.toHexString(r.value?.toInt() ?: 0)}") },
            // Lying on its charger it is sure you are asleep.
            minutes.filter { it.mA >= 0 }.mapNotNull { m -> m.asleep?.let { SeriesPoint(m.ts, it * 100) } }, sleep.filter { s -> ((s.from / 60).toLong()..(s.to / 60).toLong()).none { it in onCharger } },
            of(LogKind.HRV).mapNotNull { r -> r.value?.let { SeriesPoint(r.ts, it) } }, of(LogKind.REST_HR).lastOrNull()?.value?.toInt(), of(LogKind.RHYTHM).size,
            of(LogKind.BREATH).mapNotNull { r -> r.value?.let { SeriesPoint(r.ts, it) } },
            totals?.extra?.let { x -> runCatching { JSONObject(x).let { j -> j.keys().asSequence().associateWith { j.getLong(it) } } }.getOrNull() }.orEmpty(), totals?.ts,
            savedDays = db.watchLog.first(LogKind.POWER)?.let { (LocalDate.now(zone).toEpochDay() - day(it).toEpochDay()).toInt() + 1 } ?: 0, copies = copies, copyBytes = bytes)
    }

    override suspend fun touches(): List<TouchUi> = db.watchLog.rows(LogKind.TOUCH, 0.0).mapNotNull(::touch)
    private fun touch(r: LogRow) = r.extra?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 2 }?.let { TouchUi(r.ts, it[0], it[1]) }
    private fun wake(r: LogRow): WakeUi { val x = r.extra?.split(',').orEmpty()
        return WakeUi(r.ts, r.value?.toInt() ?: 0, when (x.getOrNull(1)) { "0" -> "Wrist raised"; "2" -> "Side button"; "3" -> "Touch, call or reminder"; else -> null },
            when (x.getOrNull(0)) { "0" -> "Timed out"; "1" -> "Wrist lowered"; "2" -> "Covered with a palm"; else -> null }) }
    override suspend fun screenDay(date: LocalDate): List<WakeUi> = withContext(Dispatchers.Default) {
        val a = date.start(); val b = date.plusDays(1).start(); val sleep = sleepSpans(a, b)
        db.watchLog.rows(LogKind.SCREEN, a, b).map { r -> wake(r).copy(asleep = sleep.any { r.ts >= it.from && r.ts < it.to }) }
    }

    override suspend fun screen(days: Int): ScreenPageUi = withContext(Dispatchers.Default) {
        val today = LocalDate.now(zone); val from = today.minusDays(days - 1L).start()
        val wakes = db.watchLog.rows(LogKind.SCREEN, from).map(::wake)
        if (wakes.isEmpty()) return@withContext ScreenPageUi()
        val lit = wakes.groupBy { day(it.t) }.mapValues { (_, l) -> l.sumOf { it.seconds } / 60 }
        val byDay = wakes.groupBy { day(it.t) }
        val list = byDay.toSortedMap().map { (d, l) -> ScreenDayUi(d, l.size, lit[d] ?: 0) }
        // Today and the first day are cut short, so they stay out of what is typical when there are others.
        val whole = list.filter { it.date < today }.drop(if (list.size > 3 && days > 60) 1 else 0).ifEmpty { list }
        val wholeDays = whole.map { it.date }.toSet(); val n = whole.size.toFloat(); val inWhole = wakes.filter { day(it.t) in wholeDays }
        val quarters = FloatArray(96); val week = Array(7) { FloatArray(24) }
        inWhole.forEach { w -> val z = Instant.ofEpochSecond(w.t.toLong()).atZone(zone); quarters[z.hour * 4 + z.minute / 15] += 1 / n; week[z.dayOfWeek.value - 1][z.hour] += 1f }
        for (d in 0..6) { val k = whole.count { it.date.dayOfWeek.value - 1 == d }.coerceAtLeast(1); for (h in 0..23) week[d][h] /= k.toFloat() }
        val states = sleepMinutes(db, from, now()); val awakeAt = states.awake
        val times = wakes.map { it.t }
        val nights = states.asleep.spans(20).filter { (a, b) -> b - a >= 150 * 60 }.map { (a, b) -> SpanUi(a, b, "Asleep") }
        val awakeWakes = wakes.count { it.t.toLong() / 60 in awakeAt }
        fun during(a: Double, b: Double) = times.count { it >= a && it < b }
        val hourBest = times.indices.maxByOrNull { i -> var j = i; while (j < times.size && times[j] < times[i] + 3600) j++; j - i }
        val gap = times.indices.drop(1).map { i -> val a = wakes[i - 1].t + wakes[i - 1].seconds; Triple(times[i] - a, a, times[i]) }
            .sortedByDescending { it.first }.take(400).firstOrNull { (_, a, b) -> (a.toLong() / 60..b.toLong() / 60).all { it in awakeAt } }
        val stamp = java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm")
        fun at(t: Double) = Instant.ofEpochSecond(t.toLong()).atZone(zone).format(stamp)
        val buckets = listOf(0..1 to "0 to 1 s", 2..3 to "2 to 3 s", 4..5 to "4 to 5 s", 6..9 to "6 to 9 s", 10..12 to "10 to 12 s", 13..20 to "13 to 20 s", 21..60 to "21 to 60 s", 61..100_000 to "Over a minute")
        val workouts = db.health.workouts(from).mapNotNull { w -> runCatching { JSONObject(w.data).let { Triple(it.optString("type"), it.getDouble("start"), it.getDouble("end")) } }.getOrNull() }.filter { it.third - it.second >= 300 }
        ScreenPageUi(list, wakes.size, whole.map { it.count }.sorted().let { it[it.size / 2] }, whole.map { it.litMin }.sorted().let { it[it.size / 2] }, quarters.toList(), week.map { it.toList() },
            buckets.map { (r, name) -> CountUi(name, wakes.count { it.seconds in r }) }, listOf("Timed out", "Wrist lowered", "Covered with a palm").map { k -> CountUi(k, wakes.count { it.off == k }) },
            bys = listOf("Wrist raised", "Touch, call or reminder", "Side button").map { k -> CountUi(k, wakes.count { it.by == k }) },
            everyMin = if (awakeWakes == 0) null else awakeAt.size.toDouble() / awakeWakes,
            records = listOfNotNull(
                list.maxByOrNull { it.count }?.let { CountUi("Most in a day", it.count, it.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))) },
                hourBest?.let { i -> CountUi("Most in an hour", during(times[i], times[i] + 3600), "from ${at(times[i])}") },
                wakes.maxByOrNull { it.seconds }?.let { CountUi("Longest lit", it.seconds, at(it.t)) },
                gap?.let { (s, a, _) -> CountUi("Longest awake without it", s.toInt(), "from ${at(a)}") }),
            perNight = nights.map { n2 -> during(n2.from + 300, n2.to - 300) }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] },
            morningWithin5 = nights.takeIf { it.size >= 5 }?.let { l -> 100 * l.count { s -> times.any { it >= s.to - 60 && it <= s.to + 300 } } / l.size },
            perWorkoutHour = workouts.groupBy { it.first }.map { (k, l) -> CountUi(k, (l.sumOf { during(it.second, it.third) } * 3600 / l.sumOf { it.third - it.second }).roundToInt(), "${l.size} session${if (l.size == 1) "" else "s"}") }.sortedByDescending { it.count })
    }

    override suspend fun notes(days: Int): NotesPageUi = withContext(Dispatchers.Default) {
        val today = LocalDate.now(zone); val from = today.minusDays(days - 1L).start()
        val all = db.watchLog.rows(LogKind.SENT, from).mapNotNull { r -> runCatching { JSONObject(r.extra!!) }.getOrNull()?.let { j ->
            NoteUi(r.ts, j.optString("app"), j.optString("from").trim().ifBlank { j.optString("app").ifBlank { "Unknown" } }, j.optString("text").takeIf { it.isNotBlank() }) } }
            // Heartline's own notes were logged by name before this page existed; they aren't messages from anyone.
            .filter { it.from !in OWN && !it.from.startsWith("Heart check") && !it.from.startsWith("HRV check") }
        val hours = IntArray(24); all.forEach { hours[hour(it.t)]++ }
        val perDay = all.groupingBy { day(it.t) }.eachCount()
        val first = all.firstOrNull()?.let { day(it.t) } ?: today
        NotesPageUi(all.size, all.groupBy { person(it.from) }.map { (n, l) -> PersonUi(n, l.size, l.last().t) }.sortedByDescending { it.count }, hours.toList(),
            generateSequence(maxOf(first, today.minusDays(days - 1L))) { it.plusDays(1) }.takeWhile { it <= today }.map { DayPoint(it, (perDay[it] ?: 0).toDouble()) }.toList(),
            all.takeLast(2000).reversed(), db.watchLog.count(LogKind.NOTE_IN, from), db.watchLog.count(LogKind.NOTE_SHOWN, from),
            all.filter { it.app.isNotBlank() }.groupingBy { it.app }.eachCount().map { CountUi(it.key, it.value) }.sortedByDescending { it.count })
    }

    override suspend fun numbers(): NumbersUi = withContext(Dispatchers.Default) {
        class Day { var beats = 0L; var minutes = 0; var steps = 0 }
        val perDay = HashMap<LocalDate, Day>(); var low: MarkedUi? = null; var high: MarkedUi? = null; var step: MarkedUi? = null
        var until = 0L; var current = Day()
        db.activity.scan(0.0, now()) { ts, _, hr, steps ->
            if (ts >= until) { val d = day(ts.toDouble()); current = perDay.getOrPut(d) { Day() }; until = d.plusDays(1).start().toLong() }
            current.steps += steps
            if (steps > (step?.value ?: 0)) step = MarkedUi(steps, ts.toDouble())
            if (hr != null && hr in 30..220) {
                current.beats += hr; current.minutes++
                if (hr < (low?.value ?: 999)) low = MarkedUi(hr, ts.toDouble()); if (hr > (high?.value ?: 0)) high = MarkedUi(hr, ts.toDouble())
            }
        }
        val log = db.watchLog.counts(); fun n(k: String) = log[k] ?: 0
        val alexa = db.watchLog.rows(LogKind.ALEXA, 0.0); val hours = IntArray(24); alexa.forEach { hours[hour(it.ts)]++ }
        val apps = db.watchLog.rows(LogKind.APP, 0.0).groupBy { it.value?.toInt() }
        NumbersUi(perDay.values.sumOf { it.beats }, perDay.values.filter { it.minutes >= 900 }.map { (it.beats * 1440 / it.minutes).toInt() }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }, low, high,
            perDay.values.sumOf { it.steps.toLong() }, perDay.maxByOrNull { it.value.steps }?.let { (d, x) -> MarkedUi(x.steps, d.start()) }, step,
            alexa.size, n(LogKind.ALEXA_ANSWER), n(LogKind.ALEXA_ERROR), hours.toList(),
            listOf(CountUi("Buttons pressed", n(LogKind.BUTTON)), CountUi("Music page opened", n(LogKind.MUSIC)), CountUi("Reminders to move", n(LogKind.MOVE)), CountUi("Calendar reminders", n(LogKind.REMINDER)),
                CountUi("Find my phone", n(LogKind.FIND_PHONE)), CountUi("Calls rejected", n(LogKind.CALL_REJECT)), CountUi("Watch face changes", n(LogKind.FACE)), CountUi("Faces installed", n(LogKind.FACE_ADDED))) +
                apps.mapNotNull { (id, l) -> WATCH_APPS[id]?.let { CountUi("$it opened", l.size, l.count { r -> r.extra == "5" }.takeIf { v -> v > 0 }?.let { v -> "$v by voice" }) } },
            db.watchLog.rows(LogKind.RESTART, 0.0).map { MarkUi(it.ts, RESTART_REASONS[it.value?.toInt()] ?: "no reason given") }, db.watchLog.first(LogKind.SCREEN))
    }

    override suspend fun hrvDay(date: LocalDate): HrvDayUi = withContext(Dispatchers.Default) {
        val a = date.start(); val b = date.plusDays(1).start()
        val s = hrvSources(db, a.toLong(), b.toLong() - 1)
        val all = fillHrvGaps(s.own, s.watch, s.calibration)
        fun mid(l: List<Double>) = l.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        val byHour = all.filter { !it.asleep }.groupBy { hour(it.ts.toDouble()) }
        HrvDayUi(date, a, all.filter { it.own }.map { SeriesPoint(it.ts.toDouble(), it.ms) }, all.filter { !it.own }.map { SeriesPoint(it.ts.toDouble(), it.ms) },
            mid(all.filter { it.asleep }.map { it.ms }), mid(all.filter { !it.asleep }.map { it.ms }), List(24) { h -> byHour[h]?.let { l -> mid(l.map { it.ms }) } },
            byHour.size, s.own.filter { !it.asleep }.map { hour(it.ts.toDouble()) }.distinct().size, s.calibration.pairs)
    }

    companion object {
        private val LENGTH = Regex("\"length_s\":([0-9.]+)"); private val DURATION = Regex("\"duration_s\":([0-9.]+)")
        private val OWN = setOf("Heartline", "Alexa", "Find watch", "HRV check running")
        /** The person in "Name · Group", so someone who writes in three groups is one person. */
        fun person(from: String): String = from.substringBefore(" · ").trim().removePrefix("~").trim().ifBlank { from }
    }
}
