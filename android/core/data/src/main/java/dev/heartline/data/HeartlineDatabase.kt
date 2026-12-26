package dev.heartline.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class HeartlineDatabase private constructor(context: Context, name: String?) {
    private val helper = Helper(context.applicationContext, name)
    private val mutex = Mutex()
    /** As many threads as the database has connections: more would only wait for one, and at a start some sixty readers did. */
    internal val io = Dispatchers.IO.limitedParallelism(4)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val versions = Schema.tables.associate { it.name to MutableStateFlow(0L) }
    private val changes = Schema.tables.associate { it.name to Changes() }

    val heartRate = HeartRateRepository(this)
    val activity = ActivityRepository(this)
    val health = HealthRepository(this)
    val recordings = RecordingRepository(this)
    val checks = CheckRepository(this)
    val events = EventRepository(this)
    val meta = MetaRepository(this)
    val insights = InsightRepository(this)
    val watchLog = WatchLogRepository(this)

    /**
     * Reads run side by side and alongside a write: the database is in write-ahead-log mode, so each read gets its own
     * connection and sees the last committed state. (One lock for everything made every screen's queries wait in line
     * behind a sync's writes and each other.)
     */
    internal suspend fun <T> read(block: (SQLiteDatabase) -> T): T = withContext(io) { block(helper.writableDatabase) }

    /** A read that must not interleave with writes: several queries that have to see one state (a value read in pieces). */
    internal suspend fun <T> readLocked(block: (SQLiteDatabase) -> T): T = withContext(io) {
        mutex.withLock { block(helper.writableDatabase) }
    }

    /** Runs [block] in a transaction and tells [tables]' observers; [span] is the stretch of time it touches, when that is known. */
    internal suspend fun <T> write(tables: Set<String>, span: ClosedFloatingPointRange<Double> = Changes.EVERYTHING, block: (SQLiteDatabase) -> T): T =
        withContext(writer) {
            mutex.withLock {
                val sql = helper.writableDatabase
                sql.beginTransaction()
                val result = try {
                    block(sql).also { sql.setTransactionSuccessful() }
                } finally {
                    sql.endTransaction()
                }
                tables.forEach { t -> versions.getValue(t).let { v -> changes.getValue(t).note(v.value + 1, span); v.value++ } }
                result
            }
        }

    /** Bumped after each write to [table] through [write]. */
    internal fun version(table: String): kotlinx.coroutines.flow.StateFlow<Long> = versions.getValue(table)

    internal fun <T> observe(table: String, query: suspend () -> T): Flow<T> =
        versions.getValue(table).map { query() }.flowOn(io)

    /** [query]'s answer about [from]..[to], now and after each write to [table] that touches that stretch. */
    internal fun <T> observeSpan(table: String, from: Double, to: Double, query: suspend () -> T): Flow<T> = flow {
        var seen = -1L
        versions.getValue(table).collect { v ->
            if (seen < 0 || changes.getValue(table).earliest(seen, v, from, to) != null) emit(query())
            seen = v
        }
    }.flowOn(io)

    /**
     * [table]'s rows since [from] in time order, now and after each write: kept in memory, and read again only from the
     * earliest time written. [read] reads the rows since a time.
     */
    internal fun <T> observeRecent(table: String, from: Double, ts: (T) -> Number, read: suspend (Double) -> List<T>): Flow<List<T>> = flow {
        var seen = -1L
        var rows: List<T> = emptyList()
        versions.getValue(table).collect { v ->
            val since = if (seen < 0) from else changes.getValue(table).earliest(seen, v, from, Double.MAX_VALUE)
            seen = v
            if (since != null) { rows = rows.subList(0, rows.before(since, ts)) + read(since); emit(rows) }
        }
    }.flowOn(io)

    internal suspend fun closeForTests() = withContext(io) { mutex.withLock { helper.close() } }

    private class Helper(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, Schema.VERSION) {
        init { setWriteAheadLoggingEnabled(true) }
        override fun onCreate(db: SQLiteDatabase) {
            Schema.create.forEach(db::execSQL)
            Schema.tables.filter { it.time != null }.forEach {
                db.execSQL("CREATE INDEX ${it.name}_${it.time} ON ${it.name} (${it.time})")
            }
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Add explicit v -> v+1 migrations here when VERSION increases. Never discard health history.
            for (version in oldVersion until newVersion) {
                when (version) {
                    1 -> { db.execSQL(Schema.WATCH_LOG); db.execSQL("CREATE INDEX watch_log_ts ON watch_log (ts)") }
                    else -> error("Missing Heartline schema migration $version -> ${version + 1}")
                }
            }
        }
    }

    companion object {
        @Volatile private var instance: HeartlineDatabase? = null
        fun get(context: Context): HeartlineDatabase = instance ?: synchronized(this) {
            instance ?: HeartlineDatabase(context, "heartline.db").also { instance = it }
        }
        internal fun forTests(context: Context, name: String? = null) = HeartlineDatabase(context, name)
    }
}
