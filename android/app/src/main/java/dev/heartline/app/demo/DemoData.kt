package dev.heartline.app.demo

import dev.heartline.app.CaptureActivityUi
import dev.heartline.app.CaptureAnalysisUi
import dev.heartline.app.CardioUi
import dev.heartline.app.PulseUi
import dev.heartline.app.PulseWindowUi
import dev.heartline.app.RecoveryPointUi
import dev.heartline.app.RepUi
import dev.heartline.app.RestUi
import dev.heartline.app.SegmentUi
import dev.heartline.app.SeriesPoint
import dev.heartline.app.SetUi
import dev.heartline.app.WorkoutDetailUi
import dev.heartline.app.ZoneTimeUi
import dev.heartline.app.capture.downsampleWorkoutSeries
import dev.heartline.app.capture.kilometreLaps
import dev.heartline.app.capture.workoutGait

/** A plausible 60-minute gym session: 45 min of lifting sets, then 15 min on the treadmill. */
internal fun demoCapture(): CaptureAnalysisUi {
    val start = System.currentTimeMillis() / 1000 - 7200
    val sets = (0 until 14).map { i ->
        val s = 120.0 + i * 180; val group = i / 4; val reps = 8 + (i % 3) * 2; val tempo = 2.6 + group * 0.8
        val arc = listOf(140.0, 40.0, 25.0, 12.0)[group]
        val detail = (0 until reps).map { k ->
            val d = tempo + k * (if (i % 4 == 3) 0.12 else 0.03)
            RepUi(s + 4 + k * tempo, d, d * 0.7, d * 0.3, arc * (if (k == reps - 1 && i % 4 == 3) 0.7 else 1.0 - 0.04 * kotlin.math.sin(k * 1.7)))
        }
        SetUi(s, s + 45, reps, 118 + i % 5 * 4, 132 + i % 4 * 6, tempo, detail, group, "Strength training",
            if (i % 4 == 3) 0.12 else 0.03, i % 4 == 3, 108 + group * 4, 10 + i % 4 * 3)
    }
    val rests = sets.zipWithNext { a, b -> RestUi(a.end, b.start, a.peakHr, 98 + (a.reps % 3) * 3, 24 + (a.reps % 4) * 3) }
    val hr = (0..720).map { k -> val t = k * 5.0; val inSet = sets.any { t in it.start..it.end }
        SeriesPoint(t, when { t > 2700 -> 128.0 + (t - 2700) / 60; inSet -> 130.0; else -> 104.0 } + 4 * kotlin.math.sin(k / 3.0)) }
    val motion = (0..720).map { k -> val t = k * 5.0; SeriesPoint(t, if (t > 2700) 0.45 else if (sets.any { t in it.start..it.end }) 0.6 else 0.05) }
    return CaptureAnalysisUi(
        "demo-gym", "Gym", start, 3600, 121, 158, 86,
        listOf(ZoneTimeUi(1, "Warm-up", 95, 114, 1320), ZoneTimeUi(2, "Fat burn", 114, 133, 1500), ZoneTimeUi(3, "Aerobic", 133, 152, 660), ZoneTimeUi(4, "Threshold", 152, 171, 120), ZoneTimeUi(5, "Max", 171, null, 0)),
        96.0, 412, 2140, hr, motion,
        listOf(SegmentUi(0.0, 2700.0, "lifting", 116, null), SegmentUi(2700.0, 3600.0, "walking", 134, 118)),
        sets, rests, "Watch heart rate, checked against the raw pulse", listOf("Pulse was noisy during sets; heart rate in sets comes from the watch's own reading."),
        activities = listOf(CaptureActivityUi(10.0, 2690.0, "Strength training", 2680, 0, 610, 402, 117, 150),
            CaptureActivityUi(2700.0, 3600.0, "Treadmill", 612, 683, 935, 137, 152, 171)),
        recovery = listOf(0 to 0.0, 20 to -6.2, 40 to -9.1, 60 to -10.3, 80 to -9.6, 100 to -8.8, 120 to -8.5, 140 to -6.9, 160 to -4.1).map { (t, d) -> RecoveryPointUi(t, d, 13) },
        floor = (0 until 12).map { k -> SeriesPoint(k * 300.0, if (k < 9) 100.0 + k * 3 else 140.0 + (k - 9) * 4) },
        workS = 14 * 45, restS = 13 * 135,
        cardio = listOf(CardioUi(2700.0, 3600.0, "walking", "Treadmill", 152, 165, 171, 160, 0.8, 25, 40, 73, 118, 683, 3.7)),
        pulse = demoPulse(),
    )
}

internal fun demoPulse(): PulseUi {
    val fs = 25.0; val ibi = 0.52
    val beats = (0 until 23).map { k -> 0.2 + k * ibi + 0.015 * kotlin.math.sin(k * 0.9) }
    val wave = (0 until (12 * fs).toInt()).map { i -> val t = i / fs; val ph = beats.lastOrNull { it <= t }?.let { t - it } ?: 0.3
        -kotlin.math.exp(-ph / 0.09) + 0.35 * kotlin.math.exp(-((ph - 0.25) / 0.06).let { it * it }) }
    val pairs = (0 until 220).map { k -> val a = 500.0 + 25 * kotlin.math.sin(k / 9.0) + (k * 37 % 11 - 5); a to a + (k * 53 % 13 - 6) }
    return PulseUi("regular", 268, listOf(
        PulseWindowUi(810.0, 845.0, 64, 112, 114, 37.0, 0.07, "regular"), PulseWindowUi(1310.0, 1345.0, 73, 120, 121, 16.5, 0.033, "regular"),
        PulseWindowUi(1700.0, 1725.0, 40, 96, 117, 60.0, 0.21, "unreliable"), PulseWindowUi(2410.0, 2440.0, 55, 115, 116, 18.0, 0.034, "regular"),
    ), 0.05, 0.82, 0, pairs, wave, fs, 1318.0, beats, listOf("Wellness estimate from the watch's optical sensor, not a medical diagnosis."))
}

