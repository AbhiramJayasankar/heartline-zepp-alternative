package dev.heartline.analytics

import java.io.Reader
import kotlin.math.*

/** ppg.retime: integrate a local clock from the running maximum of burst arrival stamps. */
fun retime(t: DoubleArray, window: Int = 125): DoubleArray {
    if (t.size < 4) return DoubleArray(t.size) { t[it] - t[0] }
    require(window >= 2)
    val m = t.copyOf()
    for (i in 1 until m.size) m[i] = max(m[i], m[i - 1])
    val out = DoubleArray(t.size)
    val half = window / 2
    for (i in 1 until t.size) {
        val a = max(0, i - half)
        val b = min(t.lastIndex, i + half)
        val span = m[b] - m[a]
        val rate = (if (span > 0) (b - a) / span else 25.0).coerceIn(10.0, 80.0)
        out[i] = out[i - 1] + 1 / rate
    }
    val total = m.last() - m[0]
    if (out.last() > 0 && total > 0) {
        val scale = total / out.last()
        for (i in out.indices) out[i] *= scale
    }
    return out
}

/** Arrival timestamps are Unix seconds, accelerometer samples are already in g (CSV units). */
fun makeRecording(
    ppgT: DoubleArray, ppg: DoubleArray, accT: DoubleArray = doubleArrayOf(),
    acc: Array<FloatArray> = emptyArray(),
    watchClock: Boolean = false,
): Recording {
    require(ppgT.size == ppg.size && accT.size == acc.size && acc.all { it.size == 3 })
    val start = ppgT.firstOrNull() ?: 0.0
    if (watchClock) return Recording(start, DoubleArray(ppgT.size) { ppgT[it] - start }, ppg.copyOf(),
        DoubleArray(accT.size) { accT[it] - start }, Array(acc.size) { acc[it].copyOf() }, watchClock = true)
    if (ppg.size < 2) return Recording(start, DoubleArray(ppg.size), ppg.copyOf(), doubleArrayOf(), emptyArray())
    val at = if (accT.size > 3) retime(accT).also { t ->
        val offset = accT[0] - start
        for (i in t.indices) t[i] += offset
    } else DoubleArray(accT.size) { accT[it] - start }
    return Recording(start, retime(ppgT), ppg.copyOf(), at, Array(acc.size) { acc[it].copyOf() },
        ppgArrivalT = DoubleArray(ppgT.size) { ppgT[it] - start })
}

fun readRecordingCsv(reader: Reader): Recording {
    val lines = reader.buffered()
    val header = lines.readLine()?.removePrefix("\uFEFF")?.let(::csvFields) ?: emptyList()
    if (header.isEmpty()) return makeRecording(doubleArrayOf(), doubleArrayOf())
    val columns = header.withIndex().associate { it.value to it.index }
    val pt = ArrayList<Double>()
    val p = ArrayList<Double>()
    val at = ArrayList<Double>()
    val a = ArrayList<FloatArray>()
    val gt = ArrayList<Double>(); val g = ArrayList<FloatArray>()
    val mt = ArrayList<Double>(); val m = ArrayList<FloatArray>()
    val pw = ArrayList<Double>(); val aw = ArrayList<Double>()
    val gw = ArrayList<Double>(); val mw = ArrayList<Double>()
    lines.lineSequence().filter { it.isNotBlank() }.forEach { line ->
        val row = csvFields(line)
        fun field(name: String) = row.getOrElse(columns.getValue(name)) { "" }
        val watch = columns["wts"]?.let { row.getOrNull(it)?.toDoubleOrNull() } ?: Double.NaN
        when (field("kind")) {
            "ppg" -> if (field("ppg").isNotEmpty()) { pt.add(field("ts").toDouble()); p.add(field("ppg").toDouble()); pw.add(watch) }
            "accel" -> if (field("ax").isNotEmpty()) {
                at.add(field("ts").toDouble())
                aw.add(watch)
                a.add(floatArrayOf(field("ax").toFloat(), field("ay").toFloat(), field("az").toFloat()))
            }
            "gyro", "mag" -> if (field("ax").isNotEmpty()) {
                val times = if (field("kind") == "gyro") gt else mt
                val values = if (field("kind") == "gyro") g else m
                times.add(field("ts").toDouble())
                (if (field("kind") == "gyro") gw else mw).add(watch)
                values.add(floatArrayOf(field("ax").toFloat(), field("ay").toFloat(), field("az").toFloat()))
            }
        }
    }
    if ("wts" in columns) return watchRecording(pt, p, at, a, gt, g, mt, m, pw, aw, gw, mw)
    val legacy = makeRecording(pt.toDoubleArray(), p.toDoubleArray(), at.toDoubleArray(), a.toTypedArray())
    val start = pt.firstOrNull() ?: listOfNotNull(at.firstOrNull(), gt.firstOrNull(), mt.firstOrNull()).minOrNull() ?: 0.0
    return legacy.copy(start = start,
        accT = if (p.size >= 2) legacy.accT else at.map { it - start }.toDoubleArray(),
        acc = if (p.size >= 2) legacy.acc else a.toTypedArray(),
        accArrivalT = at.map { it - start }.toDoubleArray(),
        gyroT = gt.map { it - start }.toDoubleArray(), gyro = g.toTypedArray(),
        magT = mt.map { it - start }.toDoubleArray(), mag = m.toTypedArray())
}

