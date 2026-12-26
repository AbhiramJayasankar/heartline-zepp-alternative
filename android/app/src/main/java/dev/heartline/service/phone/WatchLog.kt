package dev.heartline.service.phone

import android.content.Context
import dev.heartline.ble.ConnectionState
import dev.heartline.ble.WatchConnection
import dev.heartline.ble.rethrowIfCancelled
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.model.LogRow
import dev.heartline.protocol.LogEntry
import dev.heartline.protocol.LogKind
import dev.heartline.protocol.deviceEventName
import dev.heartline.protocol.parseStatisticsEvents
import dev.heartline.protocol.parseWatchDiary
import dev.heartline.protocol.watchLogEntries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream

fun List<LogEntry>.rows(): List<LogRow> = map { LogRow(it.kind, it.ts, it.value, it.extra) }

/** Keeps what the phone sees of the watch as it happens: battery readings, sleep announcements, reminders to move. */
class WatchLogger(private val db: HeartlineDatabase, private val watch: WatchConnection) {
    suspend fun battery() {
        var last: LogRow? = null
        watch.battery.collect { b ->
            if (b == null) return@collect
            val row = LogRow(LogKind.BATTERY, System.currentTimeMillis() / 1000.0, b.level.toDouble(), if (b.charging) "1" else null)
            // The same reading again within ten minutes says nothing new (the watch repeats it on every connection).
            if (last?.let { it.value == row.value && it.extra == row.extra && row.ts - it.ts < 600 } == true) return@collect
            last = row
            db.watchLog.add(listOf(row))
        }
    }
    suspend fun events() {
        watch.deviceEvents.collect { data -> KINDS[deviceEventName(data)]?.let { db.watchLog.add(listOf(LogRow(it, System.currentTimeMillis() / 1000.0))) } }
    }
    private companion object {
        val KINDS = mapOf("fell_asleep" to LogKind.SLEEP_IN, "woke_up" to LogKind.SLEEP_OUT, "move_reminder" to LogKind.MOVE,
            "find_phone_start" to LogKind.FIND_PHONE, "call_reject" to LogKind.CALL_REJECT)
    }
}

/** A notification that reached the watch: who it was from and what it said, for the page that says who buzzes you most. */
suspend fun HeartlineDatabase.keepSent(app: String, from: String, text: String) =
    watchLog.add(listOf(LogRow(LogKind.SENT, System.currentTimeMillis() / 1000.0, null, JSONObject().put("app", app).put("from", from).put("text", text.take(500)).toString())))
/** What messages said is kept this long; who they were from and when, for good. */
const val KEEP_TEXT_DAYS = 30L

data class DiaryStatus(val running: Boolean = false, val lastAt: Long? = null, val nextAt: Long? = null, val message: String? = null, val failed: Boolean = false)

/**
 * Saves the watch's own diary (history type 0x07) before the watch writes over it.
 *
 * The watch keeps 2 MB of it: 4 hours on a busy evening, 9 on a quiet morning. Reading empties it, so each read is the
 * only copy: it goes to a file as it arrives, and a file left behind by a crash is read the next time.
 *
 * The text also holds notification titles and Bluetooth keys. Only numbers are taken from it ([parseWatchDiary]), a copy
 * of the lines they came from is kept compressed, and the text itself is deleted.
 */
class DiaryCollector(context: Context, private val db: HeartlineDatabase, private val watch: WatchConnection, private val busy: () -> Boolean) {
    private val inbox = File(context.filesDir, "diary/inbox"); private val kept = File(context.filesDir, "diary")
    private val lock = Mutex()

    /** Runs while the watch is connected. */
    suspend fun run() {
        delay(90_000)
        while (currentCoroutineContext().isActive) {
            val now = now()
            val due = (db.meta.get(NEXT)?.toLongOrNull() ?: 0).coerceAtMost(now + MAX_GAP_S)
            status.value = status.value.copy(lastAt = db.meta.get(LAST)?.toLongOrNull(), nextAt = maxOf(due, now))
            if (now >= due && !busy()) {
                try { save() } catch (e: Exception) {
                    rethrowIfCancelled(e)
                    db.events.add("warn", "Saving the watch's diary failed: ${e.message}")
                    db.meta.set(NEXT, (now() + RETRY_S).toString())
                }
            }
            delay(60_000)
        }
    }

