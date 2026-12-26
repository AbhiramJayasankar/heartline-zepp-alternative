package dev.heartline.ui.components

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val clockSecFmt = DateTimeFormatter.ofPattern("HH:mm:ss")
/** Epoch seconds as local clock time; the default x label. */
fun epochClock(t: Double, seconds: Boolean = false): String =
    Instant.ofEpochSecond(t.toLong()).atZone(ZoneId.systemDefault()).format(if (seconds) clockSecFmt else localClock)

/** A clock time for hours-from-midnight, e.g. -1.5 -> "22:30". */
fun clockOf(h: Double): String {
    val m = Math.floorMod(Math.round(h * 60).toInt(), 24 * 60)
    return "%02d:%02d".format(m / 60, m % 60)
}

private val dayTime = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)
internal fun whenOf(t: Double): String = Instant.ofEpochSecond(t.toLong()).atZone(ZoneId.systemDefault()).format(dayTime)
internal fun hoursText(h: Double): String { val m = (h * 60).roundToInt(); val whole = h.roundToInt()
    return when { m < 60 -> "$m min"; m < 1440 -> "${m / 60} h ${m % 60} min"; else -> "${whole / 24} d ${whole % 24} h" } }

fun shortDate(d: LocalDate): String = d.format(monthDayEn)

/** "7h 04m", or "36m" under an hour. */
fun paddedHoursMinutes(min: Int?): String = min?.let { if (it < 60) "${it}m" else "${it / 60}h ${"%02d".format(it % 60)}m" } ?: "–"

fun fmtInt(v: Number?): String = v?.let { "%,d".format(it.toLong()) } ?: "–"
fun fmtOne(v: Double?): String = v?.let { "%.1f".format(it) } ?: "–"
fun hoursMinutes(min: Int?): String = min?.let { if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m" } ?: "–"

internal fun pace(sPerKm: Double?): String = sPerKm?.takeIf { it in 60.0..3600.0 }?.let { minutesSeconds(it.toInt().toLong()) } ?: "–"

internal fun wholeOrOneDecimal(v: Double): String = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else fmtOne(v)
/** [wholeOrOneDecimal] for a text field that is read back with toDoubleOrNull: always a '.' decimal point, whatever the phone's language. */
internal fun fieldNum(v: Double): String = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else String.format(Locale.ROOT, "%.1f", v)

internal fun roundedOneDecimal(v: Double): String = if (abs(v - v.roundToInt()) < 0.05) v.roundToInt().toString() else fmtOne(v)

internal fun trimmedTwoDecimals(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')

internal fun compactNumber(v: Double): String = if (v % 1.0 == 0.0 || v >= 100) "%.0f".format(v) else fmtOne(v)

internal fun groupedCompactNumber(v: Double): String = if (v >= 100 || v % 1.0 == 0.0) "%,.0f".format(v) else fmtOne(v)

// The sharing countdown uses plain digits for minutes and localized digits for seconds.
internal fun countdownClock(s: Long) = "${s / 60}:%02d".format(s % 60)
internal fun minutesSeconds(s: Long) = "%d:%02d".format(s / 60, s % 60)
private fun elapsedClock(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else minutesSeconds(s.toLong())
fun clock(seconds: Double): String = elapsedClock(seconds.toInt())
internal fun roundedClock(seconds: Double) = elapsedClock(seconds.roundToInt().coerceAtLeast(0))

internal val fullDate = DateTimeFormatter.ofPattern("EEEE d MMMM")
internal val fullDateEn = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
internal val fullMonthDayEn = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
internal val localClock = DateTimeFormatter.ofPattern("HH:mm")
internal val monthDay = DateTimeFormatter.ofPattern("d MMM")
internal val monthDayEn = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
internal val shortMonth = DateTimeFormatter.ofPattern("MMM")
internal val shortWeekday = DateTimeFormatter.ofPattern("EEE")
internal val shortWeekdayDay = DateTimeFormatter.ofPattern("EEE d")
internal val shortWeekdayEn = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
internal val weekdayDate = DateTimeFormatter.ofPattern("EEE d MMM")
internal val weekdayDateEn = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
internal val weekdayDateTime = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")
internal val weekdayDayEn = DateTimeFormatter.ofPattern("EEEE d", Locale.ENGLISH)

// Inline date labels follow changes to the phone's formatting locale while the app is running.
internal val DateTimeFormatter.local: DateTimeFormatter get() = withLocale(Locale.getDefault(Locale.Category.FORMAT))
