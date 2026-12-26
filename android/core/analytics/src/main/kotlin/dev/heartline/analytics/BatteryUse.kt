package dev.heartline.analytics

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What the watch spends its battery on. Each is counted on its own: the heart sensor's own minutes leave out the ones a
 * check, capture or workout had it on for, so each number is the whole cost of that thing.
 */
enum class PowerUse(
    val title: String,
    /** Extra milliamps while it runs, before any of the wearer's own minutes are counted, and how sure that is. */
    internal val start: Double, internal val startSd: Double,
) {
    /** The watch doing nothing else: the always-on face, step counting and the Bluetooth link. */
    IDLE("Just being on", 3.0, 1.5),
    SCREEN("Screen", 15.0, 8.0),
    SENSOR("Heart sensor", 0.9, 0.8),
    CHECK("HRV checks", 1.5, 2.0),
    CAPTURE("Captures", 4.0, 4.0),
    WORKOUT("Workouts", 5.0, 5.0),
    TRANSFER("Saving the diary", 24.0, 6.0),
    /** Counted per buzz rather than per minute. */
    BUZZ("Vibration", 0.5, 0.5),
}

/** One minute: [mA] from the battery chip (null when only what ran is known), and each use's share of it, 0 to 1. */
class PowerSample(val ts: Double, val mA: Double?, val share: DoubleArray)

/** [cost] in mA while each use runs, [sd] how far off it may be, [minutes] of it the wearer's own watch has measured. */
class PowerModel(val cost: DoubleArray, val sd: DoubleArray, val minutes: DoubleArray, val samples: Int) {
    fun mA(use: PowerUse) = cost[use.ordinal]
    /** What the model expects a minute like [share] to draw. */
    fun expect(share: DoubleArray): Double = share.indices.sumOf { cost[it] * share[it] }
}

/**
 * Works out what each use costs from minutes measured while different things ran. It is a least squares fit in which no
 * cost can be negative, pulled towards the starting values in [PowerUse] until there are enough of the wearer's own minutes.
 *
 * The starting values are from the diary of 22 and 23 December 2026 (419 discharging minutes: 3.0 mA idle, 12 to 15 more
 * with the screen lit, 0.7 to 0.9 with the heart sensor's light on, 23 to 32 in the minute the diary was being sent).
 * Battery percentages over 49 stretches of 3 to 9 hours (November and December 2026) give 3.3 and 22 for the first two by a separate route.
 */
fun fitPower(samples: List<PowerSample>): PowerModel {
    val n = PowerUse.entries.size
    val data = samples.filter { it.mA != null && it.mA in 0.0..200.0 }
    var noise = 3.0
    var cost = DoubleArray(n) { PowerUse.entries[it].start }
    val a = Array(n) { DoubleArray(n) }
    // The noise and the fit depend on each other; three rounds settle both.
    repeat(3) {
        for (row in a) row.fill(0.0)
        val b = DoubleArray(n)
        val w = 1 / (noise * noise)
        for (s in data) {
            // A minute far from what is expected (a transfer nobody noted) counts for less.
            val off = abs(s.mA!! - cost.indices.sumOf { cost[it] * s.share[it] })
            val wi = w * if (off <= 3 * noise) 1.0 else 3 * noise / off
            for (i in 0 until n) if (s.share[i] != 0.0) { b[i] += wi * s.share[i] * s.mA; for (j in 0 until n) a[i][j] += wi * s.share[i] * s.share[j] }
        }
        for (i in 0 until n) PowerUse.entries[i].let { u -> val p = 1 / (u.startSd * u.startSd); a[i][i] += p; b[i] += p * u.start }
        // One cost at a time, none below zero, until they stop moving.
        val x = cost.copyOf()
        repeat(200) { for (i in 0 until n) { var r = b[i]; for (j in 0 until n) if (j != i) r -= a[i][j] * x[j]; x[i] = (r / a[i][i]).coerceAtLeast(0.0) } }
        cost = x
        if (data.size > 30) noise = sqrt(data.sumOf { s -> val d = s.mA!! - cost.indices.sumOf { cost[it] * s.share[it] }; minOf(d * d, 9 * noise * noise) } / data.size).coerceIn(0.5, 10.0)
    }
    val inverse = invert(a)
    return PowerModel(cost, DoubleArray(n) { sqrt(inverse[it][it].coerceAtLeast(0.0)) }, DoubleArray(n) { i -> data.sumOf { it.share[i] } }, data.size)
}

private fun invert(m: Array<DoubleArray>): Array<DoubleArray> {
    val n = m.size
    val a = Array(n) { i -> DoubleArray(2 * n) { j -> if (j < n) m[i][j] else if (j - n == i) 1.0 else 0.0 } }
    for (i in 0 until n) {
        val p = (i until n).maxByOrNull { abs(a[it][i]) }!!
        val t = a[i]; a[i] = a[p]; a[p] = t
        val d = a[i][i]
        for (j in 0 until 2 * n) a[i][j] /= d
        for (k in 0 until n) if (k != i) { val f = a[k][i]; if (f != 0.0) for (j in 0 until 2 * n) a[k][j] -= f * a[i][j] }
    }
    return Array(n) { i -> a[i].copyOfRange(n, 2 * n) }
}

/**
 * Where [spentMah] went over [samples]: what the model expects of each use, scaled together so they add up to what the
 * battery really lost. With [spentMah] null they stay as the model has them.
 */