    /** Fetches and keeps it now; returns what came of it in words. */
    suspend fun save(): String = lock.withLock {
        check(watch.connection.value.state == ConnectionState.CONNECTED) { "Connect the watch first" }
        check(!busy()) { "A recording is running; try again when it ends" }
        running.value = true
        status.value = status.value.copy(running = true, message = "Reading the watch's diary", failed = false)
        val started = System.currentTimeMillis() / 1000.0
        try {
            readInbox()
            inbox.mkdirs()
            val file = File(inbox, "${now()}.txt")
            // What came before a lost connection is as good as the rest, so it is read whether or not this throws.
            val problem = try { watch.saveHistory(0x07, now() - 86_400, file).takeIf { !file.exists() } } catch (e: Exception) { rethrowIfCancelled(e); e.message ?: "the transfer broke off" }
            val bytes = if (file.exists()) file.length() else 0
            val read = readInbox()
            val end = now()
            if (bytes > 0) db.watchLog.add(listOf(LogRow(LogKind.DIARY, started, System.currentTimeMillis() / 1000.0 - started, bytes.toString())))
            // Come back before it is full: at the pace it filled since the last read, when three quarters of it would be.
            val pace = read?.let { (from, to) -> if (to > from) bytes / (to - from) else null }
            val wait = pace?.takeIf { it > 0 }?.let { (BUFFER * 0.75 / it).toLong() }?.coerceIn(MIN_GAP_S, MAX_GAP_S) ?: RETRY_S
            db.meta.set(NEXT, (end + wait).toString())
            if (bytes > 0) db.meta.set(LAST, end.toString())
            val words = when {
                read != null -> "Saved ${((read.second - read.first) / 60).toLong()} minutes of the watch's diary"
                problem != null -> "The watch didn't hand over its diary: $problem"
                else -> "The watch's diary had nothing new"
            }
            db.events.add(if (read == null && problem != null) "warn" else "info", words + if (bytes > 0) " (${bytes / 1024} KB in ${(end - started).toInt()} s)" else "")
            status.value = DiaryStatus(false, if (bytes > 0) end else status.value.lastAt, end + wait, words, read == null && problem != null)
            words
        } catch (e: Exception) {
            rethrowIfCancelled(e)
            status.value = status.value.copy(running = false, message = e.message, failed = true)
            throw e
        } finally { running.value = false; status.value = status.value.copy(running = false) }
    }

    /** Reads every file in the inbox into the watch log and deletes it; returns the time they cover. */
    suspend fun readInbox(): Pair<Double, Double>? = withContext(Dispatchers.Default) {
        var from = Double.MAX_VALUE; var to = 0.0
        for (f in inbox.listFiles().orEmpty().sortedBy { it.name }) {
            val d = parseWatchDiary(f.readText(Charsets.UTF_8))
            db.watchLog.add(d.entries.rows())
            if (d.from != null && d.to != null) {
                from = minOf(from, d.from!!); to = maxOf(to, d.to!!)
                val name = java.time.Instant.ofEpochSecond(d.from!!.toLong()).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"))
                withContext(Dispatchers.IO) { GZIPOutputStream(File(kept, "$name.txt.gz").outputStream()).bufferedWriter().use { w -> d.lines.forEach { w.write(it); w.write("\n") } } }
            }
            f.delete()
        }
        if (to > 0) from to to else null
    }
    private fun now() = System.currentTimeMillis() / 1000

