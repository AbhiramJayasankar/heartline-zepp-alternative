package dev.heartline.app.capture

import dev.heartline.app.CaptureActivityUi
import dev.heartline.app.CaptureAnalysisUi
import dev.heartline.app.CaptureItemUi
import dev.heartline.app.CaptureRunUi
import dev.heartline.app.CardioUi
import dev.heartline.app.GpsLiveUi
import dev.heartline.app.PulseUi
import dev.heartline.app.PulseWindowUi
import dev.heartline.app.RecoveryPointUi
import dev.heartline.app.RepUi
import dev.heartline.app.RestUi
import dev.heartline.app.SegmentUi
import dev.heartline.app.SeriesPoint
import dev.heartline.app.SetUi
import dev.heartline.app.ZoneTimeUi
import dev.heartline.app.json
import dev.heartline.app.ui
import dev.heartline.analytics.*
import dev.heartline.analytics.captureLoad
import dev.heartline.service.capture.CaptureSession
import dev.heartline.service.phone.PhoneTrackLive
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

internal fun CaptureResult.captureUi(id: String) = CaptureAnalysisUi(
    id, label, start.toLong(), durationS.roundToInt(), avgHr, maxHr, minHr,
    zones.map { ZoneTimeUi(it.zone, zoneName(it.zone), it.lowBpm, it.highBpm, it.seconds) }, load, calories, steps,
    hr.map { SeriesPoint(it.t, it.v) }, motion.map { SeriesPoint(it.t, it.v) },
    segments.map { SegmentUi(it.start, it.end, it.kind, it.avgHr, it.cadenceSpm) },
    sets.map { it.ui() },
    rests.map { RestUi(it.start, it.end, it.startHr, it.endHr, it.drop60) }, hrSource, notes,
    activities.map { CaptureActivityUi(it.start, it.end, it.type, it.activeS, it.distanceM, it.steps, it.calories, it.avgHr, it.maxHr) },
    recovery.map { RecoveryPointUi(it.t, it.delta, it.n) }, floor.map { SeriesPoint(it.t, it.v) }, workS, restS,
    cardio.map { CardioUi(it.start, it.end, it.kind, it.name, it.avgHr, it.steadyHr, it.peakHr, it.riseTauS,
        it.driftPerMin, it.drop60, it.drop120, it.recoveryTauS, it.cadenceSpm, it.distanceM, it.speedKmh) },
    pulse?.let { p -> PulseUi(p.status, p.usableS, p.windows.map { PulseWindowUi(it.start, it.end, it.beats,
        it.hrPpg, it.hrWatch, it.rmssdMs, it.nrmssd, it.status) }, p.nrmssd, p.entropy, p.ectopic,
        p.pairs, p.excerpt, p.excerptFs, p.excerptStart, p.excerptBeats, p.notes) },
    logMatched, logTotal, unlogged.map { it.ui() }, hrSeconds, loadMaxHr, loadSex)

/**
 * The capture with its load scored for today's resting heart rate [rest]: that moves a beat or two as days pass, and
 * scoring it again from the stored seconds is instant, where analysing the recording again takes seconds.
 */
internal fun CaptureAnalysisUi.withRest(rest: Int?): CaptureAnalysisUi =
    if (hrSeconds.isEmpty() || loadMaxHr == null) this
    else copy(load = captureLoad(hrSeconds, rest?.toDouble(), loadMaxHr, loadSex))

private fun CaptureSet.ui() = SetUi(start, end, reps, avgHr, peakHr, tempoS,
    repDetail.map { RepUi(it.t, it.durationS, it.slowS, it.fastS, it.arcDeg) }, group, activity,
    slowdownS, partialLast, startHr, hrRise, exercise, setLabel, loadKg, loggedReps, warmUp, source)

/** What the captures list and a capture's name need from its analysis, which itself can be 100 KB. [of]: the analysis it was made from. */
internal data class CaptureSummary(
    val of: Int, val start: Long, val durationS: Int, val avgHr: Int?, val load: Double?, val onFoot: Boolean, val ride: Boolean,
    val setExercises: List<String?>, val watchWorkouts: List<String>, val cardio: List<String>,
) {
    fun json(): JSONObject = JSONObject().put("of", of).put("start", start).put("s", durationS).putOpt("hr", avgHr).putOpt("load", load).put("foot", onFoot).put("ride", ride)
        .put("sets", JSONArray(setExercises.map { it ?: JSONObject.NULL })).put("watch", JSONArray(watchWorkouts)).put("cardio", JSONArray(cardio))

    companion object {
        fun from(a: CaptureAnalysisUi, of: Int) = CaptureSummary(of, a.start, a.durationS, a.avgHr, a.load, captureOnFoot(a, captureGait(a)), captureRideS(a) >= 300,
            a.sets.map { it.exercise }, a.activities.map { it.type }, a.cardio.map { it.name ?: it.kind })
        fun parse(j: JSONObject): CaptureSummary {
            fun words(key: String) = j.getJSONArray(key).let { a -> (0 until a.length()).map { if (a.isNull(it)) null else a.getString(it) } }
            return CaptureSummary(j.getInt("of"), j.getLong("start"), j.getInt("s"), if (j.has("hr")) j.getInt("hr") else null, if (j.has("load")) j.getDouble("load") else null,
                j.getBoolean("foot"), j.getBoolean("ride"), words("sets"), words("watch").filterNotNull(), words("cardio").filterNotNull())
        }
    }
}

internal fun CaptureSession.captureItem(result: CaptureSummary?, now: Long) = CaptureItemUi(
    id, label, start, elapsed(now), result?.avgHr, result?.setExercises?.size, result?.load, onFoot = result?.onFoot == true, ride = result?.ride == true)

internal fun CaptureSession.captureProgress(now: Long, hr: Int?, gps: PhoneTrackLive? = null) =
    CaptureRunUi(label, start, plannedS, hr, elapsed(now), samples, error,
        gps?.let { GpsLiveUi(it.fixes, it.distanceM, it.paceSPerKm, it.accuracyM, it.laps, it.lastLapS) })

/** Same zone names as synced workouts, so both pages read alike. */
internal fun zoneName(zone: Int): String = when (zone) { 1 -> "Warm-up"; 2 -> "Fat burn"; 3 -> "Aerobic"; 4 -> "Anaerobic"; else -> "Max" }
