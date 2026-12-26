package dev.heartline.protocol

import java.time.LocalDateTime
import java.time.ZoneId

/** The kinds of row in the watch log. Times are epoch seconds. */
object LogKind {
    // ---- From the watch's diary (history type 0x07) ----
    /** Each minute: value = battery current in mA (negative while charging), extra = [PowerMinute] as a JSON array. */
    const val POWER = "power"
    /** A finger put on the screen: extra "x,y" in pixels of its 454 by 454 screen. */
    const val TOUCH = "touch"
    const val RAISE = "raise"
    /** The wrist lowered; value 1 or 2 as the watch numbers them. */
    const val LOWER = "lower"
    const val FLIP = "flip"
    const val PALM = "palm"
    /** What lit the screen; value = the watch's message number ([WAKE_REASONS]). */
    const val WAKE = "wake"
    /** A page opened on the watch; value = its number ([WATCH_PAGES]). */
    const val PAGE = "page"
    /** HRV (RMSSD, ms) as the watch measured it; extra "asleep" when it scored the stress on its sleep scale. */
    const val HRV = "hrv"
    /** The watch decided you were asleep, or awake again. Also from its live events. */
    const val SLEEP_IN = "sleep_in"
    const val SLEEP_OUT = "sleep_out"
    /** The day's resting heart rate as the watch works it out. */
    const val REST_HR = "rest_hr"
    /** Its irregular heartbeat check ran (it never says what it found). */
    const val RHYTHM = "rhythm"
    const val BUZZ = "buzz"
    const val BUTTON = "button"
    /** Breaths a minute from the pulse, asleep. */
    const val BREATH = "breath"
    /** Its running totals since it last started ([TOTALS]), extra = JSON object. */
    const val TOTALS = "totals"
    /** What the battery chip says a full charge holds, in mAh. */
    const val CAPACITY = "capacity"
    /** Heartline saved the diary: value = seconds it took, extra = bytes. */
    const val DIARY = "diary"

    // ---- From its event log (0x2C) ----
    /** The screen lit: value = seconds, extra "<why it went off>,<what lit it>,<times touched or raised again while lit>". */
    const val SCREEN = "screen"
    const val NOTE_IN = "note_in"
    const val NOTE_SHOWN = "note_shown"
    /** An app opened; value = its id ([WATCH_APPS]), extra = how (1 by hand, 5 by voice). */
    const val APP = "app"
    const val MUSIC = "music"
    const val ALEXA = "alexa"
    const val ALEXA_ANSWER = "alexa_answer"
    const val ALEXA_ERROR = "alexa_error"
    /** A reply that was more than text; value = its kind (docs/watch-event-log.md). */
    const val ALEXA_CARD = "alexa_card"
    const val REMINDER = "reminder"
    const val FACE = "face"
    const val FACE_ADDED = "face_added"
    /** Put on or taken off the charger; value = percent. */
    const val CHARGER = "charger"
    /** The watch started; value = why ([RESTART_REASONS]). */
    const val RESTART = "restart"
    /** An event nobody has named yet: value = its id, extra = its parameters. */
    const val OTHER = "other"

    // ---- From the phone ----
    /** A battery reading: value = percent, extra "1" while charging. */
    const val BATTERY = "battery"
    /** A notification sent to the watch: extra = JSON {app, from, text}. */
    const val SENT = "sent"
    /** The watch's hourly move reminder, its find-my-phone, and rejected calls, from its live events. */
    const val MOVE = "move"
    const val FIND_PHONE = "find_phone"
    const val CALL_REJECT = "call_reject"
}

data class LogEntry(val kind: String, val ts: Double, val value: Double? = null, val extra: String? = null)

/** What lit the screen, by the number in the diary's DIS_MSG_WAKEUP (docs/watch-history-types.md). */
val WAKE_REASONS: Map<Int, String> = mapOf(0x21d to "Wrist raised", 0x301 to "Touch", 0x300 to "Side button", 0x212 to "Heart nudge", 0x211 to "Call",
    0x210 to "Notification", 0x307 to "Charger", 0x20f to "Phone out of reach", 0x20d to "Low battery")
