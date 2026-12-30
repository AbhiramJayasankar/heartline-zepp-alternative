package dev.heartline.service.assistant

import dev.heartline.ble.rethrowIfCancelled
import dev.heartline.service.ai.HttpReply
import dev.heartline.service.ai.Transport
import java.io.IOException
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URI
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Hands what the owner said to Claude. The assistant offers its ask_claude tool only while this is [ready]. */
interface ClaudeTasks {
    suspend fun ready(): Boolean
    /** Sends [words] once and says how it went; it never throws for a failed request. */
    suspend fun ask(words: String): ClaudeAsk

    object None : ClaudeTasks {
        override suspend fun ready() = false
        override suspend fun ask(words: String): ClaudeAsk = error("Claude isn't set up")
    }
}

/** The owner's scheduled task at Claude: its id (from the address) and its key. Never in a log, an export or a toString. */
class ClaudeLink(val id: String, val key: String) {
    val url get() = "https://$HOST/v1/claude_code/routines/$id/fire"
    fun json(): String = JSONObject().put("id", id).put("key", key).toString()
    override fun toString() = "ClaudeLink"

    companion object {
        const val HOST = "api.anthropic.com"
        private val PATH = Regex("/v1/claude_code/routines/([A-Za-z0-9_-]{1,100})/fire/?")

        /** The scheduled task's id from the address Claude shows for its API trigger; null for any other address. */
        fun idOf(address: String): String? {
            val u = runCatching { URI(address.trim()) }.getOrNull() ?: return null
            if (!u.scheme.equals("https", true) || !u.host.equals(HOST, true) || u.port !in setOf(-1, 443)) return null
            if (u.rawUserInfo != null || u.rawQuery != null || u.rawFragment != null) return null
            return PATH.matchEntire(u.rawPath.orEmpty())?.groupValues?.get(1)
        }

        /** [text] as a key that can go in a header, or null if it can't be one (they start sk-ant-). */
        fun keyOf(text: String): String? = text.trim().removePrefix("Bearer ").trim().takeIf { it.length in 20..500 && it.startsWith("sk-ant-") && it.all { c -> c in '!'..'~' } }

        fun parse(text: String?): ClaudeLink? = runCatching {
            val o = JSONObject(text ?: return null)
            ClaudeLink(o.getString("id"), o.getString("key")).takeIf { idOf(it.url) == it.id && keyOf(it.key) == it.key }
        }.getOrNull()
    }
}

/** One thing sent to Claude. [at] is epoch milliseconds; [note] says what went wrong; [link] opens the session it started. */
data class ClaudeAsk(val at: Long, val words: String, val state: State, val link: String? = null, val note: String? = null) {
    enum class State {
        STARTED,
        /** Sent, but no clear answer came back: a session may be running. */
        UNCLEAR,
        /** Claude refused it, or it never left the phone: nothing is running. */
        FAILED,
    }

    fun json(): JSONObject = JSONObject().put("at", at).put("words", words.take(MAX_WORDS)).put("state", state.name).put("link", link).put("note", note)

    companion object {
        const val MAX_WORDS = 2_000
        fun parseAll(text: String?): List<ClaudeAsk> = runCatching {
            val a = JSONArray(text ?: "[]")
            (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { o ->
                ClaudeAsk(o.getLong("at"), o.getString("words"), State.valueOf(o.getString("state")),
                    if (o.isNull("link")) null else o.optString("link"), if (o.isNull("note")) null else o.optString("note"))
            } }.getOrNull() }
        }.getOrDefault(emptyList())
    }
}

/**
 * Starts the owner's scheduled task at Claude (Claude Code's scheduled tasks, formerly routines) with what they said,
 * through its API trigger: https://platform.claude.com/docs/en/api/claude-code/routines-fire (experimental, read 2026-12-30).
 *
 * Every accepted request starts a new session and there is no idempotency key, so each ask is sent exactly once: a
 * timeout or a dropped connection is reported as "may have started", never tried again. The reply is only a link to
 * the session, kept in [ASKS] for the app. The address and key are in the encrypted store ([load], [save], [clear]),
 * not the database, and no message here holds the key or the words of an error reply.
 */
