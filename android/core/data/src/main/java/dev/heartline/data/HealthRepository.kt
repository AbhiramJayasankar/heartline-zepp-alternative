package dev.heartline.data

import dev.heartline.data.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

class HealthRepository(private val db: HeartlineDatabase) {
    suspend fun upsert(points: List<HealthPoint>): Int = if (points.isEmpty()) 0 else db.write(setOf("health"), points.span { it.ts }!!) { sql ->
        sql.upsertAll("health", listOf("type", "ts", "value", "extra"), points) { p -> listOf(p.type, p.ts, p.value, p.extra) }
    }
    suspend fun deleteType(type: String) = db.write(setOf("health")) { it.delete("health", "type = ?", arrayOf(type)); Unit }
    suspend fun deleteTypeRange(type: String, from: Long, to: Long) = db.write(setOf("health"), from.toDouble()..to.toDouble()) {
        it.delete("health", "type = ? AND ts >= ? AND ts < ?", arrayOf(type, from.toString(), to.toString())); Unit
    }
    suspend fun series(type: String, from: Double, to: Double = Double.MAX_VALUE): List<HealthPoint> = db.read {
        it.select("SELECT type,ts,value,extra FROM health WHERE type = ? AND ts >= ? AND ts <= ? ORDER BY ts",
            listOf(type, from, to)) { c -> HealthPoint(c.getString(0), c.getLong(1), c.doubleOrNull(2), c.getString(3)) }
    }
    /** Times and values of [type] without their extra, which for an HRV sample is every beat of it. */
    suspend fun values(type: String, from: Double, to: Double = Double.MAX_VALUE): List<Pair<Long, Double>> = db.read {
        it.select("SELECT ts,value FROM health WHERE type = ? AND ts >= ? AND ts <= ? AND value IS NOT NULL ORDER BY ts", listOf(type, from, to)) { c -> c.getLong(0) to c.getDouble(1) }
    }
    /** What [read] makes of each row's extra, one row at a time. */
    suspend fun <T> extras(type: String, from: Double, to: Double = Double.MAX_VALUE, read: (ts: Long, extra: String) -> T): List<T> = db.read {
        it.select("SELECT ts,extra FROM health WHERE type = ? AND ts >= ? AND ts <= ? ORDER BY ts", listOf(type, from, to)) { c -> read(c.getLong(0), c.getString(1).orEmpty()) }
    }
    suspend fun byType(from: Double, to: Double = Double.MAX_VALUE): Map<String, List<HealthPoint>> = db.read {
        it.select("SELECT type,ts,value,extra FROM health WHERE ts >= ? AND ts <= ? ORDER BY type,ts",
            listOf(from, to)) { c -> HealthPoint(c.getString(0), c.getLong(1), c.doubleOrNull(2), c.getString(3)) }
            .groupBy { p -> p.type }
    }
    suspend fun lastTs(type: String): Long? = db.read {
        it.select("SELECT MAX(ts) FROM health WHERE type = ?", listOf(type)) { c -> c.longOrNull(0) }.first()
    }
    /** [type]'s readings since [from], again only when one of them changes, leaving out the beats ("rr") an HRV sample stores: some 3 KB in each. */
    fun observeWithoutBeats(type: String, from: Double): Flow<List<HealthPoint>> = db.observeRecent("health", from, { it.ts }) { since ->
        db.read {
            it.select("SELECT type,ts,value,CASE WHEN rr > 0 THEN substr(extra,1,rr-1) || '\"rr\":0' || substr(extra, rr + instr(substr(extra,rr),']]') + 1) ELSE extra END " +
                "FROM (SELECT type,ts,value,extra,instr(extra,'\"rr\":[[') AS rr FROM health WHERE type = ? AND ts >= ? ORDER BY ts)",
                listOf(type, since)) { c -> HealthPoint(c.getString(0), c.getLong(1), c.doubleOrNull(2), c.getString(3)) }
        }
    }.distinctUntilChanged()
    fun observeSeries(type: String, from: Double, to: Double = Double.MAX_VALUE): Flow<List<HealthPoint>> =
        db.observeSpan("health", from, to) { series(type, from, to) }
    fun observeByType(from: Double, to: Double = Double.MAX_VALUE): Flow<Map<String, List<HealthPoint>>> =
        db.observeSpan("health", from, to) { byType(from, to) }
    /**
     * Every reading since [from] in time order, with its extra only for the types in [withExtra]: the watch's event log and
     * the HRV samples keep megabytes there that the daily figures never look at.
     */
    fun observeSince(from: Double, withExtra: Set<String>): Flow<List<HealthPoint>> = db.observeRecent("health", from, { it.ts }) { since ->
        val types = HashMap<String, String>()
        db.read {
            it.select("SELECT type,ts,value,CASE WHEN type IN (${withExtra.joinToString(",") { "?" }}) THEN extra " +
                // Which night an overnight HRV sample belongs to, without the thousands of beats stored with it.
                "WHEN type = 'hrv_sleep_sample' THEN '{' || substr(extra, instr(extra, '\"night\"'), 20) || '}' END FROM health WHERE ts >= ? ORDER BY ts",
                withExtra.toList() + since) { c -> HealthPoint(c.getString(0).let { t -> types.getOrPut(t) { t } }, c.getLong(1), c.doubleOrNull(2), c.getString(3)) }
        }
    }