/** A common watch origin aligns every sensor. Empty wts cells are arrival fallbacks,
 * translated with the nearest valid epoch/watch pair rather than retimed across a gap. */
internal fun watchRecording(
    pt: List<Double>, p: List<Double>, at: List<Double>, a: List<FloatArray>,
    gt: List<Double>, g: List<FloatArray>, mt: List<Double>, m: List<FloatArray>,
    pw: List<Double>, aw: List<Double>, gw: List<Double>, mw: List<Double>,
): Recording {
    val start = pt.firstOrNull() ?: listOfNotNull(at.firstOrNull(), gt.firstOrNull(), mt.firstOrNull()).minOrNull() ?: 0.0
    val pairs = listOf(pt to pw, at to aw, gt to gw, mt to mw)
    val anchor = pairs.firstNotNullOfOrNull { (t, w) -> w.indices.firstOrNull { w[it].isFinite() }?.let { t[it] to w[it] } }
    val origin = anchor?.let { it.second - (it.first - start) } ?: 0.0
    fun times(t: List<Double>, w: List<Double>): DoubleArray {
        val valid = w.indices.filter { w[it].isFinite() }
        var j = 0
        val out = DoubleArray(t.size) { i ->
            while (j < valid.lastIndex && abs(valid[j + 1] - i) <= abs(valid[j] - i)) j++
            if (w[i].isFinite()) w[i] - origin else valid.getOrNull(j)?.let { w[it] - origin + t[i] - t[it] } ?: (t[i] - start)
        }
        // A delayed unstamped packet can overlap the next authoritative stamp on the
        // phone clock. Only reconstruct that missing block; keep every stamped time exact.
        val step = median(valid.zipWithNext().map { (a, b) -> (w[b] - w[a]) / (b - a) }.toDoubleArray())
            .takeIf { it.isFinite() && it > 0 } ?: .04
        var first = 0
        while (first < w.size) {
            if (w[first].isFinite()) { first++; continue }
            var end = first + 1
            while (end < w.size && !w[end].isFinite()) end++
            val left = out.getOrNull(first - 1)
            val right = out.getOrNull(end)
            val overlaps = (first until end).any { i ->
                (i > 0 && out[i] <= out[i - 1]) || (right != null && out[i] >= right)
            }
            if (overlaps && (left != null || right != null)) for (i in first until end) out[i] = when {
                left != null && right != null -> left + (right - left) * (i - first + 1) / (end - first + 1)
                left != null -> max(out[i], left + (i - first + 1) * step)
                else -> right!! - (end - i) * step
            }
            first = end
        }
        return out
    }
    val ptime = times(pt, pw)
    val keep = ArrayList<Int>()
    var run = 0
    for (i in p.indices) {
        if (i > 0 && ptime[i] - ptime[i - 1] > 1) run = i
        if (ptime[i] - ptime[run] < .4 - 1e-9) continue
        // Also remove a longer low LED-settling plateau, using the following second.
        if (ptime[i] - ptime[run] < 2) {
            val end = ptime.lowerBound(ptime[i] + 1)
            val next = median(p.subList(i, max(i + 1, end)).toDoubleArray())
            if (p[i] < .4 * next) continue
        }
        keep += i
    }
    val accTime = times(at, aw)
    return Recording(start, keep.map { ptime[it] }.toDoubleArray(), keep.map { p[it] }.toDoubleArray(), accTime, a.toTypedArray(),
        times(gt, gw), g.toTypedArray(), times(mt, mw), m.toTypedArray(), accTime,
        ppgArrivalT = keep.map { pt[it] - start }.toDoubleArray(), watchClock = true)
}

private fun csvFields(line: String): List<String> {
    val fields = ArrayList<String>(6)
    val field = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i++]
        when {
            c == '"' && quoted && i < line.length && line[i] == '"' -> { field.append('"'); i++ }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> { fields.add(field.toString()); field.setLength(0) }
            else -> field.append(c)
        }
    }
    fields.add(field.toString())
    return fields
}

internal data class Motion(val t: DoubleArray, val g: DoubleArray)