/** Pages of the watch known by number; the rest have none yet. */
val WATCH_PAGES: Map<Int, String> = mapOf(0x2020100 to "Watch face", 0x82100 to "Always-on face", 0x1431700 to "Flashlight", 0x4c50500 to "Charging",
    0x80d01 to "Notification", 0x4c0f01 to "Reminder or call", 0x21000 to "Music")
val RESTART_REASONS: Map<Int, String> = mapOf(6 to "its software crashed", 7 to "its software crashed", 8 to "the battery ran flat", 9 to "restarted")
val WATCH_APPS: Map<Int, String> = mapOf(0x02 to "PAI or health", 0x03 to "Heart rate", 0x05 to "Temperature", 0x0B to "Music")

/**
 * One minute of the watch's battery, and what ran during it. [mA] is the battery chip's own average, which takes in about
 * the last minute; negative while charging. [screenS], [sensorS] and [rawS] are the seconds the screen was lit, the heart
 * sensor's light was on, and the sensors were streamed to the phone.
 */
data class PowerMinute(val ts: Double, val mA: Double, val percent: Double, val volts: Double, val tempC: Int, val screenS: Int, val sensorS: Int, val rawS: Int,
                       val buzzes: Int, val asleep: Double?,
                       /** The percent the watch shows; [percent] is the chip's own, up to 2 points off it. */ val shown: Int = Math.round(percent).toInt()) {
    fun entry() = LogEntry(LogKind.POWER, ts, mA, "[$percent,$volts,$tempC,$screenS,$sensorS,$rawS,$buzzes,${asleep ?: "null"},$shown]")
    companion object {
        fun of(ts: Double, mA: Double?, extra: String?): PowerMinute? {
            val v = extra?.trim('[', ']')?.split(',') ?: return null
            if (mA == null || v.size < 8) return null
            return PowerMinute(ts, mA, v[0].toDoubleOrNull() ?: return null, v[1].toDoubleOrNull() ?: return null, v[2].toIntOrNull() ?: return null,
                v[3].toIntOrNull() ?: 0, v[4].toIntOrNull() ?: 0, v[5].toIntOrNull() ?: 0, v[6].toIntOrNull() ?: 0, v[7].toDoubleOrNull(),
                v.getOrNull(8)?.toIntOrNull() ?: Math.round(v[0].toDouble()).toInt())
        }
    }
}

/** A diary read: its [entries], the time it covers, and the [lines] worth keeping as text (numbers only, see [KEEP]). */
class WatchDiary(val entries: List<LogEntry>, val from: Double?, val to: Double?, val lines: List<String>)

/**
 * Reads the watch's plain-text diary (docs/watch-history-types.md): lines of `[tick]text` at 500 ticks a second, with a
 * `[TIME]` line once a minute that ties ticks to the watch's clock. The ticks start again when the watch does.
 *
 * It also prints notification titles and texts, contacts and Bluetooth keys. Nothing of those is taken: every value
 * below is a number, and the text kept in [WatchDiary.lines] is only lines that start like one of [KEEP].
 */
fun parseWatchDiary(text: String, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis() / 1000): WatchDiary {
    class Line(val tick: Long, val text: String)
    val boots = ArrayList<ArrayList<Line>>()
    var last = Long.MAX_VALUE
    for (raw in text.lineSequence()) {
        if (!raw.startsWith("[")) continue
        val close = raw.indexOf(']')
        val tick = if (close in 2..12) raw.substring(1, close).toLongOrNull() ?: continue else continue
        // Lines from different tasks swap places by a few ticks; a long way back is a restart.
        if (tick < last - 5_000) boots += ArrayList<Line>()
        last = tick
        boots.last() += Line(tick, raw.substring(close + 1))
    }
    val out = ArrayList<LogEntry>(); val kept = ArrayList<String>()
    var from: Double? = null; var to: Double? = null
    for (boot in boots) {
        val anchors = boot.mapNotNull { l -> clockOf(l.text, zone)?.takeIf { it <= now + 86_400 && it > now - 40 * 86_400L }?.let { l.tick to it.toDouble() } }
        if (anchors.isEmpty()) continue
        var i = 0
        val timed = boot.map { l ->
            while (i + 1 < anchors.size && anchors[i + 1].first <= l.tick) i++
            anchors[i].second + (l.tick - anchors[i].first) / 500.0 to l.text
        }
        from = minOf(from ?: Double.MAX_VALUE, timed.first().first); to = maxOf(to ?: 0.0, timed.last().first)
        out += entriesOf(timed)
        boot.filter { l -> KEEP.any { l.text.startsWith(it) } }.mapTo(kept) { "[${it.tick}]${it.text}" }
    }
    return WatchDiary(out, from, to, kept)
}