    /** InsightsDB.health_by_day: resting_hr uses the day's minimum, PAI (a running count) its latest record, other types the mean. */
    suspend fun byDay(from: Double, zone: ZoneId = ZoneId.systemDefault()): Map<String, Map<LocalDate, Double>> =
        byType(from).mapValues { (type, points) ->
            points.filter { it.value != null }.groupBy { day(it.ts.toDouble(), zone) }.mapValues { (_, rows) ->
                roundOne(when (type) { "resting_hr" -> rows.minOf { it.value!! }; "pai" -> rows.maxBy { it.ts }.value!!; else -> rows.map { it.value!! }.average() })
            }
        }.filterValues { it.isNotEmpty() }

    suspend fun upsertWorkout(workout: Workout): Boolean = db.write(setOf("workouts"), workout.start.toDouble()..workout.start.toDouble()) {
        it.upsert("workouts", values("start" to workout.start, "data" to workout.data, "track" to workout.track))
    }
    suspend fun workouts(from: Double, to: Double = Double.MAX_VALUE): List<Workout> = db.read {
        it.select("SELECT start,data,track FROM workouts WHERE start >= ? AND start <= ? ORDER BY start",
            listOf(from, to)) { c -> Workout(c.getLong(0), c.getString(1), c.getString(2)) }
    }
    suspend fun workoutLastStart(): Long? = db.read {
        it.select("SELECT MAX(start) FROM workouts") { c -> c.longOrNull(0) }.first()
    }
    /** Capture comparisons need summaries only: do not load potentially large GPS track JSON.
     * End lives in JSON, so include earlier starts and filter actual overlap without a schema change. */
    suspend fun workoutSummariesOverlapping(from: Double, to: Double): List<Workout> = db.read {
        it.select("SELECT start,data FROM workouts WHERE start < ? AND start > ? ORDER BY start", listOf(to, from - 86_400)) { c ->
            Workout(c.getLong(0), c.getString(1))
        }
    }.filter { row -> runCatching { JSONObject(row.data).optDouble("end", 0.0) > from }.getOrDefault(false) }
    fun observeWorkouts(from: Double, to: Double = Double.MAX_VALUE): Flow<List<Workout>> =
        db.observeSpan("workouts", from, to) { workouts(from, to) }

    suspend fun addRawFetch(fetch: RawFetch) = db.write(setOf("raw_fetches")) {
        it.insertOrThrow("raw_fetches", null, values("ts" to fetch.ts, "type" to fetch.type,
            "start" to fetch.start, "reply" to fetch.reply, "data" to fetch.data)); Unit
    }
    suspend fun addRawFetch(ts: Double, type: String, start: Double?, reply: ByteArray, data: ByteArray) =
        addRawFetch(RawFetch(ts, type, start, Hex.encode(reply), data))
    /** Saved transfers from [from] to [to], only of [types] when given (the quick syncs add one every few minutes). */
    suspend fun rawFetches(from: Double, to: Double = Double.MAX_VALUE, types: Set<String>? = null): List<RawFetch> = db.read {
        val typed = types?.takeIf { t -> t.isNotEmpty() }
        val where = typed?.let { t -> " AND type IN (" + t.joinToString(",") { "?" } + ")" }.orEmpty()
        it.select("SELECT ts,type,start,reply,data FROM raw_fetches WHERE ts >= ? AND ts <= ?$where ORDER BY ts,rowid",
            listOf<Any>(from, to) + typed.orEmpty()) { c -> RawFetch(c.getDouble(0), c.getString(1), c.doubleOrNull(2), c.getString(3), c.getBlob(4)) }
    }
    /** Every saved transfer of [types], again only when one of them arrives or goes (a sync saves others every few minutes). */
    fun observeRawFetches(types: Set<String>): Flow<List<RawFetch>> = db.observe("raw_fetches") {
        db.read { it.select("SELECT COUNT(*),MIN(ts),MAX(ts) FROM raw_fetches WHERE type IN (${types.joinToString(",") { "?" }})", types.toList()) { c ->
            Triple(c.getInt(0), c.getDouble(1), c.getDouble(2)) }.single() }
    }.distinctUntilChanged().map { rawFetches(-Double.MAX_VALUE, types = types) }.flowOn(db.io)
    /** Deletes saved transfers of [types] from before [before]; returns how many. */
    suspend fun pruneRawFetches(types: Set<String>, before: Double): Int = db.write(setOf("raw_fetches")) {
        if (types.isEmpty()) 0 else it.delete("raw_fetches", "ts < ? AND type IN (" + types.joinToString(",") { "?" } + ")",
            arrayOf(before.toString()) + types.toTypedArray())
    }
}
