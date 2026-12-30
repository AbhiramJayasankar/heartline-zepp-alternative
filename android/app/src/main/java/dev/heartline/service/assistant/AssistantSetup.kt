package dev.heartline.service.assistant

import android.content.Context
import dev.heartline.HeartlineApp
import dev.heartline.app.phone.FetchedWeather
import dev.heartline.app.health.FriendStore
import dev.heartline.app.HeartlineController
import dev.heartline.app.phone.OpenMeteo
import dev.heartline.app.phone.PhoneLocation
import dev.heartline.app.phone.WeatherConfig
import dev.heartline.app.health.friendFree
import dev.heartline.app.phone.weatherPlace
import dev.heartline.ble.rethrowIfCancelled
import dev.heartline.data.AppSettings
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.model.Units
import dev.heartline.service.ai.AiSection
import dev.heartline.service.ai.AiStore
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Open-Meteo for the place in Heartline's weather settings, the phone's location by default (whether or not weather is sent to the watch). */
class PlaceWeather(private val db: HeartlineDatabase, private val settings: AppSettings, private val location: PhoneLocation,
                   private val client: OpenMeteo = OpenMeteo()) : AssistantWeather {
    private var cached: FetchedWeather? = null
    private var cachedFor: Any? = null

    override val fahrenheit get() = settings.units.value == Units.IMPERIAL

    override suspend fun latest(): FetchedWeather {
        val place = weatherPlace(WeatherConfig.parse(db.meta.get(WeatherConfig.KEY)), location)
            ?: error("Heartline doesn't know where the phone is; allow location or pick a place in its weather settings")
        val key = "%.2f,%.2f".format(Locale.ROOT, place.lat, place.lon)
        cached?.takeIf { cachedFor == key && System.currentTimeMillis() / 1000 - it.fetchedAt < 30 * 60 }?.let { return it }
        val fresh = try { client.fetch(place) } catch (e: Exception) { rethrowIfCancelled(e); error("couldn't reach Open-Meteo") }
        cached = fresh; cachedFor = key
        return fresh
    }
}

/**
 * The assistant the Alexa button and the app's test buttons share: Heartline's data (through [controller], the same
 * numbers the app's screens show: a short glance up front and [HealthTools] for detail), weather, [WebSearch] and saved keys.
 * [actions] and [workout] come from the watch service.
 */
fun watchAssistant(context: Context, db: HeartlineDatabase, settings: AppSettings, controller: HeartlineController,
                   actions: AssistantActions = AssistantActions.None, workout: () -> String? = { null },
                   store: AiStore = (context.applicationContext as HeartlineApp).ai,
                   claude: ClaudeTasks = (context.applicationContext as HeartlineApp).claude): WatchAssistant = WatchAssistant(
    ai = AssistantAi(store),
    aiReady = { store.setup().ready(AiSection.ASSISTANT) },
    facts = { t ->
        val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        val since = t.toEpochSecond() - 6 * 3600.0
        // Live readings (heart checks, workouts) and the per-minute heart rate synced with the activity data, whichever is newer.
        // Nothing from a friend's time on the watch (dev.heartline.app.health.Friends).
        val friends = FriendStore.read(db)
        val live = db.heartRate.since(since).filter { !friends.covers(it.ts.toLong()) }.maxByOrNull { it.ts }?.let { it.ts.toLong() to it.bpm.toInt() }
        val minutes = db.activity.minutes(since, t.toEpochSecond().toDouble()).filter { !friends.covers(it.ts) }
        val synced = minutes.lastOrNull { (it.hr ?: 0) in 30..220 }?.let { it.ts to it.hr!! }
        val hr = listOfNotNull(live, synced).maxByOrNull { it.first }
            ?.let { (ts, bpm) -> "$bpm bpm at ${Instant.ofEpochSecond(ts).atZone(t.zone).format(clock)}" }
        val steps = runCatching {
            val from = t.toLocalDate().atStartOfDay(t.zone).toEpochSecond().toDouble()
            if (friends.marks.isEmpty()) db.activity.summary(from, t.toEpochSecond().toDouble()).steps.toInt()
            else friendFree(db.activity.range(from, t.toEpochSecond().toDouble()), friends).sumOf { it.steps ?: 0 }
        }.getOrNull()
        val asOf = db.activity.lastTs()?.let { Instant.ofEpochSecond(it).atZone(t.zone).format(clock) }
        val health = runCatching { healthSummary(controller, t) }.getOrNull()
        WatchAssistant.Facts(hr, steps, asOf, health, workout())
    },
    weather = PlaceWeather(db, settings, PhoneLocation(context, db)),
    store = object : AssistantStore {
        override suspend fun get(key: String) = db.meta.get(key)
        override suspend fun set(key: String, value: String) = db.meta.set(key, value)
    },
    actions = actions,
    data = object : DataTools {
        val health = HealthTools(controller)
        val web = WebSearch({ WebSearchConfig.parse(db.meta.get(WebSearchConfig.KEY)) }, { AlexaSettings.parse(db.meta.get(AlexaSettings.KEY)).webResults })
        override val tools = listOf(health.tool(WatchAssistant.OWN_TOPICS)) + web.tools
        override suspend fun run(name: String, args: JSONObject) = health.run(name, args) ?: web.run(name, args)
    },
    settings = { AlexaSettings.parse(db.meta.get(AlexaSettings.KEY)) },
    claude = claude,
)