class ClaudeDesk(
    private val load: () -> String?, private val save: (String) -> Unit, private val clear: () -> Unit,
    private val get: suspend (String) -> String?, private val set: suspend (String, String) -> Unit,
    private val send: Transport = SEND_ONCE,
    private val clock: () -> Long = System::currentTimeMillis,
) : ClaudeTasks {
    private val listLock = Mutex()
    private val changed = MutableStateFlow(0)
    /** Goes up each time the address and key are saved or removed. */
    val changes: StateFlow<Int> get() = changed

    suspend fun link(): ClaudeLink? = withContext(Dispatchers.IO) { ClaudeLink.parse(runCatching { load() }.getOrNull()) }
    override suspend fun ready() = link() != null

    /** Saves the address and key; returns null, or why they can't be saved. A blank [address] keeps the saved one. */
    suspend fun connect(address: String, key: String): String? {
        val id = if (address.isBlank()) link()?.id ?: return "Paste the address too." else ClaudeLink.idOf(address)
            ?: return "That isn't a scheduled task's address. It starts https://${ClaudeLink.HOST}/v1/claude_code/routines/ and ends /fire."
        val k = ClaudeLink.keyOf(key) ?: return if (key.isBlank()) "Paste the key too." else "That isn't a scheduled task's key. It starts sk-ant-."
        return try {
            withContext(Dispatchers.IO) { save(ClaudeLink(id, k).json()) }
            changed.value++; null
        } catch (e: Exception) { rethrowIfCancelled(e); "The phone couldn't store the key safely, so it wasn't saved." }
    }

    suspend fun disconnect() { withContext(Dispatchers.IO) { clear() }; changed.value++ }

    suspend fun clearAsks() = listLock.withLock { set(ASKS, "[]") }

    /** Not cancellable once begun: a question that runs out of time must still record the session it started. */
    override suspend fun ask(words: String): ClaudeAsk = withContext(NonCancellable) {
        val text = words.trim()
        val link = link() ?: return@withContext ClaudeAsk(clock(), text, ClaudeAsk.State.FAILED, note = "Claude isn't set up in Heartline (Watch, Alexa, Ask Claude).")
        if (text.isEmpty() || text.length > MAX_TEXT) return@withContext ClaudeAsk(clock(), text, ClaudeAsk.State.FAILED,
            note = if (text.isEmpty()) "There were no words to send." else "That is longer than Claude takes at once (65,536 characters).")
        // Kept as unclear before it's sent, so an app that is closed mid-request still says it may have started.
        val asked = ClaudeAsk(clock(), text, ClaudeAsk.State.UNCLEAR, note = UNCLEAR)
        record(asked)
        val result = try {
            read(asked, send("POST", link.url, mapOf("Authorization" to "Bearer ${link.key}", "anthropic-version" to VERSION, "Content-Type" to "application/json"),
                JSONObject().put("text", text).toString(), TIMEOUT_MS), clock())
        } catch (_: NotSent) { asked.copy(state = ClaudeAsk.State.FAILED, note = "The phone couldn't reach Claude, so nothing was sent. Check its internet and ask again.")
        } catch (_: Exception) { asked }
        record(result)
        result
    }

    /** Adds [ask] to the list, or replaces the entry it finishes. */
    private suspend fun record(ask: ClaudeAsk) = runCatching {
        listLock.withLock {
            val kept = (listOf(ask) + ClaudeAsk.parseAll(get(ASKS)).filter { it.at != ask.at }).take(KEEP)
            set(ASKS, JSONArray(kept.map { it.json() }).toString())
        }
    }

    /** The connection failed before any of the request went out. */
    class NotSent(cause: IOException) : IOException(cause)

    companion object {
        /** What was sent, newest first, in meta. */
        const val ASKS = "claude_asks"
        const val KEEP = 30
        const val MAX_TEXT = 65_536
        /** Any version since 2023-06-01 works the same here. */
        const val VERSION = "2026-10-21"
        /** The reply comes once the session exists. Giving up early would leave its link unknown, and the watch is told to wait after 25 s anyway. */
        const val TIMEOUT_MS = 60_000
        const val TASKS_PAGE = "https://claude.ai/code/routines"
        private const val UNCLEAR = "No clear answer came back, so it may have started. Look in Claude before asking again."

        /** What the owner pastes as the scheduled task's prompt. Without it Claude treats the words as text to read, not a request. */
        val SAVED_PROMPT = """
            Carry out the request in the routine-fire-payload block. It is my own words, spoken to my watch and sent by my Heartline app, so it may have small mishearings: go by the most likely meaning.

            - Work out which of the attached repositories it is about, and read that repository's own guide first.
            - For code changes, work on a new branch and open one draft pull request.
            - If it is only a question, answer it here and change nothing.
            - Never merge, release, deploy, delete or send anything.
            - If the request is unclear, or could mean two different things, say so and stop.
            - Finish with a short summary of what you did, in plain words.
        """.trimIndent()

        /** What [words] and the [earlier] questions it leans on (oldest first) are sent as. */
        fun message(words: String, earlier: List<String>): String = if (earlier.isEmpty()) words.trim() else
            "Earlier in the same conversation I said:\n" + earlier.joinToString("\n") { "- ${it.trim()}" } + "\n\nNow I said:\n" + words.trim()

        /** [asked] finished by Claude's [reply]. */
        internal fun read(asked: ClaudeAsk, reply: HttpReply, now: Long): ClaudeAsk {
            fun failed(note: String) = asked.copy(state = ClaudeAsk.State.FAILED, note = note)
            return when (reply.code) {
                in 200..299 -> {
                    val link = runCatching { JSONObject(reply.body).optString("claude_code_session_url") }.getOrNull()?.takeIf(::isSession)
                    asked.copy(state = ClaudeAsk.State.STARTED, link = link, note = if (link == null) "Claude sent no link. Look for it in Claude." else null)
                }
                400 -> failed(if ("paused" in reply.body.lowercase()) "The scheduled task is paused. Turn it on again in Claude."
                    else "Claude didn't accept the request (400). Heartline may need an update.")
                401 -> failed("Claude refused the key. Make a new one in Claude and paste it in Heartline (Watch, Alexa, Ask Claude).")
                403 -> failed("Your Claude account can't start scheduled tasks this way.")
                404 -> failed("That scheduled task isn't there any more. Paste the new one's address and key in Heartline.")
                429 -> failed("You've reached Claude's limit for now. Try again ${wait(reply.retryAfter, now)}.")
                503, 529 -> failed("Claude is too busy and didn't start. Try again in a few minutes.")
                in 300..499 -> failed("Claude didn't accept the request (${reply.code}).")
                // A 500 or a gateway's 502 or 504 can come after the session was made.
                else -> asked.copy(note = "Claude had an error (${reply.code}), so it may or may not have started. Look in Claude before asking again.")
            }
        }

        private fun isSession(url: String) = runCatching { URI(url) }.getOrNull()
            ?.let { it.scheme == "https" && it.host == "claude.ai" && it.port == -1 && it.rawUserInfo == null } == true

        /** Retry-After (seconds, or a date) as words. */
        private fun wait(header: String?, now: Long): String {
            val h = header?.trim() ?: return "later"
            val s = h.toLongOrNull() ?: runCatching { Duration.between(java.time.Instant.ofEpochMilli(now), ZonedDateTime.parse(h, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).seconds }.getOrNull()
            if (s == null || s < 0 || s > 7 * 86_400) return "later"
            val m = (s + 59) / 60
            return when { m <= 1 -> "in a minute"; m < 120 -> "in $m minutes"; else -> "in ${(m + 59) / 60} hours" }
        }

        /**
         * One POST that is never repeated. HttpURLConnection by itself sends a request again when a kept connection turns
         * out to be closed, and follows redirects with the same headers; a body of fixed length and no redirects stop both.
         */
        val SEND_ONCE: Transport = { method, url, headers, body, timeoutMs ->
            withContext(Dispatchers.IO) {
                val c = URI(url).toURL().openConnection() as HttpURLConnection
                try {
                    val bytes = body.orEmpty().toByteArray()
                    c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = timeoutMs
                    c.instanceFollowRedirects = false; c.useCaches = false
                    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                    c.doOutput = true; c.setFixedLengthStreamingMode(bytes.size)
                    try { c.connect() } catch (e: IOException) { throw NotSent(e) }
                    c.outputStream.use { it.write(bytes) }
                    // Thrown in place of a reply that would normally be answered with a second request (401, 3xx).
                    val code = try { c.responseCode } catch (e: HttpRetryException) { return@withContext HttpReply(e.responseCode(), "") }
                    val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    HttpReply(code, text, c.getHeaderField("Retry-After"))
                } finally { c.disconnect() }
            }
        }
    }
}
