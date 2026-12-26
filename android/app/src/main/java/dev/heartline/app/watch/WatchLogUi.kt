package dev.heartline.app.watch

import dev.heartline.app.DayPoint
import dev.heartline.app.SeriesPoint
import dev.heartline.app.numbers
import dev.heartline.analytics.BATTERY_MAH
import dev.heartline.analytics.PowerUse
import dev.heartline.service.phone.DiaryStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What the watch writes down about itself, for the Battery, Screen, Diary, Notifications and Numbers pages. */
interface WatchLogSource {
    /** Changes when there is something new to read; the pages ask again then. */
    val version: Flow<Long>
    val diary: StateFlow<DiaryStatus>
    /** Reads the watch's diary now; returns what came of it in words. */
    suspend fun saveDiary(): String
    suspend fun battery(days: Int): BatteryPageUi
    suspend fun batteryDay(date: LocalDate): BatteryDayUi
    suspend fun diaryDay(date: LocalDate): DiaryDayUi
    /** Every touch ever saved. */
    suspend fun touches(): List<TouchUi>
    suspend fun screen(days: Int): ScreenPageUi
    suspend fun screenDay(date: LocalDate): List<WakeUi>
    suspend fun notes(days: Int): NotesPageUi
    suspend fun numbers(): NumbersUi
    suspend fun hrvDay(date: LocalDate): HrvDayUi
}

data class SpanUi(val from: Double, val to: Double, val label: String)
/** [mah] and [percent] of a full battery that [use] took, over [minutes] of it running. */
data class UseUi(val use: PowerUse, val mah: Double, val percent: Double, val minutes: Double)
/** What a use costs while it runs: percent of a full battery an hour, how far off that may be, and the minutes of it measured. */
data class CostUi(val use: PowerUse, val perHour: Double, val sdPerHour: Double, val measuredMin: Double)
data class ChargeUi(val from: Double, val to: Double, val start: Int, val end: Int)
data class LifeUi(val from: Double, val to: Double, val start: Int, val end: Int, val fullHours: Double)
/** A workout or capture and the battery it took; [measured] when the diary timed it minute by minute, else from the levels before and after. */
data class DrainUi(val label: String, val start: Long, val minutes: Int, val percent: Double, val measured: Boolean) {
    val perHour: Double get() = if (minutes <= 0) 0.0 else percent * 60 / minutes
}
data class DayUseUi(val date: LocalDate, val percent: Double, val uses: List<UseUi>)
data class BatteryPageUi(
    val level: Int? = null, val charging: Boolean = false, val hoursLeft: Double? = null,
    /** Percent over the chosen days, and when it was on the charger. */
    val levels: List<SeriesPoint> = emptyList(), val charges: List<SpanUi> = emptyList(), val from: Double = 0.0, val to: Double = 0.0,
    /** Where it went over the chosen days: biggest first. */
    val uses: List<UseUi> = emptyList(), val usedPercent: Double = 0.0, val days: List<DayUseUi> = emptyList(),
    val costs: List<CostUi> = emptyList(), val measuredMin: Int = 0,
    val byHour: List<Double?> = emptyList(),
    val drains: List<DrainUi> = emptyList(), val lives: List<LifeUi> = emptyList(), val chargeLog: List<ChargeUi> = emptyList(),
    /** The last charge as the battery chip saw it: milliamps going in, and percent. */
    val lastCharge: List<SeriesPoint> = emptyList(), val lastChargeLevel: List<SeriesPoint> = emptyList(),
    val volts: Double? = null, val tempC: Int? = null, val tempMax: Int? = null, val capacity: Double? = null, val designCapacity: Double = BATTERY_MAH,
    /** What saving the diary itself took a day, percent. */
    val diaryPerDay: Double? = null,
)
/** One day's battery a minute at a time, with what ran. */
data class BatteryDayUi(
    val date: LocalDate, val dayStart: Double, val mA: List<SeriesPoint> = emptyList(), val percent: List<SeriesPoint> = emptyList(),
    val screen: List<SeriesPoint> = emptyList(), val running: List<Pair<PowerUse, SpanUi>> = emptyList(), val charging: List<SpanUi> = emptyList(),
    val asleep: List<SpanUi> = emptyList(), val notes: List<Double> = emptyList(), val uses: List<UseUi> = emptyList(), val usedPercent: Double = 0.0,
)