private val CLOCK = Regex("""^\[TIME] (\d+)-(\d+)-(\d+) (\d+):(\d+):(\d+)""")
private fun clockOf(text: String, zone: ZoneId): Long? = CLOCK.find(text)?.groupValues?.drop(1)?.map { it.toInt() }?.let { (y, mo, d, h, mi) ->
    val s = CLOCK.find(text)!!.groupValues[6].toInt()
    runCatching { LocalDateTime.of(y, mo, d, h, mi, s).atZone(zone).toEpochSecond() }.getOrNull()
}

/**
 * The only lines kept as text: battery, sensors, sleep, movement, touches and totals, all numbers. A list of what to keep
 * rather than of what to drop, so a kind of line not seen yet can't carry a message into the saved copy.
 */
private val KEEP = listOf("[TIME]", "percent:", "cur=", "avg cur=", "temp=", "max1726x info", "LCD Off Reason", "lcd_display_o", "DIS_MSG_WAKEUP: msg", "setCurrentScreen:",
    "start press,", "[touch] palm", "mask =", "set_motor_state", "key_irq_handle", "hrv_stress,", "stress_", "HRM:", "hr_avg:", "rhr ", "resetRestHeart", "SleepDetection:", "sleep_fusion", "LGBM",
    "AS: ", "BPM ", "WEAR:", "MinEnd", "store ", "ext1=", "sedentary", "sport_auto", "alg_therm:", "pai:", "[afib", "GRSP:", "in max", "upTime", "mcuActive", "lcdOn", "lcdIdle", "ppg ", "vibrator ",
    "flash ", "BLEConnect ", "lcd on wrist", "Nand ", ">>>", "trigger_min_end", "spo2_state", "STRESS:")