/** A short glance at today for the brain's instructions (the detail is in [HealthTools]), from the app's Today and Health data. */
suspend fun healthSummary(controller: HeartlineController, t: ZonedDateTime): String {
    val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    fun at(epoch: Long) = Instant.ofEpochSecond(epoch).atZone(t.zone).format(clock)
    fun hm(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
    fun r(v: Double?, digits: Int = 0) = v?.let { if (digits == 0) Math.round(it).toString() else "%.${digits}f".format(Locale.ROOT, it) }
    val lines = ArrayList<String>()
    controller.today.value?.let { d ->
        d.readiness?.let { lines += "${d.readinessLabel}: $it out of 100" + (d.recommendation?.let { r -> ". Suggestion: $r" } ?: "") }
        listOfNotNull(d.sleepScore?.let { "sleep score $it" }, d.strain?.let { "strain ${r(it, 1)}" }, d.bodyBattery?.let { "body battery $it" },
            d.restingHr?.let { "sleeping heart rate (lowest 30 min of last night) $it bpm" }, d.awakeRestingHr?.let { "awake resting heart rate $it bpm" }).takeIf { it.isNotEmpty() }?.let { lines += "Scores: " + it.joinToString(", ") }
        d.lastNight?.let { n ->
            val asleep = n.deepMin + n.lightMin + n.remMin
            lines += "Last night's sleep: ${at(n.start)} to ${at(n.end)}, ${hm(asleep)} asleep (deep ${hm(n.deepMin)}, light ${hm(n.lightMin)}, REM ${hm(n.remMin)}, awake ${hm(n.awakeMin)})"
        }
        d.alerts.forEach { lines += "Heartline alert: ${it.title}. ${it.detail}" }
    }
    withTimeoutOrNull(5_000) { controller.healthDay(t.toLocalDate()).first() }?.let { h ->
        listOfNotNull(h.restingHr?.let { "sleeping $it" }, h.awakeRestingHr?.let { "awake resting $it" }, h.hrMin?.let { "lowest $it" }, h.hrAvg?.let { "average $it" }, h.hrMax?.let { "highest $it" })
            .takeIf { it.isNotEmpty() }?.let { lines += "Heart rate today (bpm): " + it.joinToString(", ") + if (h.hrHighMinutes > 0) "; ${h.hrHighMinutes} min high" else "" }
        if (h.stressAvg != null) lines += "Stress today (0 to 100): average ${h.stressAvg}, highest ${h.stressMax ?: "?"}"
        lines += "Activity today: ${h.stepsTotal} steps" + listOfNotNull(h.distanceM?.let { "${r(it / 1000.0, 1)} km" }, h.caloriesKcal?.let { "$it kcal" },
            "${h.activeMinutes} active min", "watch worn ${hm(h.wornMinutes)}").joinToString(", ", ", ") +
            (h.paiToday?.let { "; PAI ${r(it)} today" } ?: "") + (h.paiTotal?.let { ", ${r(it)} this week" } ?: "")
        h.workouts.filter { !it.friend }.takeIf { it.isNotEmpty() }?.let { w -> lines += "Workouts today: " + w.joinToString(", ") { "${it.type} at ${at(it.start)}" } }
    }
    return lines.joinToString("\n")
}