data class TouchUi(val t: Double, val x: Float, val y: Float)
data class MarkUi(val t: Double, val label: String)
data class DiaryDayUi(
    val date: LocalDate, val dayStart: Double, val covered: List<SpanUi> = emptyList(),
    val touches: List<TouchUi> = emptyList(), val raises: List<Double> = emptyList(), val lowers: List<Double> = emptyList(), val flips: List<Double> = emptyList(),
    val palms: List<Double> = emptyList(), val buzzes: List<Double> = emptyList(), val buttons: List<Double> = emptyList(),
    val wakes: List<Pair<String, Int>> = emptyList(), val pages: List<MarkUi> = emptyList(),
    /** How likely the watch thought it, each minute, that you were asleep, in percent. */
    val asleep: List<SeriesPoint> = emptyList(), val sleepSpans: List<SpanUi> = emptyList(),
    val hrv: List<SeriesPoint> = emptyList(), val restingHr: Int? = null, val rhythmChecks: Int = 0, val breathing: List<SeriesPoint> = emptyList(),
    val totals: Map<String, Long> = emptyMap(), val totalsAt: Double? = null,
    val savedDays: Int = 0, val copies: Int = 0, val copyBytes: Long = 0,
)

/** One time the screen lit, for [seconds]; [by] and [off] say what lit it and why it went off, when known. */
data class WakeUi(val t: Double, val seconds: Int, val by: String?, val off: String?, val asleep: Boolean = false)
data class CountUi(val label: String, val count: Int, val note: String? = null)
data class ScreenPageUi(
    val days: List<ScreenDayUi> = emptyList(), val total: Int = 0, val typical: Int = 0, val typicalLitMin: Int = 0,
    /** Wake-ups on an average day in each quarter of an hour from midnight, and for each weekday (Monday first) and hour. */
    val quarters: List<Float> = emptyList(), val week: List<List<Float>> = emptyList(),
    val lengths: List<CountUi> = emptyList(), val offs: List<CountUi> = emptyList(), /** What lit it. */ val bys: List<CountUi> = emptyList(), val everyMin: Double? = null,
    val records: List<CountUi> = emptyList(), val perNight: Int? = null, val morningWithin5: Int? = null, val perWorkoutHour: List<CountUi> = emptyList(),
)
data class ScreenDayUi(val date: LocalDate, val count: Int, val litMin: Int)

data class NoteUi(val t: Double, val app: String, val from: String, val text: String?)
data class PersonUi(val name: String, val count: Int, val last: Double)
data class NotesPageUi(
    val total: Int = 0, val people: List<PersonUi> = emptyList(), val byHour: List<Int> = emptyList(), val perDay: List<DayPoint> = emptyList(),
    val feed: List<NoteUi> = emptyList(), val arrived: Int = 0, val shown: Int = 0, val apps: List<CountUi> = emptyList(),
)

data class NumbersUi(
    val beatsTotal: Long = 0, val beatsDay: Int? = null, val hrLow: MarkedUi? = null, val hrHigh: MarkedUi? = null,
    val stepsTotal: Long = 0, val stepsBest: MarkedUi? = null, val stepsMinute: MarkedUi? = null,
    val alexa: Int = 0, val alexaAnswered: Int = 0, val alexaErrors: Int = 0, val alexaByHour: List<Int> = emptyList(),
    val counts: List<CountUi> = emptyList(), val restarts: List<MarkUi> = emptyList(), val since: Double? = null,
)
data class MarkedUi(val value: Int, val at: Double)

/** A day's HRV from both sources: [own] Heartline's, [filled] the watch's where Heartline had none, at Heartline's level. */
data class HrvDayUi(
    val date: LocalDate, val dayStart: Double, val own: List<SeriesPoint> = emptyList(), val filled: List<SeriesPoint> = emptyList(),
    val asleep: Double? = null, val awake: Double? = null, val awakeByHour: List<Double?> = emptyList(), val hoursCovered: Int = 0, val ownHours: Int = 0, val pairs: Int = 0,
)
