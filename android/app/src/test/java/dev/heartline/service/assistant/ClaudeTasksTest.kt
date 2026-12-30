package dev.heartline.service.assistant

import dev.heartline.service.ai.HttpReply
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Everything against a fake transport or a server on this machine: nothing here can reach Claude. */
class ClaudeTasksTest {
    private val address = "https://api.anthropic.com/v1/claude_code/routines/trig_01TESTtest/fire"
    private val key = "sk-ant-oat01-not-a-real-key-wxyz"
    private val session = "https://claude.ai/code/session_01TEST"
    private val started = """{"type":"routine_fire","claude_code_session_id":"session_01TEST","claude_code_session_url":"$session"}"""
    private var secret: String? = null
    private val meta = HashMap<String, String>()
    private var clock = 1_000L
    private class Sent(val url: String, val headers: Map<String, String>, val body: String)
    private val sent = ArrayList<Sent>()

    private fun desk(send: suspend (Sent) -> HttpReply) = ClaudeDesk({ secret }, { secret = it }, { secret = null }, { meta[it] }, { k, v -> meta[k] = v },
        { _, url, headers, body, _ -> Sent(url, headers, body!!).also { sent += it }.let { send(it) } }, { clock++ })
    private fun asks() = ClaudeAsk.parseAll(meta[ClaudeDesk.ASKS])

    @Test fun onlyClaudesOwnAddressIsTaken() {
        assertEquals("trig_01TESTtest", ClaudeLink.idOf(" $address\n"))
        assertEquals("trig_01TESTtest", ClaudeLink.idOf("$address/"))
        listOf("", "nonsense", "http://api.anthropic.com/v1/claude_code/routines/trig_1/fire", "https://api.anthropic.com.evil.example/v1/claude_code/routines/trig_1/fire",
            "https://evil.example/v1/claude_code/routines/trig_1/fire", "https://api.anthropic.com@evil.example/v1/claude_code/routines/trig_1/fire",
            "https://me@api.anthropic.com/v1/claude_code/routines/trig_1/fire", "https://api.anthropic.com:8443/v1/claude_code/routines/trig_1/fire",
            "$address?x=1", "$address#x", "https://api.anthropic.com/v1/messages", "https://api.anthropic.com/v1/claude_code/routines/../fire",
            "https://api.anthropic.com/v1/claude_code/routines/a%2Fb/fire", "https://claude.ai/code/routines/trig_1").forEach { assertNull(it, ClaudeLink.idOf(it)) }
        assertEquals(key, ClaudeLink.keyOf("Bearer $key "))
        listOf("", "sk-or-v1-0123456789012345678901", "sk-ant-oat01 with spaces in it", "sk-ant-oat01-line\nbreak-in-the-key", "sk-ant-x").forEach { assertNull(it, ClaudeLink.keyOf(it)) }
    }

    @Test fun savingNeedsBothAndSaysWhatIsWrong() = runBlocking {
        val d = desk { HttpReply(200, started) }
        assertFalse(d.ready())
        assertEquals("Paste the address too.", d.connect("", key))
        assertTrue(d.connect("https://claude.ai/code/routines", key)!!.contains("isn't a scheduled task's address"))
        assertEquals("Paste the key too.", d.connect(address, ""))
        assertTrue(d.connect(address, "hello")!!.contains("isn't a scheduled task's key"))
        assertNull(secret)
        assertNull(d.connect(address, key))
        assertTrue(d.ready()); assertEquals(1, d.changes.value)
        // A new key for the same task keeps the address.
        assertNull(d.connect("", key + "2"))
        assertEquals("trig_01TESTtest" to key + "2", d.link()!!.let { it.id to it.key })
        d.disconnect()
        assertFalse(d.ready()); assertEquals(3, d.changes.value)
        secret = "damaged"; assertFalse(d.ready())
        val broken = ClaudeDesk({ null }, { error("keystore: $key") }, {}, { null }, { _, _ -> })
        assertEquals("The phone couldn't store the key safely, so it wasn't saved.", broken.connect(address, key))
    }

    @Test fun anAskIsOnePostWithTheWordsAndKeepsTheLink() = runBlocking {
        val d = desk { HttpReply(200, started) }
        d.connect(address, key)
        val a = d.ask(" Ask Claude to fix the \"login\" bug ")
        val s = sent.single()
        assertEquals(address, s.url)
        assertEquals("Bearer $key", s.headers["Authorization"]); assertEquals("application/json", s.headers["Content-Type"])
        assertNotNull(s.headers["anthropic-version"])
        assertEquals("""Ask Claude to fix the "login" bug""", JSONObject(s.body).getString("text")); assertEquals(1, JSONObject(s.body).length())
        assertEquals(ClaudeAsk.State.STARTED, a.state); assertEquals(session, a.link); assertNull(a.note)
        assertEquals(listOf(a), asks())
        // The key is in the encrypted store only.
        assertFalse(meta.values.any { "sk-ant" in it }); assertFalse("sk-ant" in a.toString()); assertFalse("sk-ant" in d.link().toString())
    }