fun splitPower(model: PowerModel, samples: List<PowerSample>, spentMah: Double?): Map<PowerUse, Double> {
    val mah = PowerUse.entries.associateWith { u -> samples.sumOf { it.share[u.ordinal] } * model.mA(u) / 60 }
    val total = mah.values.sum()
    if (spentMah == null || total <= 0) return mah
    return mah.mapValues { it.value * spentMah / total }
}

/** A battery reading: [percent] at [ts]. */
data class BatteryLevel(val ts: Double, val percent: Double, val charging: Boolean)
/** A stretch on or off the charger. */
data class BatteryRun(val charging: Boolean, val from: Double, val to: Double, val start: Double, val end: Double) {
    val hours: Double get() = (to - from) / 3600
    /** Points an hour, always positive. */
    val perHour: Double get() = if (hours <= 0) 0.0 else abs(end - start) / hours
}

/**
 * Splits [levels] (oldest first) into stretches of charging and using. A reading counts as charging when it says so, or
 * when it is 2 points or more above the one before it, which a watch off its charger never is. Two charges with less
 * than half an hour and no fall between them are one: the watch stops saying it is charging when a reading catches it
 * between steps, and once it is full.
 */
fun batteryRuns(levels: List<BatteryLevel>): List<BatteryRun> {
    if (levels.size < 2) return emptyList()
    val out = ArrayList<BatteryRun>()
    var from = levels.first(); var last = from; var charging = levels[1].charging || levels[1].percent >= from.percent + 2
    for (l in levels.drop(1)) {
        val up = l.charging || l.percent >= last.percent + 2
        if (up != charging) {
            if (last.ts > from.ts) out += BatteryRun(charging, from.ts, last.ts, from.percent, last.percent)
            from = last; charging = up
        }
        last = l
    }
    if (last.ts > from.ts) out += BatteryRun(charging, from.ts, last.ts, from.percent, last.percent)
    val joined = ArrayList<BatteryRun>()
    for (r in out) {
        val gap = joined.lastOrNull(); val before = joined.getOrNull(joined.lastIndex - 1)
        when {
            r.charging && gap?.charging == true -> joined[joined.lastIndex] = gap.copy(to = r.to, end = r.end)
            r.charging && gap != null && before?.charging == true && gap.hours < 0.5 && gap.end >= gap.start - 1 -> { joined.removeAt(joined.lastIndex); joined[joined.lastIndex] = before.copy(to = r.to, end = r.end) }
            else -> joined += r
        }
    }
    return joined
}

/** When a charge first reached the level it ended at: it often stays on the charger for hours after. */
fun BatteryRun.fullAt(levels: List<BatteryLevel>): Double = levels.firstOrNull { it.ts >= from && it.ts <= to && it.percent >= end }?.ts ?: to

/** How long a full battery would last at the pace of [run], in hours; null when it used too little to say. */
fun fullLifeHours(run: BatteryRun): Double? = if (run.charging || run.start - run.end < 20) null else 100 / run.perHour

/**
 * Hours left at [now]'s level, from the pace of the last day off the charger, or of the longer stretches before it when
 * the last day has used less than 5 points.
 */
fun hoursLeft(levels: List<BatteryLevel>, runs: List<BatteryRun>): Double? {
    val now = levels.lastOrNull() ?: return null
    val current = runs.lastOrNull()?.takeIf { !it.charging } ?: return null
    val lately = levels.lastOrNull { it.ts <= now.ts - 86_400 && it.ts >= current.from } ?: levels.firstOrNull { it.ts >= current.from }
    val pace = lately?.takeIf { it.percent - now.percent >= 5 }?.let { (it.percent - now.percent) / ((now.ts - it.ts) / 3600) }
        ?: runs.mapNotNull { r -> fullLifeHours(r)?.let { 100 / it } }.takeLast(5).sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
        ?: return null
    return now.percent / pace
}

/** The level at [ts], between the readings either side when both are within [reachS]; null otherwise. */
fun levelAt(levels: List<BatteryLevel>, ts: Double, reachS: Double = 45 * 60.0): Double? {
    var lo = 0; var hi = levels.size
    while (lo < hi) { val m = (lo + hi) / 2; if (levels[m].ts < ts) lo = m + 1 else hi = m }
    val after = levels.getOrNull(lo)?.takeIf { it.ts - ts <= reachS }; val before = levels.getOrNull(lo - 1)?.takeIf { ts - it.ts <= reachS }
    return when {
        after == null || before == null -> null
        after.ts == before.ts -> after.percent
        else -> before.percent + (after.percent - before.percent) * (ts - before.ts) / (after.ts - before.ts)
    }
}

/** Points used in each hour of the day on average, from stretches off the charger whose readings are at most 3 h apart. */
fun drainByHour(levels: List<BatteryLevel>, hourOf: (Double) -> Int): List<Double?> {
    val used = DoubleArray(24); val seen = DoubleArray(24)
    levels.zipWithNext().forEach { (a, b) ->
        val s = b.ts - a.ts
        if (a.charging || b.charging || b.percent > a.percent || s <= 0 || s > 3 * 3600) return@forEach
        var t = a.ts
        while (t < b.ts) { val e = minOf(b.ts, t + 300); val h = hourOf(t); used[h] += (a.percent - b.percent) * (e - t) / s; seen[h] += e - t; t = e }
    }
    return List(24) { h -> if (seen[h] < 3 * 3600) null else used[h] / (seen[h] / 3600) }
}

/** What the watch's battery holds when full, in mAh: the design capacity its battery chip gives. */
const val BATTERY_MAH = 481.0
