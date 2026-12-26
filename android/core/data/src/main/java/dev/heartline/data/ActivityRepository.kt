package dev.heartline.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import dev.heartline.data.model.*
import kotlinx.coroutines.flow.Flow

class ActivityRepository(private val db: HeartlineDatabase) {
    suspend fun upsert(rows: List<ActivityRow>): Int = if (rows.isEmpty()) 0 else db.write(setOf("activity"), rows.span { it.ts }!!) { sql ->
        sql.upsertAll("activity", listOf("ts", "kind", "intensity", "steps", "hr", "unknown1", "sleep", "deep", "rem"), rows) { r ->
            listOf(r.ts, r.kind, r.intensity, r.steps, r.hr, r.unknown1, r.sleep, r.deep, r.rem) }
    }
    suspend fun lastTs(): Long? = db.read { it.select("SELECT MAX(ts) FROM activity") { c -> c.longOrNull(0) }.first() }
    suspend fun prevKind(ts: Double): Int? = db.read { previous(it, ts) }
    suspend fun since(ts: Double): List<ActivityRow> = range(ts, Double.MAX_VALUE)
    /**
     * Runs [each] on every minute's classified state, heart rate and steps without keeping any of them: weeks of whole
     * rows are tens of megabytes, which ran the app out of memory (23 December 2026).
     */
    suspend fun scan(from: Double, to: Double, each: (ts: Long, state: String, hr: Int?, steps: Int) -> Unit) = db.read { sql ->
        var last = previous(sql, from)
        sql.rawQuery("SELECT ts,kind,steps,hr,rem FROM activity WHERE ts >= ? AND ts <= ? ORDER BY ts", arrayOf(from.toString(), to.toString())).use { c ->
            while (c.moveToNext()) {
                var kind = c.intOrNull(1)?.and(15)
                if (kind == 0 || kind == 10) kind = last else last = kind
                val hr = c.intOrNull(3)?.takeIf { it in 1..254 }
                each(c.getLong(0), minuteState(kind, hr, c.intOrNull(4)), hr, c.intOrNull(2) ?: 0)
            }
        }
    }
    suspend fun range(from: Double, to: Double): List<ActivityRow> = db.read { rows(it, from, to) }
    suspend fun minutes(from: Double, to: Double): List<ActivityMinute> = db.read {
        activityMinutes(rows(it, from, to), previous(it, from))
    }
    suspend fun summary(from: Double, to: Double): ActivitySummary = activitySummary(minutes(from, to))
    fun observeRange(from: Double, to: Double): Flow<List<ActivityRow>> = db.observeSpan("activity", from, to) { range(from, to) }
    fun observeSince(from: Double): Flow<List<ActivityRow>> = db.observeRecent("activity", from, { it.ts }) { since(it) }

    private fun previous(sql: SQLiteDatabase, ts: Double): Int? = sql.select(
        "SELECT kind & 15 FROM activity WHERE ts < ? AND (kind & 15) NOT IN (0,10) ORDER BY ts DESC LIMIT 1",
        listOf(ts)) { it.getInt(0) }.firstOrNull()
    private fun rows(sql: SQLiteDatabase, from: Double, to: Double) = sql.select(
        "SELECT ts,kind,intensity,steps,hr,unknown1,sleep,deep,rem FROM activity WHERE ts >= ? AND ts <= ? ORDER BY ts",
        listOf(from, to), ::activityRow)
}

internal fun activityRow(c: Cursor) = ActivityRow(c.getLong(0), c.intOrNull(1), c.intOrNull(2),
    c.intOrNull(3), c.intOrNull(4), c.intOrNull(5), c.intOrNull(6), c.intOrNull(7), c.intOrNull(8))
