package dev.heartline.app.capture

import dev.heartline.app.CaptureAnalysisUi
import dev.heartline.app.CaptureItemUi
import dev.heartline.app.CaptureRunUi
import dev.heartline.app.RoutePoint
import dev.heartline.app.health.FriendMark
import dev.heartline.app.health.Friends
import dev.heartline.app.json
import dev.heartline.app.kept
import dev.heartline.app.perfLog
import dev.heartline.app.stored
import dev.heartline.service.capture.CAPTURE_ENGINE
import dev.heartline.service.capture.CAPTURE_RESULT
import dev.heartline.service.capture.CAPTURE_SESSION
import dev.heartline.service.capture.CaptureSession
import dev.heartline.service.capture.HR_REST_KEY
import dev.heartline.service.capture.captureEngineKey
import dev.heartline.service.capture.captureRest
import dev.heartline.service.capture.captureSession
import dev.heartline.service.capture.json
import dev.heartline.service.phone.geoFixes
import dev.heartline.service.phone.phoneTrackName
import dev.heartline.service.phone.readPhoneTrack
import dev.heartline.data.HeartlineDatabase
import dev.heartline.service.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import kotlin.math.roundToInt

internal class CaptureController(
    private val scope: CoroutineScope, private val db: HeartlineDatabase,
    private val service: StateFlow<WatchService?>, private val ai: dev.heartline.service.ai.AiStore, private val ensureService: suspend () -> WatchService,
    /** Where captures' recordings and phone tracks are kept. */
    private val rawFolder: java.io.File,
) {
    val run = MutableStateFlow<CaptureRunUi?>(null)
    val items = MutableStateFlow<List<CaptureItemUi>>(emptyList())
    private var starting = false
    private var startJob: Job? = null
    val running: Boolean get() = starting || service.value?.captureRunner?.active == true
    init {
        scope.launch { service.collectLatest { s -> if (s != null) s.captureRunner.run.collect { run.value = it } } }
        scope.launch(Dispatchers.Default) { db.meta.observeMatching(listOf(CAPTURE_SESSION, CAPTURE_RESULT, CAPTURE_TITLE), setOf(GYM_LOG_KEY, Friends.KEY, HR_REST_KEY)).collect { meta ->
            val rest = meta[HR_REST_KEY]?.toIntOrNull()?.takeIf { it in 30..120 }
            val log = gymLogFromJson(meta[GYM_LOG_KEY])
            val friends = Friends.parse(meta[Friends.KEY])
            val facts = HashMap<String, TitleFacts>()
            val tp = System.nanoTime()
            gpsSessions = meta.filterKeys { it.startsWith(CAPTURE_SESSION) }.values.mapNotNull { v -> v?.let { runCatching { captureSession(it) }.getOrNull() }?.takeIf { it.gps } }
            val summaries = summaries(meta, rest)
            items.value =
                meta.filterKeys { it.startsWith(CAPTURE_SESSION) }.values.mapNotNull { value ->
                    runCatching {
                        val session = captureSession(value ?: return@runCatching null)
                        val result = summaries[session.id]
                        val item = session.captureItem(result, System.currentTimeMillis() / 1000)
                            .copy(friend = friends.isFriend(FriendMark.Kind.CAPTURE, session.id) ||
                                // Started for a workout a friend did on the watch: theirs too.
                                friends.covers(session.start + ((session.end ?: (session.start + session.plannedS)) - session.start) / 2))
                        if (result != null && genericLabel(item.label)) facts[item.id] = titleFacts(result, log)
                        // The AI's name once it has one; until then the local name, worked out fresh so rule fixes show at once.
                        val stored = meta[CAPTURE_TITLE + item.id]?.let { runCatching { JSONObject(it) }.getOrNull() }
                        val name = facts[item.id]?.let { f -> stored?.takeIf { it.optBoolean("ai") && it.optString("basis") == f.basis }?.optString("title") ?: localTitle(f) }
                        name?.takeIf { it.isNotBlank() }?.let { item.copy(label = it) } ?: item
                    }.getOrNull()
                }.sortedByDescending { it.start }
            perfLog("captures list", tp)
            nameCaptures(facts, meta)
            // Names whose recording is gone (deleted while a name was on its way) are dropped.
            if (naming?.isActive != true) meta.keys.filter { it.startsWith(CAPTURE_TITLE) && (CAPTURE_SESSION + it.removePrefix(CAPTURE_TITLE)) !in meta }
                .forEach { db.meta.delete(it) }
        } }
    }
    /** Captures that recorded the phone's GPS. */
    @Volatile private var gpsSessions: List<CaptureSession> = emptyList()

    /**
     * The phone's GPS over [start] until [end] (epoch seconds) from a capture that recorded it, with [RoutePoint.t] in
     * seconds from [start]; empty when none did.
     */
    suspend fun phoneTrack(start: Long, end: Long): List<RoutePoint> = withContext(Dispatchers.IO) {
        gpsSessions.filter { it.start < end && (it.end ?: (it.start + it.plannedS)) > start }.flatMap { s ->
            readPhoneTrack(java.io.File(rawFolder, phoneTrackName(s.id))).filter { it.ms / 1000 in start until end }.let { fixes ->
                val alt = fixes.associate { ((it.ms / 1000.0) - start).roundToInt() to it.altM }
                fixes.geoFixes(start).map { RoutePoint(it.t, it.lat, it.lon, alt[it.t]) }
            }
        }.sortedBy { it.t }.distinctBy { it.t }
    }

    /** The [CaptureSummary] of every capture in [meta], kept in the database: only a new or changed analysis is read in full. */
    private suspend fun summaries(meta: Map<String, String?>, rest: Int?): Map<String, CaptureSummary> = withContext(Dispatchers.Default) {
        val had = db.meta.get(CAPTURE_SUMMARIES)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val all = meta.filterKeys { it.startsWith(CAPTURE_RESULT) }.entries.map { (key, json) -> async {
            val id = key.removePrefix(CAPTURE_RESULT)
            if (json == null) return@async null
            val of = (json.length * 31 + json.hashCode()) * 31 + (rest ?: 0)
            val kept = had.optJSONObject(id)?.let { runCatching { CaptureSummary.parse(it) }.getOrNull() }?.takeIf { it.of == of }
            (kept ?: runCatching { CaptureSummary.from(captureFromJson(json).withRest(rest), of) }.getOrNull())?.let { id to it }
        } }.awaitAll().filterNotNull().toMap()
        val now = JSONObject(all.toSortedMap().mapValues { it.value.json() } as Map<*, *>).toString()
        if (now != had.toString()) db.meta.set(CAPTURE_SUMMARIES, now)
        all
    }

    /** Analyses opened lately, kept while their JSON is unchanged. */
    private val opened = android.util.LruCache<String, Pair<Int, CaptureAnalysisUi>>(6)
    private fun parsed(id: String, json: String): CaptureAnalysisUi {
        val key = json.length * 31 + json.hashCode()
        opened.get(id)?.takeIf { it.first == key }?.let { return it.second }
        return captureFromJson(json).also { opened.put(id, key to it) }
    }

    fun start(label: String, minutes: Int, forFriend: Boolean = false, phoneGps: Boolean = false) {
        if (running) return
        starting = true
        val pending = CaptureRunUi(label.trim().ifBlank { "Workout" }, System.currentTimeMillis() / 1000, minutes * 60, null, 0, 0)
        run.value = pending
        startJob = scope.launch {
            try { ensureService().captureRunner.start(label, minutes, forFriend, phoneGps) }
            catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e); run.value = (run.value ?: pending).copy(error = e.message ?: "Unable to start capture") }
            finally { starting = false }
        }
    }
    fun stop() {
        if (starting) { startJob?.cancel(); starting = false; run.value = null }
        service.value?.captureRunner?.stop()
    }
    suspend fun detail(id: String): CaptureAnalysisUi? {
        val session = db.meta.get(CAPTURE_SESSION + id)?.let { runCatching { captureSession(it) }.getOrNull() }
        val a = db.meta.get(CAPTURE_RESULT + id)?.takeIf { session != null && db.meta.get(CAPTURE_ENGINE + id) == captureEngineKey(db, session).first }
            ?.let { withContext(Dispatchers.Default) { parsed(id, it) } }?.withRest(captureRest(db)) ?: ensureService().captureRunner.detail(id)
        // The phone's track, when it recorded one: read fresh, it isn't part of the stored analysis.
        val withGps = if (a == null || session?.gps != true) a else withContext(Dispatchers.IO) {
            val fixes = readPhoneTrack(java.io.File(rawFolder, phoneTrackName(id)))
            val alt = fixes.associate { ((it.ms / 1000.0) - session.start).roundToInt() to it.altM }
            a.copy(route = fixes.geoFixes(session.start).filter { it.t <= a.durationS }.map { RoutePoint(it.t, it.lat, it.lon, alt[it.t]) })
        }
        return withGps?.let { r -> titleOf(db.meta.get(CAPTURE_TITLE + id))?.takeIf { genericLabel(r.label) }?.let { r.copy(label = it) } ?: r }
    }

    private fun titleOf(json: String?): String? = json?.let { runCatching { JSONObject(it).optString("title") }.getOrNull() }?.takeIf { it.isNotBlank() }

    private var naming: Job? = null
    /**
     * Gives each capture still labelled "Gym" or "Workout" a short name such as "Back and biceps day": at once from its
     * exercises, then from the AI with the owner's Gemini key. A name is redone only when what it was made from changes
     * (a log imported later, say), and a failed AI request is retried at most every 2 hours, to spare the daily quota.
     */
    private fun nameCaptures(facts: Map<String, TitleFacts>, meta: Map<String, String?>) {
        if (naming?.isActive == true) return
        val now = System.currentTimeMillis() / 1000
        val todo = facts.filter { (id, f) ->
            val j = meta[CAPTURE_TITLE + id]?.let { runCatching { JSONObject(it) }.getOrNull() }
            j == null || j.optString("basis") != f.basis || (!j.optBoolean("ai") && now - j.optLong("tried") > 2 * 3600)
        }
        if (todo.isEmpty()) return
        naming = scope.launch(Dispatchers.IO) {
            val ready = ai.setup().ready(dev.heartline.service.ai.AiSection.TITLES)
            // Newest first, a few per pass: each one written triggers the next pass.
            for ((id, f) in todo.entries.sortedByDescending { it.value.start }.take(4)) {
                val old = meta[CAPTURE_TITLE + id]?.let { runCatching { JSONObject(it) }.getOrNull() }
                // A name from the exercises right away; the AI's, which can take a minute, replaces it.
                if (old == null || old.optString("basis") != f.basis)
                    db.meta.set(CAPTURE_TITLE + id, JSONObject().put("title", localTitle(f)).put("basis", "").put("ai", false).put("tried", 0).toString())
                // Nothing to go on (an empty capture): the local name is all there is, and it spares the quota.
                val empty = f.exercises.isEmpty() && f.sets == 0 && f.watchWorkouts.isEmpty() && f.cardio.isEmpty()
                // The Workout names section's models, keys and retry rules (AI models); a reply without a name is asked again.
                val named = if (!ready || empty) null else runCatching {
                    ai.router.run(dev.heartline.service.ai.AiSection.TITLES) { t ->
                        val r = ai.api.chat(t.provider, t.key, t.model, dev.heartline.service.ai.ChatRequest(TITLE_SYSTEM,
                            listOf(dev.heartline.service.ai.ChatMsg.User(f.prompt())), temperature = 0.2, maxTokens = 1024, json = true), t.timeoutMs)
                        r.text?.let { parseTitle(it) } ?: throw dev.heartline.service.ai.badAnswer("${t.model} gave no name")
                    }.value
                }.onFailure { db.events.add("warn", "Naming a workout capture with AI failed: ${it.message}") }.getOrNull()
                val title = named ?: old?.optString("title")?.takeIf { old.optString("basis") == f.basis && old.optBoolean("ai") && it.isNotBlank() } ?: localTitle(f)
                if (db.meta.get(CAPTURE_SESSION + id) == null) continue // deleted while the AI answered
                db.meta.set(CAPTURE_TITLE + id, JSONObject().put("title", title).put("basis", f.basis).put("ai", named != null || empty).put("tried", now).toString())
            }
        }
    }
    /**
     * The coach's note for a capture, from [facts] (the page's own numbers). Kept per capture and written again only when
     * the facts change (a log corrected, say) or [refresh] asks; throws with a readable message when it can't be written.
     */
    suspend fun savedCoach(id: String): CoachUi? = withContext(Dispatchers.IO) { coachFromJson(db.meta.get(CAPTURE_COACH + id))?.first }

    suspend fun coach(id: String, facts: String, refresh: Boolean): CoachUi = withContext(Dispatchers.IO) {
        val basis = Integer.toHexString(facts.hashCode())
        // A saved note is the session's note: shown as it is, marked when the numbers have changed since, and written
        // again only on request. (Keying it on the numbers made every open ask the AI again while the page's comparisons
        // were still loading, which also used up the free daily quota.)
        if (!refresh) coachFromJson(db.meta.get(CAPTURE_COACH + id))?.let { (note, b) -> return@withContext note.copy(stale = b != basis) }
        check(ai.setup().ready(dev.heartline.service.ai.AiSection.COACH)) { "Choose a model with a key for the coach's note under AI models." }
        // The Coach's note section's models, keys and retry rules (AI models); a reply in the wrong shape is asked again.
        val out = try {
            ai.router.run(dev.heartline.service.ai.AiSection.COACH) { t ->
                val r = ai.api.chat(t.provider, t.key, t.model, dev.heartline.service.ai.ChatRequest(COACH_SYSTEM, listOf(dev.heartline.service.ai.ChatMsg.User(facts)),
                    temperature = 0.3, maxTokens = 2048, json = true), t.timeoutMs)
                (r.text?.let { parseCoach(it) } ?: throw dev.heartline.service.ai.badAnswer("${t.model}'s note didn't come back in the expected shape")) to r.model
            }
        } catch (e: dev.heartline.service.ai.AiFailed) {
            error(if (e.kind == dev.heartline.service.ai.FailKind.QUOTA) "Every model for the coach's note is out of quota for now. The note can be written once one resets, or add another key or fallback under AI models."
                else "The coach's note couldn't be written: ${e.message}")
        }
        val (parsed, model) = out.value
        val (note, next) = parsed
        CoachUi(note, next, model, System.currentTimeMillis() / 1000).also { db.meta.set(CAPTURE_COACH + id, coachJson(it, basis)) }
    }

    fun delete(id: String) { scope.launch {
        try { ensureService().captureRunner.delete(id) }
        catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e); db.events.add("error", "Unable to delete capture: ${e.message}") }
    } }
}