    @Test fun aLinkThatIsntClaudesIsNotKept() = runBlocking {
        for (body in listOf(started.replace("claude.ai", "evil.example"), started.replace("https://claude.ai", "https://claude.ai@evil.example"), "not json", "{}")) {
            val a = desk { HttpReply(200, body) }.also { it.connect(address, key) }.ask("x")
            assertEquals(body, ClaudeAsk.State.STARTED, a.state); assertNull(body, a.link); assertTrue(a.note!!.contains("no link"))
        }
    }

    @Test fun eachRefusalSaysWhatToDo() = runBlocking {
        suspend fun note(code: Int, body: String = """{"type":"error","error":{"type":"x","message":"secret detail $key"}}""", after: String? = null, state: ClaudeAsk.State = ClaudeAsk.State.FAILED): String {
            val a = desk { HttpReply(code, body, after) }.also { it.connect(address, key) }.ask("x")
            assertEquals("$code", state, a.state); assertNull(a.link)
            assertFalse("the reply's own words stay out: ${a.note}", "secret detail" in a.note!! || "sk-ant" in a.note)
            return a.note
        }
        assertTrue(note(400).contains("(400)"))
        assertTrue(note(400, """{"error":{"message":"Routine is paused"}}""").contains("paused"))
        assertTrue(note(401).contains("refused the key"))
        assertTrue(note(403).contains("can't start scheduled tasks"))
        assertTrue(note(404).contains("isn't there any more"))
        assertTrue(note(429, after = "1500").endsWith("Try again in 25 minutes."))
        assertTrue(note(429, after = "20").endsWith("Try again in a minute."))
        assertTrue(note(429, after = "10000").endsWith("Try again in 3 hours."))
        assertTrue(note(429, after = "Thu, 01 Jan 1970 00:10:01 GMT").endsWith("Try again in 10 minutes."))
        assertTrue(note(429).endsWith("Try again later.")); assertTrue(note(429, after = "soon").endsWith("Try again later."))
        assertTrue(note(503).contains("too busy")); assertTrue(note(529).contains("too busy"))
        assertTrue(note(302).contains("(302)"))
        // A server error can come after the session was made.
        assertTrue(note(500, state = ClaudeAsk.State.UNCLEAR).contains("may or may not have started"))
        assertTrue(note(504, state = ClaudeAsk.State.UNCLEAR).contains("(504)"))
    }

    @Test fun nothingIsSentTwiceWhateverHappens() = runBlocking {
        val d = desk { throw java.net.SocketTimeoutException("read timed out $key") }
        d.connect(address, key)
        val a = d.ask("Do it")
        assertEquals(1, sent.size); assertEquals(ClaudeAsk.State.UNCLEAR, a.state)
        assertTrue(a.note!!.contains("may have started")); assertFalse("sk-ant" in a.note)
        sent.clear()
        val off = desk { throw ClaudeDesk.NotSent(java.net.UnknownHostException()) }.ask("Do it")
        assertEquals(1, sent.size); assertEquals(ClaudeAsk.State.FAILED, off.state); assertTrue(off.note!!.contains("nothing was sent"))
        sent.clear(); secret = null
        assertEquals(ClaudeAsk.State.FAILED, d.ask("Do it").state)
        secret = ClaudeLink("trig_1", key).json()
        assertEquals(ClaudeAsk.State.FAILED, d.ask("  ").state); assertEquals(ClaudeAsk.State.FAILED, d.ask("x".repeat(65_537)).state)
        assertTrue(sent.isEmpty())
    }

    @Test fun aQuestionThatRunsOutOfTimeStillKeepsItsLink() = runBlocking {
        val arrived = CompletableDeferred<Unit>()
        val d = desk { arrived.complete(Unit); delay(200); HttpReply(200, started) }
        d.connect(address, key)
        assertNull(withTimeoutOrNull(50) { d.ask("Slow one") })
        assertTrue(arrived.isCompleted)
        assertEquals(session, asks().single().link)
        // While it was on its way the list already said it may have started.
        val seen = ArrayList<ClaudeAsk>()
        desk { seen += asks().first(); HttpReply(200, started) }.ask("Another")
        assertEquals(ClaudeAsk.State.UNCLEAR, seen.single().state)
        assertEquals(listOf("Another", "Slow one"), asks().map { it.words })
        val quick = desk { HttpReply(200, started) }
        repeat(40) { quick.ask("n$it") }
        assertEquals(ClaudeDesk.KEEP, asks().size)
        d.clearAsks(); assertTrue(asks().isEmpty())
        assertTrue(ClaudeAsk.parseAll("broken").isEmpty())
    }