private fun entriesOf(lines: List<Pair<Double, String>>): List<LogEntry> {
    val out = ArrayList<LogEntry>()
    val screen = ArrayList<Pair<Double, Double>>(); val sensor = ArrayList<Pair<Double, Double>>(); val streamed = ArrayList<Pair<Double, Double>>()
    val buzzes = ArrayList<Double>(); val asleep = ArrayList<Pair<Double, Double>>()
    class Reading(val ts: Double, val mA: Double, val percent: Double, val volts: Double, val temp: Int, val shown: Int)
    val readings = ArrayList<Reading>()
    var sensorOn: Double? = null; var streamOn: Double? = null
    var percent: Double? = null; var shown = 0; var volts: Double? = null; var temp: Int? = null
    var restHr: Int? = null; var capacity: Double? = null
    var totals: LinkedHashMap<String, Long>? = null; var totalsAt = 0.0
    fun put(kind: String, t: Double, value: Double? = null, extra: String? = null) { out += LogEntry(kind, Math.round(t * 1000) / 1000.0, value, extra) }
    for ((t, x) in lines) {
        when {
            x.startsWith("percent: ") -> { val p = x.substring(9).split('%'); percent = p[0].toDoubleOrNull(); shown = p.getOrNull(1)?.trim()?.toIntOrNull() ?: percent?.toInt() ?: 0 }
            x.startsWith("temp=") -> { temp = x.substring(5).substringBefore(' ').toIntOrNull(); volts = x.substringAfter("vol=", "").trim().toIntOrNull()?.div(10_000.0) }
            x.startsWith("avg cur=") -> {
                val mA = x.substring(8).substringBefore("mA").toDoubleOrNull()
                if (mA != null && percent != null && volts != null && temp != null) readings += Reading(t, -mA, percent, volts, temp, shown)
            }
            x.startsWith("max1726x info: ") -> x.substring(15).split(' ').getOrNull(1)?.removePrefix("0x")?.toIntOrNull(16)?.let { raw ->
                // Full capacity in the chip's half milliamp-hours.
                val mAh = raw * 0.5
                if (mAh in 100.0..1000.0 && mAh != capacity) { capacity = mAh; put(LogKind.CAPACITY, t, mAh) }
            }
            x.startsWith("LCD Off Reason") -> x.substringAfter("Time spend is ", "").trim().toIntOrNull()?.let { screen += t - it to t }
            x.startsWith("in max") && x.endsWith("_ppg_enable") -> if (sensorOn == null) sensorOn = t
            x.startsWith("in max") && x.endsWith("_ppg_disable") -> { sensorOn?.let { sensor += it to t }; sensorOn = null }
            x.startsWith("GRSP:") -> if (x.endsWith("enable=1")) { if (streamOn == null) streamOn = t } else { streamOn?.let { streamed += it to t }; streamOn = null }
            x.startsWith("set_motor_state 1") -> { buzzes += t; put(LogKind.BUZZ, t) }
            x.startsWith("start press,") -> x.substring(12).split(',').mapNotNull { it.trim().toIntOrNull() }.takeIf { it.size >= 2 }?.let { put(LogKind.TOUCH, t, null, "${it[0]},${it[1]}") }
            x == "[touch] palm cover" -> put(LogKind.PALM, t)
            x.startsWith("mask =") -> when {
                "WRIST_UP" in x -> put(LogKind.RAISE, t)
                "WRIST_DOWN" in x -> put(LogKind.LOWER, t, x.substringAfter("WRIST_DOWN_").substringBefore('_').toDoubleOrNull())
                "FLIP" in x -> put(LogKind.FLIP, t)
            }
            x.startsWith("DIS_MSG_WAKEUP: msg ") -> x.substring(20).trim().toIntOrNull(16)?.let { put(LogKind.WAKE, t, it.toDouble()) }
            x.startsWith("setCurrentScreen:") -> { val (a, b) = x.substring(17).split("->").let { it[0] to it.getOrElse(1) { "" }.trim() }
                // Between the face and its always-on version is only the screen lighting, which has its own rows.
                if (a != b && b !in FACES) b.toIntOrNull(16)?.let { put(LogKind.PAGE, t, it.toDouble()) } }
            x.startsWith("hrv_stress,hrv=") -> x.substring(15).substringBefore(',').toDoubleOrNull()?.takeIf { it in 1.0..400.0 }?.let { put(LogKind.HRV, t, it, if ("stress_sleep=" in x) "asleep" else null) }
            x.startsWith("AS: enter sleep") -> put(LogKind.SLEEP_IN, t)
            x.startsWith("AS: exit sleep") -> put(LogKind.SLEEP_OUT, t)
            x.startsWith("rhr per day: ") -> x.substring(13).substringBefore(',').trim().toIntOrNull()?.takeIf { it in 30..120 && it != restHr }?.let { restHr = it; put(LogKind.REST_HR, t, it.toDouble()) }
            x.startsWith("[afib ver]") -> put(LogKind.RHYTHM, t)
            x.startsWith("key_irq_handle, id=0") -> put(LogKind.BUTTON, t)
            x.startsWith("BPM resp ") -> x.substring(9).trim().toDoubleOrNull()?.takeIf { it > 0 }?.let { put(LogKind.BREATH, t, it) }
            x.startsWith("SleepDetection:") -> x.substringAfter("prob:", "").toDoubleOrNull()?.let { asleep += t to it }
            x.startsWith(">>>Statistics") -> { totals = LinkedHashMap(); totalsAt = t }
            x.startsWith(">>>today") -> { totals?.takeIf { it.isNotEmpty() }?.let { put(LogKind.TOTALS, totalsAt, null, it.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" }) }; totals = null }
            totals != null -> TOTALS[x.substringBefore(' ')]?.let { name ->
                val nums = Regex("\\d+").findAll(x.substringAfter(' ')).map { it.value.toLong() }.toList()
                if (x.startsWith("lcd on wrist")) { nums.getOrNull(0)?.let { totals["wrist"] = it }; nums.getOrNull(1)?.let { totals["calls"] = it }; nums.getOrNull(2)?.let { totals["notes"] = it } }
                else nums.firstOrNull()?.let { totals[name] = it }
            }
        }
    }
    // A sensor still on when the diary ends was on until then.
    val end = lines.last().first
    sensorOn?.let { sensor += it to end }; streamOn?.let { streamed += it to end }
    fun List<Pair<Double, Double>>.within(a: Double, b: Double) = sumOf { (s, e) -> (minOf(e, b) - maxOf(s, a)).coerceAtLeast(0.0) }.let { Math.round(minOf(it, b - a)).toInt() }
    var before = Double.NEGATIVE_INFINITY
    for (r in readings) {
        // The watch wakes once a minute to write this; a longer gap is a stretch it slept through on the charger.
        val a = maxOf(before, r.ts - 60)
        val p = PowerMinute(Math.round(r.ts).toDouble(), Math.round(r.mA * 100) / 100.0, r.percent, r.volts, r.temp, screen.within(a, r.ts), sensor.within(a, r.ts), streamed.within(a, r.ts),
            buzzes.count { it > a && it <= r.ts }, asleep.lastOrNull { it.first <= r.ts + 1 && it.first > r.ts - 90 }?.second?.let { Math.round(it * 1000) / 1000.0 }, r.shown)
        out += p.entry()
        before = r.ts
    }
    return out
}
private val FACES = setOf("2020100", "82100")
private val TOTALS = mapOf("upTime" to "up", "mcuActive" to "chip", "lcdOn" to "screen", "ppg" to "sensor", "vibrator" to "buzz", "BLEConnect" to "linked", "lcd" to "lcd")

/**
 * The watch's event log (docs/watch-event-log.md) as rows of the watch log. Its times are local, so [zone] turns them
 * into epochs. A screen that lit is one row at the moment it lit, made when it goes off, since that event has the seconds.
 */
fun watchLogEntries(events: List<WatchStatEvent>, zone: ZoneId = ZoneId.systemDefault()): List<LogEntry> {
    fun epoch(t: Long): Double? = if (t !in 1..253_402_300_799L) null else LocalDateTime.ofEpochSecond(t, 0, java.time.ZoneOffset.UTC).atZone(zone).toEpochSecond().toDouble()
    val out = ArrayList<LogEntry>()
    val ons = ArrayList<Pair<Double, Long?>>()
    for (e in events.sortedBy { it.wallTs }) {
        val t = epoch(e.wallTs) ?: continue
        fun p(k: Int) = e.params[k]?.toDouble()
        when (e.id) {
            0x1800 -> ons += t to e.params[320]
            0x1801 -> {
                val s = e.params[321] ?: continue
                if (s !in 0..86_400) continue
                val start = t - s
                // Each touch or raise while it is lit writes another "on", so the first one near the start says what lit it.
                val mine = ons.filter { it.first >= start - 3 && it.first <= t }
                out += LogEntry(LogKind.SCREEN, start, s.toDouble(), "${e.params[322] ?: ""},${mine.firstOrNull()?.takeIf { it.first <= start + 3 }?.second ?: ""},${(mine.size - 1).coerceAtLeast(0)}")
                ons.clear()
            }
            0x1A01 -> out += LogEntry(LogKind.NOTE_IN, t)
            0x1A02 -> out += LogEntry(LogKind.NOTE_SHOWN, t)
            0x0200, 0x0300, 0x0500, 0x0B00 -> out += LogEntry(LogKind.APP, t, (e.id shr 8).toDouble(), e.params[32]?.toString())
            0x1300 -> out += LogEntry(LogKind.MUSIC, t)
            0x1400 -> out += LogEntry(LogKind.ALEXA, t, p(256))
            0x1401 -> out += LogEntry(LogKind.ALEXA_ANSWER, t)
            // 7 is "Not support this function at this moment!"; the rest are kinds of reply: a timer, a list, the weather.
            0x1402 -> out += LogEntry(if (e.params[258] == 7L) LogKind.ALEXA_ERROR else LogKind.ALEXA_CARD, t, p(258))
            0x1001 -> out += LogEntry(LogKind.REMINDER, t)
            0x0100 -> out += LogEntry(LogKind.FACE, t, p(256) ?: p(16), if (256 in e.params) "watch" else "phone")
            0x0101 -> out += LogEntry(LogKind.FACE_ADDED, t, p(17))
            0x1B00 -> out += LogEntry(LogKind.CHARGER, t, p(14) ?: 0.0)
            0x0001 -> out += LogEntry(LogKind.RESTART, t, p(1))
            0x0801, 0x0901 -> Unit // workouts: watchWorkoutMarks
            else -> out += LogEntry(LogKind.OTHER, t, e.id.toDouble(), e.params.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" })
        }
    }
    return out
}