/**
 * Beats are set aside where the wrist moves more than this (g, [motionSeries]). Measured on 191 daytime and 183
 * overnight checks (Nov 2026, research/heartcheck-motion.md): asleep the level sits near 0.005 g; within a check, beats
 * taken at 0.010-0.015 g varied beat to beat like the quiet ones (ratio 1.01), from 0.015 g on they varied 27-66% more.
 */
const val MOVING_G = 0.015

/**
 * How much the wrist moves, every 0.5 s: the spread of the accelerometer over the 2 s around it, summed over its
 * three axes (the square root of the summed variances, in g). Until 0.10.x this was the spread of the acceleration's
 * size only, which stays near 1 g while the wrist turns, so a hand rotating on a desk looked still.
 */
internal fun motionSeries(rec: Recording): Motion {
    if (rec.acc.size < 10) return Motion(doubleArrayOf(), doubleArrayOf())
    val t = grid(0.0, max(rec.accT.last(), 0.0) + 0.5, 0.5)
    var left = 0
    var right = 0
    val g = DoubleArray(t.size) { i ->
        while (left < rec.accT.size && rec.accT[left] < t[i] - 1) left++
        while (right < rec.accT.size && rec.accT[right] < t[i] + 1) right++
        if (right - left < 5) 0.0 else {
            var total = 0.0
            for (k in 0..2) {
                var sum = 0.0
                for (j in left until right) sum += rec.acc[j][k]
                val m = sum / (right - left)
                var ss = 0.0
                for (j in left until right) ss += (rec.acc[j][k] - m).pow(2)
                total += ss / (right - left)
            }
            sqrt(total)
        }
    }
    return Motion(t, g)
}

internal data class Beats(
    val times: DoubleArray = doubleArrayOf(), val good: BooleanArray = booleanArrayOf(),
    val amplitude: DoubleArray = doubleArrayOf(), val baseline: DoubleArray = doubleArrayOf(),
    val filtered: DoubleArray = doubleArrayOf(), val notes: List<String> = emptyList(),
)

/** scipy.find_peaks order: local maxima (plateau midpoint), distance by height, then prominence. */
internal fun findPeaks(y: DoubleArray, distance: Int, prominence: Double): IntArray {
    val candidates = ArrayList<Int>()
    var i = 1
    while (i < y.lastIndex) {
        if (y[i] > y[i - 1]) {
            var end = i
            while (end < y.lastIndex && y[end + 1] == y[i]) end++
            if (end < y.lastIndex && y[end] > y[end + 1]) candidates.add((i + end) / 2)
            i = end + 1
        } else i++
    }
    val keep = BooleanArray(candidates.size) { true }
    // Resolve exact height ties right-to-left. NumPy's default quicksort tie order is
    // unspecified (visible on constant nonzero inputs containing only filter roundoff).
    val priority = candidates.indices.sortedWith(compareBy<Int> { y[candidates[it]] }.thenBy { it })
    for (k in priority.asReversed()) {
        if (!keep[k]) continue
        var j = k - 1
        while (j >= 0 && candidates[k] - candidates[j] < distance) { keep[j] = false; j-- }
        j = k + 1
        while (j < candidates.size && candidates[j] - candidates[k] < distance) { keep[j] = false; j++ }
    }
    val out = ArrayList<Int>()
    for (k in candidates.indices) {
        if (!keep[k]) continue
        val p = candidates[k]
        var lmin = y[p]
        var rmin = y[p]
        var j = p
        while (j >= 0 && y[j] <= y[p]) { lmin = min(lmin, y[j]); j-- }
        j = p
        while (j < y.size && y[j] <= y[p]) { rmin = min(rmin, y[j]); j++ }
        if (y[p] - max(lmin, rmin) >= prominence) out.add(p)
    }
    return out.toIntArray()
}