    @Test fun earlierQuestionsAreMarkedAsEarlier() {
        assertEquals("Ask Claude to do it", ClaudeDesk.message(" Ask Claude to do it ", emptyList()))
        assertEquals("Earlier in the same conversation I said:\n- a\n- b\n\nNow I said:\nc", ClaudeDesk.message("c", listOf("a", "b")))
        assertTrue(ClaudeDesk.SAVED_PROMPT.contains("routine-fire-payload"))
    }

    // ---- The real connection code, against a server on this machine ----

    private val hits = AtomicInteger()
    private val servers = ArrayList<ServerSocket>()
    @After fun stop() = servers.forEach { it.close() }

    /** Takes requests one at a time, counts them, and answers with what [answer] makes of "POST ... body" (null hangs up). */
    private fun serve(answer: (String) -> String?): String {
        val ss = ServerSocket(0, 5, InetAddress.getLoopbackAddress()).also { servers += it }
        Thread { runCatching { while (true) ss.accept().use { s ->
            hits.incrementAndGet()
            val input = s.getInputStream()
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.read().also { check(it >= 0) }.toChar())
            val length = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
            val body = ByteArray(length); var n = 0
            while (n < length) n += input.read(body, n, length - n).also { check(it > 0) }
            answer(head.toString() + body.decodeToString())?.let { s.getOutputStream().write(it.toByteArray()); s.getOutputStream().flush() }
        } } }.apply { isDaemon = true }.start()
        return "http://127.0.0.1:${ss.localPort}/fire"
    }
    private fun reply(code: Int, body: String, vararg headers: String) =
        (listOf("HTTP/1.1 $code X", "Content-Length: ${body.toByteArray().size}", "Connection: close") + headers).joinToString("\r\n") + "\r\n\r\n" + body
    private fun over(url: String, timeoutMs: Int) = ClaudeDesk({ ClaudeLink("trig_1", key).json() }, {}, {}, { meta[it] }, { k, v -> meta[k] = v },
        { m, _, h, b, _ -> ClaudeDesk.SEND_ONCE(m, url, h, b, timeoutMs) }, { clock++ })

    @Test fun overARealConnection() = runBlocking {
        var seen = ""
        val url = serve { seen = it; reply(200, started) }
        val a = over(url, 2_000).ask("ಕ नमस्ते")
        assertEquals(session, a.link)
        assertTrue(seen, seen.startsWith("POST /fire ")); assertTrue("Authorization: Bearer $key" in seen); assertTrue(seen.endsWith("""{"text":"ಕ नमस्ते"}"""))
        assertEquals(1, hits.get())
    }

    @Test fun refusalsAndLimitsOverARealConnection() = runBlocking {
        for (code in listOf(400, 401, 403, 404, 429, 500, 503)) {
            hits.set(0)
            val r = ClaudeDesk.SEND_ONCE("POST", serve { reply(code, "{}", "Retry-After: 60", "WWW-Authenticate: Bearer") }, emptyMap(), "{}", 2_000)
            assertEquals(code, r.code); assertEquals("$code sent once", 1, hits.get())
            if (code == 429) assertEquals("60", r.retryAfter)
        }
    }

    @Test fun aRedirectIsNotFollowedWithTheKey() = runBlocking {
        val elsewhere = AtomicInteger()
        val other = serve { elsewhere.incrementAndGet(); reply(200, started) }
        assertEquals(307, ClaudeDesk.SEND_ONCE("POST", serve { reply(307, "", "Location: $other") }, mapOf("Authorization" to "Bearer $key"), "{}", 2_000).code)
        assertEquals(0, elsewhere.get()); assertEquals(1, hits.get())
    }

    @Test fun aSlowOrDroppedReplyIsSentOnceAndUnclear() = runBlocking {
        assertEquals(ClaudeAsk.State.UNCLEAR, over(serve { Thread.sleep(600); null }, 200).ask("Slow").state)
        assertEquals(1, hits.get()); hits.set(0)
        // Taken and then hung up on: HttpURLConnection by itself would send this POST a second time.
        val url = serve { null }
        assertEquals(ClaudeAsk.State.UNCLEAR, over(url, 1_000).ask("Dropped").state)
        delay(200); assertEquals(1, hits.get()); hits.set(0)
        runCatching { dev.heartline.service.ai.Http.default("POST", url, emptyMap(), "{}", 1_000) }
        delay(200); assertEquals("what SEND_ONCE is there to prevent", 2, hits.get())
    }

    @Test fun noConnectionMeansNothingWasSent() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        assertEquals(ClaudeAsk.State.FAILED, over("http://127.0.0.1:$port/fire", 500).ask("Hello").state)
    }
}
