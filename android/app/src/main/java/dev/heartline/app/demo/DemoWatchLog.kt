package dev.heartline.app.demo

import dev.heartline.app.DayPoint
import dev.heartline.app.SeriesPoint
import dev.heartline.app.numbers
import dev.heartline.app.watch.BatteryDayUi
import dev.heartline.app.watch.BatteryPageUi
import dev.heartline.app.watch.ChargeUi
import dev.heartline.app.watch.CostUi
import dev.heartline.app.watch.CountUi
import dev.heartline.app.watch.DayUseUi
import dev.heartline.app.watch.DiaryDayUi
import dev.heartline.app.watch.DrainUi
import dev.heartline.app.watch.HrvDayUi
import dev.heartline.app.watch.LifeUi
import dev.heartline.app.watch.MarkUi
import dev.heartline.app.watch.MarkedUi
import dev.heartline.app.watch.NoteUi
import dev.heartline.app.watch.NotesPageUi
import dev.heartline.app.watch.NumbersUi
import dev.heartline.app.watch.PersonUi
import dev.heartline.app.watch.ScreenDayUi
import dev.heartline.app.watch.ScreenPageUi
import dev.heartline.app.watch.SpanUi
import dev.heartline.app.watch.TouchUi
import dev.heartline.app.watch.UseUi
import dev.heartline.app.watch.WakeUi
import dev.heartline.app.watch.WatchLogSource
import dev.heartline.analytics.PowerUse
import dev.heartline.service.phone.DiaryStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Made-up watch log for the demo and the page previews. */
class DemoWatchLog : WatchLogSource {
    private val zone = ZoneId.systemDefault()
    private fun start(d: LocalDate) = d.atStartOfDay(zone).toEpochSecond().toDouble()
    private val today get() = LocalDate.now(zone)
    private fun now() = System.currentTimeMillis() / 1000.0
    override val version = flowOf(0L)
    override val diary = MutableStateFlow(DiaryStatus(lastAt = (now() - 4200).toLong(), nextAt = (now() + 6600).toLong()))
    override suspend fun saveDiary() = "Saved 240 minutes of the watch's diary"
    private val mix = listOf(PowerUse.IDLE to 0.55, PowerUse.SCREEN to 0.25, PowerUse.WORKOUT to 0.09, PowerUse.SENSOR to 0.07, PowerUse.CHECK to 0.02, PowerUse.TRANSFER to 0.02)
    private fun uses(p: Double) = mix.map { (u, s) -> UseUi(u, p * s * 4.81, p * s, 1440 * s) }
    override suspend fun battery(days: Int): BatteryPageUi {
        val to = now(); val from = to - days * 86_400.0; val r = Random(3)
        val levels = ArrayList<SeriesPoint>(); val charges = ArrayList<SpanUi>(); var v = 78.0; var t = from
        while (t < to) {
            if (v < 12) { charges += SpanUi(t, t + 7200, "Charging"); repeat(8) { v = minOf(100.0, v + 11); t += 900; levels += SeriesPoint(t, v) } }
            levels += SeriesPoint(t, v); v -= 0.55 + r.nextDouble() * 0.4; t += 1800
        }
        val costs = listOf(0.62, 3.1, 0.18, 0.55, 0.9, 1.6, 5.0, 0.1)
        return BatteryPageUi(v.toInt().coerceAtLeast(5), false, 41.0, levels, charges, from, to, uses(27.0 * days), 27.0 * days, List(minOf(days, 14)) { DayUseUi(today.minusDays(minOf(days, 14) - 1L - it), 22.0 + it % 5 * 3, uses(22.0 + it % 5 * 3)) },
            PowerUse.entries.map { CostUi(it, costs[it.ordinal], costs[it.ordinal] / 6, 400.0 / (it.ordinal + 1)) }, 1830, List(24) { if (it in 1..7) 0.7 else 1.0 + 0.5 * sin(it / 24.0 * PI) },
            listOf(DrainUi("Outdoor running", (to - 90_000).toLong(), 42, 2.6, true), DrainUi("Strength training", (to - 190_000).toLong(), 70, 2.0, false)),
            listOf(LifeUi(to - 500_000, to - 300_000, 100, 12, 63.0), LifeUi(to - 800_000, to - 520_000, 100, 8, 84.0)), listOf(ChargeUi(to - 200_000, to - 192_800, 11, 100), ChargeUi(to - 510_000, to - 503_000, 9, 97)),
            List(120) { SeriesPoint(to - 200_000 + it * 60, if (it < 25) 330.0 else 330 * Math.exp(-(it - 25) / 30.0)) }, List(120) { SeriesPoint(to - 200_000 + it * 60, minOf(100.0, 11 + it * 0.9)) }, 4.12, 31, 34, 426.0, diaryPerDay = 0.6)
    }
    override suspend fun batteryDay(date: LocalDate): BatteryDayUi {
        val a = start(date); val r = Random(date.toEpochDay()); val end = minOf(a + 86_400, now())
        val mA = generateSequence(a) { it + 60 }.takeWhile { it < end }.map { t -> val h = (t - a) / 3600; SeriesPoint(t, 3.0 + (if (r.nextInt(if (h < 7) 30 else 6) == 0) r.nextDouble() * 14 else r.nextDouble() * 2) + if (h in 18.0..18.8) 7.0 else 0.0) }.toList()
        return BatteryDayUi(date, a, mA, List(48) { SeriesPoint(a + it * 1800, 90.0 - it * 0.55) }.filter { it.t < end }, List(288) { SeriesPoint(a + it * 300, if (it < 84) 0.0 else r.nextDouble() * 60) }.filter { it.t < end },
            listOf(PowerUse.WORKOUT to SpanUi(a + 18 * 3600, a + 18.8 * 3600, "Outdoor running")) + List(20) { PowerUse.CHECK to SpanUi(a + it * 4000, a + it * 4000 + 180, "HRV check") } + (PowerUse.TRANSFER to SpanUi(a + 40_000, a + 40_075, "Saving the diary")),
            emptyList(), listOf(SpanUi(a + 1800, a + 7.5 * 3600, "Asleep")), List(30) { a + 30_000 + r.nextInt(50_000) }, uses(26.0), 26.0)
    }
    override suspend fun diaryDay(date: LocalDate): DiaryDayUi {
        val a = start(date); val r = Random(date.toEpochDay()); val end = minOf(a + 86_400, now()); fun some(n: Int) = List(n) { a + 26_000 + r.nextInt(58_000) }.filter { it < end }.sorted()
        return DiaryDayUi(date, a, listOf(SpanUi(a, end, "Saved")), some(90).map { val g = r.nextDouble() * 2 * PI; val q = 90 + r.nextInt(120); TouchUi(it, (227 + q * cos(g)).toFloat(), (227 + q * sin(g)).toFloat()) }, some(260), some(290), some(60), some(45), some(70), some(22),
            listOf("Wrist raised" to 260, "Touch" to 46, "Side button" to 12, "Notification" to 5), some(24).mapIndexed { i, t -> MarkUi(t, listOf("Notification", "Music", "Flashlight", "Reminder or call")[i % 4]) },
            List(1440) { SeriesPoint(a + it * 60, if (it in 40..450) 70 + r.nextDouble() * 30 else r.nextDouble() * 4) }.filter { it.t < end }, listOf(SpanUi(a + 2400, a + 27_000, "Asleep, said the watch")),
            List(170) { SeriesPoint(a + it * 500, if (it < 55) 55 + r.nextDouble() * 25 else 28 + r.nextDouble() * 18) }.filter { it.t < end }, 57, 96, List(80) { SeriesPoint(a + 2400 + it * 300, 13 + r.nextDouble() * 3) },
            mapOf("up" to 198_759L, "chip" to 17_726, "sensor" to 112_046, "buzz" to 856, "linked" to 193_555, "wrist" to 1347, "notes" to 198), a + 40_000, 12, 58, 9_400_000)
    }
    override suspend fun touches() = (1L..8).flatMap { diaryDay(today.minusDays(it)).touches }
    override suspend fun screen(days: Int): ScreenPageUi {
        val r = Random(5); fun level(h: Double) = (if (h < 7.5) 0.18 else 0.7 + 0.3 * sin((h - 8) / 16 * PI)).toFloat()
        return ScreenPageUi(List(minOf(days, 48)) { ScreenDayUi(today.minusDays(minOf(days, 48) - 1L - it), 560 + r.nextInt(500), 90 + r.nextInt(80)) }, 34_943, 762, 129, List(96) { level(it / 4.0) * 11 + r.nextFloat() * 2 },
            List(7) { d -> List(24) { h -> level(h.toDouble()) * 46 + d + r.nextFloat() * 9 } }, listOf(1874, 8276, 2937, 2481, 13912, 3703, 1536, 224).zip(listOf("0 to 1 s", "2 to 3 s", "4 to 5 s", "6 to 9 s", "10 to 12 s", "13 to 20 s", "21 to 60 s", "Over a minute")).map { CountUi(it.second, it.first) },
            listOf(CountUi("Timed out", 18660), CountUi("Wrist lowered", 17091), CountUi("Covered with a palm", 1765)), listOf(CountUi("Wrist raised", 33800), CountUi("Touch, call or reminder", 2573), CountUi("Side button", 997)), 1.3,
            listOf(CountUi("Most in a day", 1183, "14 Nov"), CountUi("Most in an hour", 158, "from 30 Nov, 16:34"), CountUi("Longest lit", 1017, "9 Nov, 09:30"), CountUi("Longest awake without it", 6660, "from 4 Dec, 13:00")), 62, 73,
            listOf(CountUi("Outdoor running", 55, "6 sessions"), CountUi("Strength training", 49, "3 sessions"), CountUi("Walking", 43, "22 sessions")))
    }
    override suspend fun screenDay(date: LocalDate) = start(date).let { a -> val r = Random(date.toEpochDay()); List(700) { WakeUi(a + r.nextInt(86_400), 1 + r.nextInt(14), "Wrist raised", "Timed out") }.filter { it.t < now() }.sortedBy { it.t } }
    override suspend fun notes(days: Int): NotesPageUi {
        val r = Random(9); val names = listOf("Priya", "Rohan", "Amma", "Work group", "Bank", "Courier")
        val feed = List(60) { NoteUi(now() - it * 2100 - r.nextInt(900), if (it % 5 == 4) "Messages" else "WhatsApp", names[(it * it) % 6], listOf("Reached home", "Dinner at 8?", "Can you check the doc", "Photo", "Your parcel is out for delivery")[it % 5]) }
        return NotesPageUi(1240, names.mapIndexed { i, n -> PersonUi(n, 420 / (i + 1), now() - i * 5000) }, List(24) { if (it < 7) it / 3 else 30 + r.nextInt(70) }, List(minOf(days, 30)) { DayPoint(today.minusDays(minOf(days, 30) - 1L - it), 20.0 + r.nextInt(60)) }, feed, 1240, 790,
            listOf(CountUi("WhatsApp", 960), CountUi("Messages", 180), CountUi("Gmail", 100)))
    }
    override suspend fun numbers() = NumbersUi(4_697_232, 107_882, MarkedUi(46, now() - 3e6), MarkedUi(188, now() - 2.7e6), 292_397, MarkedUi(15_272, now() - 1.5e6), MarkedUi(170, now() - 1.5e6), 247, 224, 51, List(24) { if (it in 4..7) 0 else 5 + it % 9 * 3 },
        listOf(CountUi("Buttons pressed", 1558), CountUi("Music page opened", 490), CountUi("Reminders to move", 292), CountUi("Find my phone", 32), CountUi("Heart rate opened", 48, "9 by voice")), listOf(MarkUi(now() - 1e6, "the battery ran flat"), MarkUi(now() - 3e5, "restarted")), now() - 4e6)
    override suspend fun hrvDay(date: LocalDate): HrvDayUi {
        val a = start(date); val r = Random(date.toEpochDay()); val end = minOf(a + 86_400, now())
        val filled = List(170) { SeriesPoint(a + it * 500, if (it < 55) 55 + r.nextDouble() * 25 else 30 + r.nextDouble() * 20) }.filter { it.t < end }
        return HrvDayUi(date, a, List(30) { SeriesPoint(a + it * 900 + 300, 60 + r.nextDouble() * 18) }.filter { it.t < end } + SeriesPoint(a + 40_000, 44.0), filled, 67.0, 41.0, List(24) { if (it < 8) null else 36.0 + it % 5 * 3 }, 14, 4, 1072)
    }
}