/** A demo run-walk: a 5-minute walk, then 2 minutes running and 90 s walking ten times, then walking again. */
internal class DemoRunWalk(val cadence: DoubleArray, val speed: DoubleArray, val hr: IntArray) {
    fun detail(track: List<dev.heartline.protocol.TrackPoint>): WorkoutDetailUi {
        fun pts(x: DoubleArray) = x.indices.map { dev.heartline.protocol.WorkoutValuePoint(it, x[it]) }
        val stride = DoubleArray(cadence.size) { if (cadence[it] > 125) 105.0 else 78.0 }
        val dist = speed.sum()
        val splits = ArrayList<dev.heartline.protocol.WorkoutSplit>(); var acc = 0.0; var last = 0
        speed.forEachIndexed { t, v -> acc += v; if (acc >= 1000 * (splits.size + 1)) { splits += dev.heartline.protocol.WorkoutSplit(t, t - last, t); last = t } }
        return WorkoutDetailUi(activeS = cadence.size, avgPaceSPerKm = cadence.size * 1000.0 / dist, avgSpeedKmh = dist / cadence.size * 3.6, avgCadence = cadence.average().toInt(),
            speedKmh = downsampleWorkoutSeries(speed.indices.map { SeriesPoint(it.toDouble(), speed[it] * 3.6) }),
            cadence = downsampleWorkoutSeries(cadence.indices.map { SeriesPoint(it.toDouble(), cadence[it]) }),
            gait = workoutGait(pts(cadence), pts(speed), pts(stride), track, cadence.size),
            laps = kilometreLaps(splits, track, cadence.size, dist.toInt()))
    }
}

internal fun demoRunWalk(seconds: Int): DemoRunWalk {
    val cadence = DoubleArray(seconds); val speed = DoubleArray(seconds); val hr = IntArray(seconds)
    var h = 105.0
    for (t in 0 until seconds) {
        val k = t - 300
        val running = t >= 300 && k < 2100 && k % 210 < 120
        cadence[t] = (if (running) 150.0 + 3 * kotlin.math.sin(t / 37.0) else 99.0 + 3 * kotlin.math.sin(t / 23.0)).let { kotlin.math.round(it) }
        speed[t] = if (running) 2.85 + 0.15 * kotlin.math.sin(t / 51.0) else 1.45
        h += ((if (running) 168.0 + k / 210 * 1.2 else 128.0) - h) / (if (running) 32.0 else 48.0)
        hr[t] = h.toInt()
    }
    return DemoRunWalk(cadence, speed, hr)
}

/** The same shape as a capture, as the wrist sees it: 5-second motion and heart rate, gait segments with cadence. */
internal fun demoRunCapture(start: Long): CaptureAnalysisUi {
    val run = demoRunWalk(3600 - 600)
    val n = 3600
    val segments = ArrayList<SegmentUi>()
    fun kindAt(t: Int) = if (t < 300) "rest" else if (t >= 3300) "walking" else if (run.cadence[t - 300] > 125) "running" else "walking"
    var a = 0
    for (t in 1..n) if (t == n || kindAt(t) != kindAt(a)) {
        val cad = if (kindAt(a) == "rest") null else ((a until t).map { u -> if (u - 300 in run.cadence.indices) run.cadence[u - 300] else 100.0 }.average()).toInt()
        val hrs = (a until t).map { u -> if (u - 300 in run.hr.indices) run.hr[u - 300] else 96 }
        segments += SegmentUi(a.toDouble(), t.toDouble(), kindAt(a), hrs.average().toInt(), cad); a = t
    }
    val hr = (0 until n step 5).map { t -> SeriesPoint(t.toDouble(), (if (t - 300 in run.hr.indices) run.hr[t - 300] else 96).toDouble()) }
    val motion = (0 until n step 5).map { t -> SeriesPoint(t.toDouble(), when (kindAt(t)) { "running" -> 0.95; "walking" -> 0.32; else -> 0.03 }) }
    val beats = hr.map { it.v }
    return CaptureAnalysisUi("demo-run", "Run", start, n, beats.average().toInt(), beats.max().toInt(), beats.min().toInt(),
        listOf(ZoneTimeUi(1, "Warm-up", 95, 114, 480), ZoneTimeUi(2, "Fat burn", 114, 133, 900), ZoneTimeUi(3, "Aerobic", 133, 152, 840), ZoneTimeUi(4, "Threshold", 152, 171, 1200), ZoneTimeUi(5, "Max", 171, null, 180)),
        142.0, 455, 6120, hr, motion, segments, emptyList(), emptyList(), "Watch live HR (HR_MEASURE), 17 s corrected from the raw pulse",
        listOf("Heart rate comes from the watch's live HR_MEASURE notifications, except 17 s where the watch had locked onto your step rate: there it comes from the raw pulse with the movement taken out (148 to 163 bpm)."),
        activities = listOf(CaptureActivityUi(300.0, 3300.0, "Outdoor running", 3000, 5210, 5980, 412, 148, 172)))
}
