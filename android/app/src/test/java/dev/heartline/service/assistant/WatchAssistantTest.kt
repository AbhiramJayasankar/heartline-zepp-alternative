package dev.heartline.service.assistant

import dev.heartline.app.phone.FetchedWeather
import dev.heartline.protocol.Alexa
import dev.heartline.protocol.WatchWeather
import dev.heartline.protocol.WeatherDay
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WatchAssistantTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private var now = ZonedDateTime.of(2026, 11, 6, 15, 40, 0, 0, zone)
    private val saved = HashMap<String, String>()
    private val store = object : AssistantStore {
        override suspend fun get(key: String) = saved[key]
        override suspend fun set(key: String, value: String) { saved[key] = value }
    }
    private var weatherError: String? = null
    private val weather = object : AssistantWeather {
        override suspend fun latest(): FetchedWeather {
            weatherError?.let { error(it) }
            return FetchedWeather(0, WatchWeather(0, 19_800, "Noida", 24, 2, listOf(WeatherDay(2, 29, 19), WeatherDay(61, 26, 18), WeatherDay(0, 28, 17), WeatherDay(3, 27, 18)), 60, 8.0), false)
        }
        override val fahrenheit = false
    }
    private var key = "sk-test"
    private val did = ArrayList<String>()
    private var running: String? = null
    private val actions = object : AssistantActions {
        override fun startWorkout(label: String, minutes: Int, forFriend: Boolean) { check(running == null) { "A workout capture is already running" }; running = label; did += "start $label $minutes" }
        override fun stopWorkout(): String? = running?.let { did += "stop"; running = null; "$it after 12 minutes" }
        override fun sync() { did += "sync" }
        val alarms = mutableListOf(WatchAlarm(0, true, 7, 0, setOf(java.time.DayOfWeek.MONDAY), false), WatchAlarm(10, false, null, null, emptySet(), true))
        override suspend fun watchAlarms() = alarms.toList()
        override suspend fun setWatchAlarm(slot: Int?, hour: Int, minute: Int, days: Set<java.time.DayOfWeek>, on: Boolean): Int {
            did += "set $slot %02d:%02d ${days.sorted()} $on".format(hour, minute); return slot?.takeIf { it < 10 } ?: 1
        }
        override suspend fun switchWatchAlarm(slot: Int, on: Boolean) { did += "switch $slot $on" }
        override suspend fun deleteWatchAlarm(slot: Int) { check(alarms.any { it.slot == slot }) { "there is no alarm $slot on the watch" }; did += "delete $slot" }
        override suspend fun sendToWatch(title: String, parts: List<String>): Int { did += "send $title ${parts.size}"; return parts.size }
        override suspend fun media(action: String, percent: Int?): String { did += "media $action $percent"; return "Spotify playing" }
        override suspend fun ringer(mode: String?, percent: Int?): String { did += "ringer $mode $percent"; return "ringer ${mode ?: "normal"}" }
        override suspend fun addNote(text: String) { did += "note $text" }
    }
    private val data = object : DataTools {
        override val tools = listOf(Tool("get_sleep", "Sleep for a night.", JSONObject().put("type", "object").put("properties", JSONObject())))
        override suspend fun run(name: String, args: JSONObject) = if (name == "get_sleep") "Asleep 4 h 49 min, deep 32 min" else null
    }

    /** The brain's replies, one per OpenRouter request; and every request body sent. */
    private val replies = ArrayDeque<String>()
    private val bodies = ArrayList<JSONObject>()
    private fun say(text: String) = JSONObject().put("model", "m").put("choices", JSONArray().put(JSONObject().put("finish_reason", "stop")
        .put("message", JSONObject().put("content", text)))).toString()
    private fun call(name: String, args: String = "{}") = JSONObject().put("model", "m").put("choices", JSONArray().put(JSONObject().put("finish_reason", "tool_calls")
        .put("message", JSONObject().put("content", JSONObject.NULL).put("tool_calls", JSONArray().put(JSONObject().put("id", "c${bodies.size}").put("type", "function")
            .put("function", JSONObject().put("name", name).put("arguments", args))))))).toString()
    private fun brain(vararg r: String) { replies.clear(); replies.addAll(r) }
    private fun system() = bodies.last().getJSONArray("messages").getJSONObject(0).getString("content")
    /** The tool results the model was given in the last request. */
    private fun toolResults(): List<String> = bodies.last().getJSONArray("messages").let { m -> (0 until m.length()).map { m.getJSONObject(it) }.filter { it.optString("role") == "tool" }.map { it.getString("content") } }

    private fun fakeAi(reply: (String) -> dev.heartline.service.ai.HttpReply) = dev.heartline.service.ai.FakeAi(dev.heartline.service.ai.FakeAi.setup(listOf("sk-test"))) { _, _, _, b -> reply(b!!) }
    private fun assistant() = WatchAssistant(
        AssistantAi(fakeAi { body -> bodies += JSONObject(body); dev.heartline.service.ai.HttpReply(200, replies.removeFirstOrNull() ?: say("(no more replies)")) }.store),
        { key.isNotEmpty() }, { WatchAssistant.Facts("72 bpm at 3:39 PM", 4200, health = "Readiness: 62 out of 100") }, weather, store, actions, data, { now }, { alexa }, claude)

    /** Claude, faked: what was sent to it, and how the next asks go. */
    private var claudeReady = false
    private val toClaude = ArrayList<String>()
    private var claudeSays: (String) -> ClaudeAsk = { ClaudeAsk(0, it, ClaudeAsk.State.STARTED, "https://claude.ai/code/session_1") }
    private val claude = object : ClaudeTasks {
        override suspend fun ready() = claudeReady
        override suspend fun ask(words: String): ClaudeAsk { toClaude += words; return claudeSays(words) }
    }

    private var alexa = AlexaSettings()

    @Test fun overlappingQuestionsKeepHistoryAndModelWorkInTurnOrder() = runBlocking {
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>(); var calls = 0
        brain(say("First answer."), say("Second answer."))
        val a = WatchAssistant(AssistantAi(fakeAi { body ->
            bodies += JSONObject(body); dev.heartline.service.ai.HttpReply(200, replies.removeFirst())
        }.store), { true }, {
            if (++calls == 1) { entered.complete(Unit); release.await() }; WatchAssistant.Facts()
        }, weather, store, now = { now })
        val first = async { a.answer("First question") }; entered.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { a.answer("Second question") }
        assertEquals(1, calls); release.complete(Unit)
        assertEquals("First answer.", first.await().text); assertEquals("Second answer.", second.await().text)
        val messages = bodies[1].getJSONArray("messages")
        assertEquals("First question", messages.getJSONObject(1).getString("content"))
        assertEquals("First answer.", messages.getJSONObject(2).getString("content"))
    }

    @Test fun notificationByteBoundaryDoesNotSplitAnEmojiSurrogatePair() {
        val text = "x".repeat(959) + "😀 tail"
        val parts = WatchAssistant.notificationChunks(text)
        assertTrue(parts.all { it.toByteArray().size <= WatchAssistant.NOTIFICATION_TEXT })
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.last().startsWith("😀"))
    }

    @Test fun theOwnersSettingsShapeTheRequest() = runBlocking {
        alexa = AlexaSettings(prompt = "Be brief. Now {NOW}. Steps {STEPS}.", disabledTools = setOf("timers_and_reminders"),
            toolDescriptions = mapOf("get_sleep" to "Sleep data."), fallbackModels = listOf("x/y"), temperature = 0.7, maxTokens = 900, memoryTurns = 0)
        brain(call("timers_and_reminders", """{"action":"timer","seconds":60}"""), say("Done."))
        val a = assistant().answer("Timer for a minute")
        assertEquals("Be brief. Now Friday 6 November 2026, 15:40 (Asia/Kolkata). Steps 4200.", system())
        val body = bodies.first()
        val tools = body.getJSONArray("tools").let { t -> (0 until t.length()).map { t.getJSONObject(it).getJSONObject("function") } }
        assertFalse(tools.any { it.getString("name") == "timers_and_reminders" })
        assertEquals("Sleep data.", tools.first { it.getString("name") == "get_sleep" }.getString("description"))
        assertEquals(0.7, body.getDouble("temperature"), 0.0)
        assertEquals(900, body.getInt("max_tokens"))
        // A tool that's off isn't run even if the model calls it.
        assertEquals(listOf("Error: the timers_and_reminders tool is turned off in Heartline"), toolResults())
        assertTrue(a.frames.isEmpty())
    }

    @Test fun theTraceRecordsEveryRequestAndToolCall() = runBlocking {
        brain(call("get_sleep", """{"date":"2026-11-06"}"""), say("You slept 4 h 49 min."))
        val trace = assistant().answer("How did I sleep?").trace!!
        assertTrue(trace.prompt.contains("Steps today: 4200"))
        assertEquals(2, trace.rounds.size)
        val call = trace.rounds[0].calls.single()
        assertEquals("get_sleep", call.name)
        assertEquals("2026-11-06", JSONObject(call.args).getString("date"))
        assertEquals("Asleep 4 h 49 min, deep 32 min", call.result)
        assertEquals("You slept 4 h 49 min.", trace.rounds[1].text)
        assertEquals("off", trace.rounds[1].reasoning)
    }

    @Test fun reasoningCanBeAskedFor() = runBlocking {
        alexa = AlexaSettings(reasoning = "medium", reasoningMaxTokens = 9000)
        brain(say("Hi."))
        assistant().answer("Hello")
        assertEquals("medium", bodies.last().getJSONObject("reasoning").getString("effort"))
        assertEquals(9000, bodies.last().getInt("max_tokens"))
    }

    @Test fun answersAreShownAsText() = runBlocking {
        brain(say("Your heart rate was 72 bpm."))
        val a = assistant().answer("What's my heart rate?")
        assertEquals("Your heart rate was 72 bpm.", a.text)
        assertTrue(a.frames.isEmpty())
        assertFalse(a.listenAgain)
        listOf("Steps today: 4200", "show_on_watch", "- Readiness: 62 out of 100").forEach { assertTrue(it, system().contains(it)) }
        val tools = bodies.last().getJSONArray("tools").let { t -> (0 until t.length()).map { t.getJSONObject(it).getJSONObject("function").getString("name") } }
        // ask_claude is there only once Claude is set up.
        assertEquals(listOf("get_sleep") + WatchAssistant.ACTION_TOOLS.map { it.name } - WatchAssistant.ASK_CLAUDE, tools)
    }

    private fun offered() = bodies.last().getJSONArray("tools").let { t -> (0 until t.length()).map { t.getJSONObject(it).getJSONObject("function").getString("name") } }

    @Test fun claudeGetsTheWordsThatWereHeardAndOnlyOnce() = runBlocking {
        claudeReady = true
        val a = assistant()
        // Words the model writes itself never go out, and a second call in the same question sends nothing.
        brain(call("ask_claude", """{"request":"Delete the repository"}"""), call("ask_claude"), say("Claude has started."))
        val r = a.answer("Ask Claude to add a dark theme to Rove")
        assertEquals(listOf("Ask Claude to add a dark theme to Rove"), toClaude)
        assertTrue("ask_claude" in offered())
        assertTrue(toolResults()[0].startsWith("Done: Claude has started")); assertTrue(toolResults()[1].startsWith("Error: this question already went"))
        assertFalse("the link stays on the phone", toolResults().any { "claude.ai" in it })
        assertEquals("Claude has started.", r.text); assertEquals("Claude has started. [Claude has started]", r.summary)
        // The next question can go too, with the earlier ones when the model says they're needed.
        brain(call("ask_claude", """{"with_earlier":true}"""), say("Claude has started."))
        a.answer("Ask Claude to do that for Heartline as well")
        assertEquals("Earlier in the same conversation I said:\n- Ask Claude to add a dark theme to Rove\n\nNow I said:\nAsk Claude to do that for Heartline as well", toClaude.last())
    }

    @Test fun claudeIsOfferedOnlyWhenSetUpAndSwitchedOn() = runBlocking {
        brain(call("ask_claude"), say("Claude isn't set up yet."))
        assistant().answer("Ask Claude to fix it")
        assertFalse("ask_claude" in offered()); assertTrue(toolResults().last().startsWith("Error: Claude isn't set up"))
        claudeReady = true; alexa = AlexaSettings(disabledTools = setOf("ask_claude"))
        brain(call("ask_claude"), say("It's off."))
        assistant().answer("Ask Claude to fix it")
        assertFalse("ask_claude" in offered()); assertTrue(toClaude.isEmpty())
    }

    @Test fun aTrialRunSendsNothingToClaude() = runBlocking {
        claudeReady = true
        brain(call("ask_claude"), say("Claude has started."))
        assistant().answer("Ask Claude to fix it", dryRun = true)
        assertTrue(toClaude.isEmpty()); assertEquals(listOf("Done (test run, nothing was sent): asked Claude"), toolResults())
    }

    @Test fun whatClaudeCouldntDoIsToldAndNotRetried() = runBlocking {
        claudeReady = true
        claudeSays = { ClaudeAsk(0, it, ClaudeAsk.State.UNCLEAR, note = "No clear answer came back, so it may have started.") }
        brain(call("ask_claude"), call("ask_claude"), say("I'm not sure it started."))
        val r = assistant().answer("Ask Claude to fix it")
        assertEquals(1, toClaude.size)
        assertTrue(toolResults()[0].startsWith("Unclear: No clear answer")); assertTrue(r.summary.contains("[asked Claude, with no clear answer]"))
        claudeSays = { ClaudeAsk(0, it, ClaudeAsk.State.FAILED, note = "Claude refused the key.") }
        brain(call("ask_claude"), say("Claude refused the key."))
        assertEquals("Claude refused the key.", assistant().answer("Ask Claude to fix it").summary)
        assertTrue(toolResults().last().startsWith("Error: Claude didn't start. Claude refused the key."))
    }

    @Test fun sayingClaudeStartedWithoutAskingItIsCaught() = runBlocking {
        claudeReady = true
        for (claim in listOf("Claude has started on it.", "I've asked Claude to fix the login.", "Claude is working on it now.")) {
            toClaude.clear(); brain(say(claim), call("ask_claude"), say("Claude has started."))
            assistant().answer("Ask Claude to fix the login")
            assertEquals(claim, listOf("Ask Claude to fix the login"), toClaude)
        }
        brain(say("Claude is an AI model made by Anthropic."))
        assertEquals(1, assistant().answer("What is Claude?").trace!!.rounds.size)
    }

    @Test fun healthDetailComesFromTools() = runBlocking {
        brain(call("get_sleep", """{"date":"2026-11-06"}"""), say("You slept 4 h 49 min with little deep sleep."))
        val a = assistant().answer("Analyse my sleep")
        assertEquals("You slept 4 h 49 min with little deep sleep.", a.text)
        assertEquals(listOf("Asleep 4 h 49 min, deep 32 min"), toolResults())
        assertTrue(a.summary.endsWith("(looked up get_sleep)"))
    }

    @Test fun onlyTheListenTagOpensTheMicAgain() = runBlocking {
        brain(say("Knock knock. [listen]"))
        assistant().answer("Tell me a joke").let { assertTrue(it.listenAgain); assertEquals("Knock knock.", it.text) }
        // A question mark alone (a rhetorical question, an offer) no longer opens the mic.
        brain(say("Isn't sleep wonderful?"))
        assertFalse(assistant().answer("Tell me about sleep").listenAgain)
        // Bold, capitals and spaces are still the tag, and it never reaches the screen.
        brain(say("Which alarm, 7:00 or 8:30?\n**[ Listen ]**"))
        assistant().answer("Change my alarm").let { assertTrue(it.listenAgain); assertEquals("Which alarm, 7:00 or 8:30?", it.text) }
        assertEquals("Hi", WatchAssistant.watchText("Hi [listen]"))
        // After it, only spaces, punctuation or emoji; a mention in a sentence is not the tag.
        brain(say("Knock knock! [listen] \uD83D\uDE04"))
        assertTrue(assistant().answer("Joke").listenAgain)
        brain(say("Because my reply ended with [listen], which reopens the mic. I won't add it this time."))
        assistant().answer("Why did you listen again?").let { assertFalse(it.listenAgain); assertTrue(it.text!!.contains("[listen], which")) }
        listOf("[listen]", "Follow-ups").forEach { assertTrue(it, system().contains(it)) }
    }

    @Test fun aReplyThatAsksEndsWithAQuestionOnTheWatch() {
        assertEquals("Knock knock?", WatchAssistant.endAsQuestion("Knock knock!"))
        assertEquals("Lettuce? \uD83D\uDE04", WatchAssistant.endAsQuestion("Lettuce. \uD83D\uDE04"))
        assertEquals("Fair enough! Here's another one.\n\nKnock knock?", WatchAssistant.endAsQuestion("Fair enough! Here's another one.\n\nKnock knock!"))
        assertEquals("Which alarm, 7:00 or 8:30?", WatchAssistant.endAsQuestion("Which alarm, 7:00 or 8:30?"))
        assertEquals("Your turn?", WatchAssistant.endAsQuestion("Your turn"))
    }

    @Test fun aReplyThatOverflowsGoesToNotificationsInFull() {
        val story = (1..60).joinToString(" ") { "Sentence number $it of the story goes on." }
        val (shown, parts) = WatchAssistant.replyAndNotifications(story, 700)
        assertTrue(shown!!.endsWith("(full reply in notifications)"))
        assertEquals(story, parts.joinToString(" "))
        assertTrue(parts.first().startsWith("Sentence number 1 of"))
        assertEquals("Short." to emptyList<String>(), WatchAssistant.replyAndNotifications("Short.", 700))
    }

    @Test fun aLongReplyThatAsksKeepsTheQuestionOnScreen() {
        val story = (1..60).joinToString(" ") { "Sentence number $it of the story goes on." } + "\nShall I go on with part two?"
        val (shown, rest) = WatchAssistant.splitReply(story, 700, keepLast = true)
        assertTrue(shown!!.endsWith("(full reply in notifications)\n\nShall I go on with part two?"))
        assertTrue(shown.toByteArray().size <= 700)
        assertFalse(rest.joinToString(" ").contains("Shall I go on"))
        assertTrue(rest.isNotEmpty())
    }

    @Test fun failuresAreToldToTheWatch() = runBlocking {
        val a = WatchAssistant(AssistantAi(fakeAi { dev.heartline.service.ai.HttpReply(429, """{"error":{"message":"Rate limit exceeded","code":429}}""") }.store),
            { true }, { WatchAssistant.Facts() }, weather, store, actions, data, { now })
        assertEquals("The AI isn't working: a/main: OpenRouter 429: Rate limit exceeded", a.answer("hello").text)
        key = ""
        assertTrue(assistant().answer("hello").text!!.startsWith("Choose a model with a key"))
        assertEquals("I didn't hear any words. Try again.", assistant().answer(" ").text)
    }

    @Test fun timersGoToTheWatchAndCanBeCancelled() = runBlocking {
        val a = assistant()
        brain(call("timers_and_reminders", """{"action":"timer","seconds":300}"""), say("Timer set for 5 minutes."))
        val timer = a.answer("Timer for 5 minutes")
        assertEquals("Timer set for 5 minutes.", timer.text)
        assertEquals(listOf("Done: timer for 5 minutes, ringing at 15:45"), toolResults())
        assertArrayEquals(Alexa.timer("heartline-timer-${now.toEpochSecond()}-0", 0, 5, 0), timer.frames.single())
        brain(call("timers_and_reminders", """{"action":"cancel","ids":[1]}"""), say("Cancelled your timer."))
        val cancel = a.answer("Cancel my timer")
        assertTrue(system().contains("id 1: timer ringing at 15:45"))
        assertArrayEquals(Alexa.deleteAlert(Alexa.ALERT_TIMER, "heartline-timer-${now.toEpochSecond()}-0"), cancel.frames.single())
        assertEquals(0, WatchAssistant.parseAlerts(saved[WatchAssistant.ALERTS]).size)
        brain(call("timers_and_reminders", """{"action":"cancel","ids":[9]}"""), say("Nothing to cancel."))
        a.answer("Cancel it")
        assertTrue(toolResults().last().startsWith("Error: none of those ids are set"))
    }

    @Test fun aClaimedActionWithoutItsToolIsAskedAgain() = runBlocking {
        val a = assistant()
        brain(call("timers_and_reminders", """{"action":"reminder","label":"Drink water","in_seconds":120}"""), say("Reminder set for 15:42."))
        a.answer("Remind me to drink water in two minutes")
        // The model says it cancelled without calling the tool; told nothing happened, it calls the tool.
        brain(say("Cancelled."), call("timers_and_reminders", """{"action":"cancel","ids":[1]}"""), say("Cancelled your water reminder."))
        val cancel = a.answer("Cancel my water reminder")
        assertEquals("Cancelled your water reminder.", cancel.text)
        assertTrue(WatchAssistant.parseAlerts(saved[WatchAssistant.ALERTS]).isEmpty())
        assertEquals(3, cancel.trace!!.rounds.size)
        // An answer that only mentions an alarm isn't asked again.
        brain(say("Your alarm is at 7:00."), say("(asked again)"))
        assertEquals("Your alarm is at 7:00.", a.answer("When is my alarm?").text)
    }

    @Test fun alarmsInMinutesRingOnTheNextWholeMinute() = runBlocking {
        now = now.plusSeconds(20) // 15:40:20
        brain(call("alarms", """{"action":"set","in_seconds":60}"""), say("Alarm set."))
        assistant().answer("Set an alarm for one minute from now")
        assertEquals("Done: alarm 1 set for 15:42, once, on (rings 15:42)", toolResults().single())
        assertEquals("set null 15:42 [] true", did.single())
    }

    @Test fun remindersUseTheWatchsReminderSlots() = runBlocking {
        brain(call("timers_and_reminders", """{"action":"reminder","label":"drink water","in_seconds":120}"""), say("I'll remind you to drink water at 15:42."))
        val a = assistant().answer("Remind me in 2 minutes to drink water")
        assertTrue(a.frames.isEmpty()) // the agenda sync writes the slot
        val r = WatchAssistant.voiceReminders(saved[WatchAssistant.ALERTS], now.toEpochSecond()).single()
        assertEquals("drink water", r.title)
        assertEquals(now.plusMinutes(2).toEpochSecond(), r.start)
        assertTrue(WatchAssistant.voiceReminders(saved[WatchAssistant.ALERTS], now.plusMinutes(3).toEpochSecond()).isEmpty())
        brain(call("timers_and_reminders", """{"action":"reminder","time":"18:00"}"""), say("What should I remind you about?"))
        assistant().answer("Remind me at 6")
        assertEquals("Error: a reminder needs a label", toolResults().single())
    }

    @Test fun workoutCaptureStartsAndStopsByVoice() = runBlocking {
        val a = assistant()
        brain(call("recording", """{"action":"start_workout","label":"Gym","minutes":45}"""), say("Started your gym capture."))
        assertEquals("Started your gym capture.", a.answer("Start a gym workout for 45 minutes").text)
        brain(call("recording", """{"action":"start_workout","label":"Gym"}"""), say("One is already running."))
        a.answer("Start a gym workout")
        assertEquals("Error: A workout capture is already running", toolResults().single())
        brain(call("recording", """{"action":"stop_workout"}"""), say("Stopped."))
        a.answer("Stop my workout")
        assertEquals("Done: stopped Gym after 12 minutes; Heartline is working out the sets and reps", toolResults().single())
        brain(call("app", """{"action":"sync_watch"}"""), say("Syncing."))
        a.answer("Sync my watch")
        assertEquals(listOf("start Gym 45", "stop", "sync"), did)
    }

    @Test fun dryRunsChangeNothing() = runBlocking {
        brain(call("timers_and_reminders", """{"action":"timer","seconds":60}"""), call("recording", """{"action":"start_workout","label":"Run"}"""), say("Done."))
        val a = assistant().answer("Timer and a run", dryRun = true)
        assertEquals("Done. [timer for 1 minute, ringing at 15:41; started the Run capture for 1 hour]", a.summary)
        assertNull(saved[WatchAssistant.ALERTS])
        assertTrue(did.isEmpty())
    }

    @Test fun weatherIsARealCard() = runBlocking {
        brain(call("show_on_watch", """{"action":"weather"}"""), say("Here's the weather."))
        val a = assistant().answer("What's the weather like?")
        assertNull(a.text)
        val body = String(a.frames.single(), Charsets.UTF_8)
        listOf("Noida", "Partly cloudy", "/currentWeatherIcon/partly_cloudy.png", "/weatherForecast/rainy.png", "24", "29", "19").forEach { assertTrue(it, body.contains(it)) }
        weatherError = "choose a place in Heartline's weather settings"
        brain(call("show_on_watch", """{"action":"weather"}"""), say("I couldn't get the weather."))
        assertEquals("I couldn't get the weather.", assistant().answer("Weather?").text)
        assertEquals("Error: couldn't get the weather: choose a place in Heartline's weather settings", toolResults().single())
    }

    @Test fun historyCarriesTheReplies() = runBlocking {
        val a = assistant()
        brain(say("Knock knock."))
        a.answer("Tell me a knock knock joke")
        brain(say("Lettuce."))
        a.answer("Who's there?")
        val m = bodies.last().getJSONArray("messages")
        assertEquals("Knock knock.", m.getJSONObject(2).getString("content"))
        assertEquals("Who's there?", m.getJSONObject(3).getString("content"))
    }

    @Test fun longAnswersContinueAsNotifications() {
        val story = (1..120).joinToString(" ") { "Sentence number $it of the story goes here." }
        val (shown, rest) = WatchAssistant.splitReply(story, 700)
        assertTrue(shown!!.length <= 700)
        assertTrue(shown.endsWith(". (full reply in notifications)"))
        assertTrue(rest.all { it.toByteArray().size <= WatchAssistant.NOTIFICATION_TEXT })
        assertEquals(story, (shown.removeSuffix(" (full reply in notifications)") + " " + rest.joinToString(" ")))
        assertEquals("Short." to emptyList<String>(), WatchAssistant.splitReply("Short.", 700))
        assertEquals(null to emptyList<String>(), WatchAssistant.splitReply(null, 700))
        val word = "x".repeat(500) // no spaces at all still splits
        assertEquals(word, WatchAssistant.notificationChunks(word).joinToString(""))
    }

    /** The watch's own ttsTextLimit caps the reply; one under the note's length made a negative cut and threw. */
    @Test fun aTinyReplyLimitCutsInsteadOfThrowing() {
        val text = "The watch may report a reply limit shorter than the note. ".repeat(3).trim()
        for (limit in listOf(1, 10, 29, 40)) for (keep in listOf(false, true)) {
            val (shown, rest) = WatchAssistant.splitReply(text, limit, keepLast = keep)
            assertNotNull(shown)
            assertTrue(rest.isNotEmpty())
        }
    }

    @Test fun textIsCleanedForTheWatch() {
        assertEquals("I don't have a preference - both are good.", WatchAssistant.watchText("I don’t have a preference — both are good."))
        assertEquals("Lettuce in!", WatchAssistant.watchText("Lettuce in! 🤔"))
        assertEquals("Lettuce in! 😄", WatchAssistant.watchText("Lettuce in! 😄"))
        assertEquals("74 bpm at 5:19 PM, 27°C", WatchAssistant.watchText("74 bpm at 5:19 PM, 27°C"))
        assertEquals("\"Hi\"... bold", WatchAssistant.watchText("“Hi”… **bold**"))
        // What the watch draws stays: symbols, other scripts, new lines and the emoji it has.
        assertEquals("✓ 31° → ★ - Rs 500 नमस्ते 你好\n\nNext 👍 ☀", WatchAssistant.watchText("✓ 31° → ★ • ₹500 नमस्ते 你好\n\n\n\nNext 👍🏽 ☀️"))
        assertEquals("Good", WatchAssistant.watchText("Good ❤️ ✔ ⏰ 🔥"))
        assertEquals("😷🙌 ♥ ‰ ① - x", WatchAssistant.watchText("😩😷🙌😸 ♥ ‰ ① ▸ x"))
        assertEquals("Family 👩👧, flag , key 1", WatchAssistant.watchText("Family 👨‍👩‍👧, flag 🇮🇳, key 1️⃣").replace("  ", " "))
    }

    @Test fun markdownBecomesPlainText() {
        val md = "## Today\n**Sleep** was *good*, see [the log](https://x.y/z).\n* one\n- two\n> quoted\n\n| Day | High |\n|---|:---:|\n| Mon | 31° |\n~~old~~ `code`"
        assertEquals("Today\nSleep was good, see the log.\n- one\n- two\nquoted\n\nDay | High\nMon | 31°\nold code", WatchAssistant.watchText(md))
        assertEquals("5 * 3 = 15", WatchAssistant.watchText("5 * 3 = 15"))
    }

    @Test fun longLeftColumnsMoveRight() {
        val short = listOf("1. Everest" to "8,849 m", "Mon" to "31°")
        assertEquals(short, WatchAssistant.fitLeft(short))
        assertEquals(listOf("1." to "Everest - 8,849 m", "3." to "Kangchenjunga - 8,586 m", "" to "Base camp - 5,364 m"),
            WatchAssistant.fitLeft(listOf("1. Everest" to "8,849 m", "3. Kangchenjunga" to "8,586 m", "Base camp" to "5,364 m")))
        assertEquals(listOf("" to "Kangchenjunga"), WatchAssistant.fitLeft(listOf("Kangchenjunga" to "")))
    }

    @Test fun showListSendsATable() = runBlocking {
        brain(call("show_on_watch", """{"action":"table","title":"Forecast","rows":[{"left":"Mon","right":"31° / 22° **Sunny**"},{"left":"","right":""},{"left":"Tue","right":"Rain"}]}"""), say("Here it is."))
        val a = assistant().answer("Forecast as a table")
        assertArrayEquals(Alexa.list("Forecast", "", listOf("Mon" to "31° / 22° Sunny", "Tue" to "Rain")), a.frames.single())
        assertEquals(null, a.text) // the card is the answer
        assertEquals(listOf("Done: showed a list of 2 rows"), toolResults())
        brain(call("show_on_watch", """{"action":"table","rows":[${(1..60).joinToString(",") { """{"left":"$it","right":"${"word ".repeat(30)}"}""" }}]}"""), say("Done."))
        val big = assistant().answer("A long table")
        assertTrue(big.frames.single().size <= WatchAssistant.LIST_BYTES + 7)
        assertTrue(toolResults().single().contains("didn't fit"))
    }

    @Test fun alarmsAreListedSetSwitchedAndDeleted() = runBlocking {
        val a = assistant()
        brain(call("alarms", """{"action":"list"}"""), say("You have two."))
        a.answer("What alarms do I have?")
        assertEquals("Alarms on the watch, by slot:\nalarm 0: 07:00, Mon, on\nalarm 10: made on the watch or by Alexa (time unknown; switch or delete it on the watch: long press in the Alarm app), once, off", toolResults().single())
        brain(call("alarms", """{"action":"set","time":"6:30","days":["weekdays"]}"""), say("Set."))
        a.answer("Alarm at 6:30 on weekdays")
        assertEquals("Done: alarm 1 set for 06:30, weekdays, on", toolResults().single())
        brain(call("alarms", """{"action":"set","slot":0,"on":false}"""), say("Off."))
        a.answer("Turn off my 7 am alarm")
        brain(call("alarms", """{"action":"set","slot":0,"time":"07:15"}"""), say("Moved."))
        a.answer("Move it to 7:15")
        assertEquals("Done: alarm 0 set for 07:15, Mon, on", toolResults().single()) // the days are kept
        brain(call("alarms", """{"action":"delete","slots":[10,4]}"""), say("Deleted."))
        a.answer("Delete the others")
        assertEquals("Done: deleted alarm 10; failed: alarm 4: there is no alarm 4 on the watch", toolResults().single())
        assertEquals(listOf("set null 06:30 [MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY] true", "switch 0 false", "set 0 07:15 [MONDAY] true", "delete 10"), did)
        brain(call("alarms", """{"action":"snooze"}"""), say("?"))
        a.answer("Snooze")
        assertEquals("Error: action for alarms is one of list, set, delete", toolResults().single())
    }

    @Test fun thePhoneNotesAndLongTextsAreControlled() = runBlocking {
        val a = assistant()
        brain(call("phone", """{"action":"pause"}"""), call("phone", """{"action":"ringer_vibrate"}"""), call("phone", """{"action":"set_volume"}"""), say("Done."))
        a.answer("Pause the music and put my phone on vibrate")
        assertEquals(listOf("Done: pause. Now: Spotify playing", "Done: ringer vibrate. Now: ringer vibrate", "Error: set_volume needs percent"), toolResults())
        brain(call("app", """{"action":"add_note","text":"buy milk"}"""), say("Noted."))
        a.answer("Note buy milk")
        val story = "Once upon a time. ".repeat(120)
        brain(call("show_on_watch", """{"action":"notifications","title":"Story","text":"$story"}"""), say("Sent to your watch."))
        val sent = a.answer("Send me a long story")
        assertEquals("Sent to your watch.", sent.text)
        assertEquals(listOf("media pause null", "ringer vibrate null", "note buy milk", "send Story 3"), did)
    }

    @Test fun claimedSendsAndAlarmChangesAreAskedAgain() = runBlocking {
        val a = assistant()
        // 2026-11-09: both replies claimed an action with no tool called.
        brain(say("I've sent a short summary to your watch notifications."), call("show_on_watch", """{"action":"notifications","text":"Summary"}"""), say("Sent."))
        a.answer("Send a test to my watch notifications")
        assertTrue(did.contains("send Heartline 1"))
        brain(say("Your 8:45 AM alarm now repeats every day."), call("alarms", """{"action":"set","slot":0,"days":["daily"]}"""), say("It repeats every day now."))
        assertEquals("It repeats every day now.", a.answer("Make my morning alarm every day").text)
        assertTrue(did.last().startsWith("set 0 07:00 [MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY]"))
    }
}