internal fun detectBeats(rec: Recording, motion: Motion, expectedHr: Double? = null): Beats {
    if (rec.durationS < 8) return Beats(notes = listOf("Recording too short to find heartbeats (needs at least 8 s)."))
    // Analysis grid (100 Hz), not the sensor rate: interpolation uses actual sample times.
    // Thus filters, refractory distances and template durations work at 25, 50 or changing Hz.
    val t = grid(0.0, rec.ppgT.last(), 0.01)
    val x = interpolate(rec.ppgT, rec.ppg, t)
    val baseline = zeroPhase(x, butterworth(100.0, 0.5))
    val y = zeroPhase(x, butterworth(100.0, 0.5, 4.0))
    // Where the wrist is quiet, on this grid. Polarity, the peak threshold, the beat template and the typical beat
    // size come from quiet time only: movement makes the light signal swing ~8x harder, and taken over the whole check
    // those swings set a threshold most real beats never reach and a template they don't match. Needs 8 s of quiet.
    val still = if (motion.t.isEmpty()) null else interpolate(motion.t, motion.g, t).let { mv -> BooleanArray(t.size) { mv[it] <= MOVING_G } }
        .takeIf { q -> q.count { it } >= 800 }
    val quietCount = still?.count { it } ?: y.size
    val d = DoubleArray(quietCount - if (still == null || still[0]) 1 else 0)
    var at = 0
    for (i in 1 until y.size) if (still == null || still[i]) d[at++] = y[i] - y[i - 1]
    val dm = mean(d)
    var skew = 0.0
    for (v in d) skew += (v - dm).pow(3)
    skew /= d.size * (variance(d).pow(1.5) + 1e-12)
    if (skew < 0) for (i in y.indices) y[i] = -y[i]
    // Green-PPG systolic edges are more stable than rounded peaks at elevated HR.
    // Capture mode uses the same detector/quality pipeline on the rising edge of the
    // polarity-corrected waveform. Live HR sets a refractory distance, never beat times.
    val detector = if (expectedHr == null) y else DoubleArray(y.size) { i ->
        (y[min(y.lastIndex, i + 1)] - y[max(0, i - 1)]) * 50
    }
    // The slope detector uses its own prominence. Only ordinary checks need the two tails.
    val spread = if (expectedHr == null) {
        val quiet = DoubleArray(quietCount)
        at = 0
        for (i in y.indices) if (still == null || still[i]) quiet[at++] = y[i]
        quiet.sort()
        sortedPercentile(quiet, quietCount, 95.0) - sortedPercentile(quiet, quietCount, 5.0)
    } else 0.0
    val distance = expectedHr?.let { (.55 * 60 / it * 100).toInt().coerceAtLeast(20) } ?: 33
    val prominence = if (expectedHr == null) .25 * spread else max(0.0, .3 * percentile(detector, 90.0))
    val peaks = findPeaks(detector, distance, prominence)
    if (peaks.size < 4) return Beats(filtered = y,
        notes = listOf("Too few clear heartbeats; the watch may be loose or off the wrist."))
    val times = DoubleArray(peaks.size) { i ->
        val p = peaks[i]
        val den = detector[p - 1] - 2 * detector[p] + detector[p + 1]
        (p + if (den != 0.0) 0.5 * (detector[p - 1] - detector[p + 1]) / den else 0.0) / 100
    }
    val amplitude = DoubleArray(peaks.size) { i ->
        val p = peaks[i]
        val lo = if (i > 0) peaks[i - 1] else max(0, p - 60)
        var low = detector[lo]
        for (j in lo..p) low = min(low, detector[j])
        detector[p] - low
    }
    // During exercise recovery a fixed 750 ms template can span two beats. Keep the
    // existing check-session defaults; captures may shorten it using simultaneous live HR.
    val before = expectedHr?.let { (3000 / it).roundToInt().coerceIn(10, 75) } ?: 30
    val after = expectedHr?.let { (3000 / it).roundToInt().coerceIn(10, 75) } ?: 45
    val valid = BooleanArray(peaks.size) { peaks[it] - before >= 0 && peaks[it] + after < y.size }
    val windows = Array(peaks.size) { i -> if (valid[i]) y.copyOfRange(peaks[i] - before, peaks[i] + after) else null }
    val quietPeak = BooleanArray(peaks.size) { still?.get(peaks[it]) ?: true }
    val stack = windows.filterIndexed { i, w -> w != null && quietPeak[i] }.filterNotNull().takeIf { it.size >= 3 } ?: windows.filterNotNull()
    val template = if (stack.size >= 3) DoubleArray(before + after) { j -> median(DoubleArray(stack.size) { stack[it][j] }) } else null
    val medAmp = amplitude.filterIndexed { i, _ -> quietPeak[i] }.takeIf { it.size >= 3 }?.let { median(it.toDoubleArray()) } ?: median(amplitude)
    val good = BooleanArray(peaks.size) { i ->
        valid[i] && template != null && correlation(windows[i]!!, template) >= 0.80 &&
            amplitude[i] > 0.3 * medAmp && amplitude[i] < 3.0 * medAmp
    }
    if (rec.watchClock) {
        // Never qualify interpolated beats across a packet-loss/reconnect gap or LED warm-up.
        for (i in good.indices) {
            val at = rec.ppgT.lowerBound(times[i])
            if (at == 0 || at == rec.ppgT.size || rec.ppgT[at] - rec.ppgT[at - 1] > .5) good[i] = false
        }
    }
    val notes = ArrayList<String>()
    if (motion.t.isNotEmpty()) {
        val mv = interpolate(motion.t, motion.g, times)
        var dropped = 0
        for (i in good.indices) if (mv[i] > MOVING_G) { good[i] = false; dropped++ }
        if (dropped > 0) notes.add("$dropped beats dropped because the wrist was moving.")
    }
    return Beats(times, good, amplitude, interpolate(t, baseline, times), y, notes)
}
