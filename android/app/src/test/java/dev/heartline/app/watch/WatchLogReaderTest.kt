package dev.heartline.app.watch

import dev.heartline.app.capture.track
import dev.heartline.app.health.dayOfTs
import dev.heartline.app.health.storeNightHrv
import dev.heartline.app.json
import dev.heartline.app.rows
import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import dev.heartline.analytics.PowerUse
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.model.ActivityRow
import dev.heartline.data.model.HealthPoint
import dev.heartline.data.model.LogRow
import dev.heartline.protocol.LogKind
import dev.heartline.protocol.PowerMinute
import dev.heartline.service.hrv.OvernightHrv
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** One database for all of these: it is a process-wide singleton, so they run in one test, starting from an older version's file. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WatchLogReaderTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.systemDefault()

    @Test fun anOlderDatabaseOpensAndThePagesAddUp() = runBlocking {
        // As version 1 made it, with a night in it: it must come through the upgrade.
        val file = context.getDatabasePath("heartline.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            listOf("hr_samples (ts REAL NOT NULL, bpm INTEGER NOT NULL)", "events (ts REAL NOT NULL, level TEXT NOT NULL, msg TEXT NOT NULL)",
                "activity (ts INTEGER PRIMARY KEY, kind INTEGER, intensity INTEGER, steps INTEGER, hr INTEGER, unknown1 INTEGER, sleep INTEGER, deep INTEGER, rem INTEGER)", "meta (key TEXT PRIMARY KEY, value TEXT)",
                "health (type TEXT NOT NULL, ts INTEGER NOT NULL, value REAL, extra TEXT, PRIMARY KEY(type, ts))", "workouts (start INTEGER PRIMARY KEY, data TEXT NOT NULL, track TEXT)",
                "raw_fetches (ts REAL NOT NULL, type TEXT NOT NULL, start REAL, reply TEXT, data BLOB)", "recordings (file TEXT PRIMARY KEY, start REAL, duration_s REAL, sensors TEXT, has_audio INTEGER, analysis TEXT)",
                "checks (start REAL PRIMARY KEY, file TEXT, hr REAL, rmssd REAL, sdnn REAL, rhythm TEXT, json TEXT)",
                "insight_sessions (file TEXT PRIMARY KEY, mtime REAL, start REAL, duration_s REAL, quality REAL, usable_s REAL, hr REAL, rmssd REAL, sdnn REAL, rhythm TEXT, resp REAL, result TEXT)").forEach { d.execSQL("CREATE TABLE $it") }
            d.execSQL("INSERT INTO meta VALUES ('kept','yes')"); d.version = 1
        }
        val db = HeartlineDatabase.get(context)
        assertEquals("yes", db.meta.get("kept"))
        assertEquals(emptyMap<String, Int>(), db.watchLog.counts())
        nights(db); battery(db); notes(db)
    }

    /** Working out one night used to erase the one before it. */
    private suspend fun nights(db: HeartlineDatabase) {
        val last = LocalDate.now(zone).minusDays(1)
        val dates = listOf(last.minusDays(2), last.minusDays(1), last)
        for ((k, d) in dates.withIndex()) {
            val start = d.atStartOfDay(zone).toEpochSecond()
            db.activity.upsert(List(6 * 60) { ActivityRow(start + 60L * it, 121, 0, 0, 55, 0, 60, 128, 128) })
            // The last night has only the watch's stress scores, on its sleep scale: 28.125 is 28.4 ms, 12.5 is 60 ms.
            if (k < 2) db.health.upsert(List(4) { HealthPoint(OvernightHrv.SAMPLE, start + 3600L * it + 600, 60.0 + 5 * k, """{"night":"$d"}""") })
            else db.health.upsert(List(12) { HealthPoint("stress", start + 1200L * it + 300, 12.5) })
        }
        dates.forEach { storeNightHrv(db, it, zone) }
        storeNightHrv(db, dates[1], zone)
        val rows = db.health.series(OvernightHrv.NIGHT, 0.0)
        assertEquals(3, rows.size)
        assertEquals(listOf(60.0, 65.0), rows.take(2).map { it.value })
        assertEquals(60.0, rows[2].value!!, 4.0)
        assertEquals(dates, rows.map { dayOfTs(it.ts.toDouble(), zone) })
    }

    private suspend fun battery(db: HeartlineDatabase) {
        val now = System.currentTimeMillis() / 1000.0; val from = now - 10 * 3600
        // Ten hours from 80% to 60%, with the screen lit for half of every fourth minute.
        db.watchLog.add(List(21) { LogRow(LogKind.BATTERY, from + it * 1800, 80.0 - it) })
        db.watchLog.add(List(590) { i -> val lit = if (i % 4 == 0) 30 else 0; PowerMinute(from + 60.0 * i + 40, 3.0 + lit / 60.0 * 20, 80.0 - i / 30.0, 4.0, 30, lit, 0, 0, 0, null, 80 - i / 30).entry().let { LogRow(it.kind, it.ts, it.value, it.extra) } })
        val r = WatchLogReader(context, db) { error("not here") }
        val p = r.battery(1)
        assertEquals(60, p.level); assertFalse(p.charging)
        assertEquals(20.0, p.usedPercent, 0.6)
        assertEquals("the parts add up to the whole", p.usedPercent, p.uses.sumOf { it.percent }, 0.05)
        assertEquals(20.0 / 4.81, p.costs.first { it.use == PowerUse.SCREEN }.perHour, 0.3)
        assertEquals(30.0, p.hoursLeft!!, 2.0)
        // The day an hour ago: just after midnight today has none of these minutes yet.
        assertTrue(r.batteryDay(dayOfTs(now - 3600, zone)).mA.isNotEmpty())
    }

    private suspend fun notes(db: HeartlineDatabase) {
        val now = System.currentTimeMillis() / 1000.0
        db.watchLog.add(listOf(LogRow(LogKind.SENT, now - 90 * 86_400, null, """{"app":"WhatsApp","from":"Asha · Trip","text":"old words"}"""), LogRow(LogKind.SENT, now - 60, null, """{"app":"WhatsApp","from":"Asha","text":"new words"}"""),
            LogRow(LogKind.SENT, now - 50, null, """{"app":"","from":"HRV check running"}""")))
        db.watchLog.forgetExtra(LogKind.SENT, now - 30 * 86_400) { x -> org.json.JSONObject(x).takeIf { it.has("text") }?.apply { remove("text") }?.toString() ?: x }
        val p = WatchLogReader(context, db) { error("not here") }.notes(400)
        assertEquals(listOf("Asha" to 2), p.people.map { it.name to it.count })
        assertEquals("new words", p.feed.first().text); assertNull(p.feed.last().text)
    }
}
