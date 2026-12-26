package dev.heartline.data

import dev.heartline.data.model.LogRow
import kotlinx.coroutines.flow.Flow

/** What the watch writes down about itself: its diary, its event log, battery readings and forwarded notifications. */
class WatchLogRepository(private val db: HeartlineDatabase) {
    /** Adds [rows]; one already there (same kind and time) is replaced. */
    suspend fun add(rows: List<LogRow>) {
        if (rows.isEmpty()) return
        db.write(setOf("watch_log")) { sql ->
            sql.compileStatement("INSERT OR REPLACE INTO watch_log (kind,ts,value,extra) VALUES (?,?,?,?)").use { s ->
                rows.forEach { r -> s.clearBindings(); s.bind(listOf(r.kind, r.ts, r.value, r.extra)); s.executeInsert() }
            }
        }
    }
    suspend fun rows(kind: String, from: Double, to: Double = Double.MAX_VALUE): List<LogRow> = rows(setOf(kind), from, to)
    /** Rows of [kinds] from [from] up to, not including, [to], oldest first. */
    suspend fun rows(kinds: Set<String>, from: Double, to: Double = Double.MAX_VALUE): List<LogRow> = db.read {
        it.select("SELECT kind,ts,value,extra FROM watch_log WHERE kind IN (${kinds.joinToString(",") { "?" }}) AND ts >= ? AND ts < ? ORDER BY ts",
            kinds.toList() + listOf(from, to)) { c -> LogRow(c.getString(0), c.getDouble(1), c.doubleOrNull(2), c.getString(3)) }
    }
    /** How many rows of [kind] there are from [from]. */
    suspend fun count(kind: String, from: Double): Int = db.read {
        it.select("SELECT COUNT(*) FROM watch_log WHERE kind = ? AND ts >= ?", listOf(kind, from)) { c -> c.getInt(0) }.first()
    }
    suspend fun last(kind: String): LogRow? = db.read {
        it.select("SELECT kind,ts,value,extra FROM watch_log WHERE kind = ? ORDER BY ts DESC LIMIT 1", listOf(kind)) { c ->
            LogRow(c.getString(0), c.getDouble(1), c.doubleOrNull(2), c.getString(3)) }.firstOrNull()
    }
    suspend fun first(kind: String): Double? = db.read { it.select("SELECT MIN(ts) FROM watch_log WHERE kind = ?", listOf(kind)) { c -> c.doubleOrNull(0) }.first() }
    suspend fun counts(): Map<String, Int> = db.read {
        it.select("SELECT kind,COUNT(*) FROM watch_log GROUP BY kind") { c -> c.getString(0) to c.getInt(1) }.toMap()
    }
    /** Drops the [extra][LogRow.extra] of [kind] from before [before] (message texts, say), keeping that it happened. */
    suspend fun forgetExtra(kind: String, before: Double, keep: (String) -> String?) = db.write(setOf("watch_log")) { sql ->
        val old = sql.select("SELECT ts,extra FROM watch_log WHERE kind = ? AND ts < ? AND extra IS NOT NULL", listOf(kind, before)) { c -> c.getDouble(0) to c.getString(1) }
        var n = 0
        old.forEach { (ts, extra) ->
            val kept = keep(extra)
            if (kept != extra) { sql.upsert("watch_log", values("kind" to kind, "ts" to ts, "extra" to kept)); n++ }
        }
        n
    }
    suspend fun delete(kind: String): Int = db.write(setOf("watch_log")) { it.delete("watch_log", "kind = ?", arrayOf(kind)) }
    /** Changes whenever the log is written to. */
    fun version(): Flow<Long> = db.version("watch_log")
}