    companion object {
        /** A transfer is on: a heart check would lose samples to it, so the automatic ones wait. */
        val running = MutableStateFlow(false)
        val status = MutableStateFlow(DiaryStatus())
        private const val LAST = "diary_last_saved"
        private const val NEXT = "diary_next"
        private const val BUFFER = 2_000_000.0
        private const val MIN_GAP_S = 90 * 60L
        private const val MAX_GAP_S = 4 * 3600L
        private const val RETRY_S = 20 * 60L
        /** The saved copies, and their size in bytes. */
        fun copies(context: Context): Pair<Int, Long> = File(context.filesDir, "diary").listFiles { f -> f.name.endsWith(".gz") }.orEmpty().let { l -> l.size to l.sumOf { it.length() } }
    }
}

/**
 * Once: fills the watch log from what Heartline had already kept without knowing what it was. The event log since
 * 4 November sits undecoded in the health table; battery readings are in the Bluetooth log (a week), in the lines about each
 * night, and at each charge; who notifications were from and when the watch announced sleep are in the activity log.
 */
suspend fun backfillWatchLog(context: Context, db: HeartlineDatabase) = withContext(Dispatchers.IO) {
    if (db.meta.get(BACKFILL) == "1") return@withContext
    val zone = ZoneId.systemDefault()
    val blobs = db.health.series("statistics", 0.0).mapNotNull { p -> runCatching { hexBytes(JSONObject(p.extra ?: "{}").getString("raw")) }.getOrNull() } +
        db.health.rawFetches(0.0, types = setOf("statistics")).mapNotNull { it.data }
    // Both keep the same transfers, and one event split over two of them pairs up only when they are read together.
    val events = blobs.flatMap(::parseStatisticsEvents).distinct()
    val now = System.currentTimeMillis() / 1000
    db.watchLog.add(watchLogEntries(events, zone).filter { it.ts in (now - 400 * 86_400.0)..(now + 86_400.0) }.rows())

    val rows = ArrayList<LogRow>()
    val night = Regex("watch battery (\\d+)%")
    for (e in db.events.recent(200_000)) {
        val m = e.msg
        when {
            m.startsWith("Sent notification: ") -> m.removePrefix("Sent notification: ").takeIf { it.isNotBlank() }?.let { from ->
                rows += LogRow(LogKind.SENT, e.ts, null, JSONObject().put("app", "").put("from", from.replace(Regex(" \\(\\d+ messages?\\)"), "")).toString()) }
            m == "Watch event: fell asleep" -> rows += LogRow(LogKind.SLEEP_IN, e.ts)
            m == "Watch event: woke up" -> rows += LogRow(LogKind.SLEEP_OUT, e.ts)
            m == "Watch event: steps goal reached" || m == "Watch event: move reminder" -> rows += LogRow(LogKind.MOVE, e.ts)
            m == "Watch event: find phone start" -> rows += LogRow(LogKind.FIND_PHONE, e.ts)
            m == "Watch event: call reject" -> rows += LogRow(LogKind.CALL_REJECT, e.ts)
            m == "Watch event: button pressed" -> rows += LogRow(LogKind.BUTTON, e.ts)
            else -> night.find(m)?.let { rows += LogRow(LogKind.BATTERY, e.ts, it.groupValues[1].toDouble()) }
        }
    }
    val read = Regex("""^(\d\d:\d\d:\d\d)\S*  r[dx]  0006h  0f(..)(..)""")
    File(context.filesDir, "blelog").listFiles { f -> f.name.endsWith(".log") }.orEmpty().forEach { f ->
        val day = runCatching { LocalDate.parse(f.name.removeSuffix(".log")) }.getOrNull() ?: return@forEach
        f.useLines { lines -> lines.forEach { l -> read.find(l)?.groupValues?.let { (_, at, level, flag) ->
            val pct = level.toInt(16)
            if (pct in 0..100) rows += LogRow(LogKind.BATTERY, day.atTime(LocalTime.parse(at)).atZone(zone).toEpochSecond().toDouble(), pct.toDouble(), if (flag == "01") "1" else null)
        } } }
    }
    db.watchLog.add(rows)
    db.meta.set(BACKFILL, "1")
    db.events.add("info", "Read ${events.size} of the watch's own events and ${rows.size} battery readings, notifications and sleep times into the watch log")
}
private const val BACKFILL = "watch_log_backfill"
private fun hexBytes(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
