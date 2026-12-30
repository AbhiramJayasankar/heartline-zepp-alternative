package dev.heartline.app

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dev.heartline.ble.WatchConnection
import dev.heartline.data.AppSettings
import dev.heartline.data.HeartlineDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * The AI features behind [RealController]: the AI providers, keys and models, the daily insights, and the Alexa
 * assistant's settings, log, alerts, web search and test buttons. [controller] is the controller the health lookups
 * and the assistant read from; [checks] feeds the heart checks into the insights; [action] runs a command on the watch.
 */
internal class AiController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: HeartlineDatabase,
    private val settings: AppSettings,
    private val controller: HeartlineController,
    private val checks: StateFlow<List<CheckUi>>,
    private val action: (suspend (WatchConnection) -> Unit) -> Unit,
) {
    private val alexaLock = kotlinx.coroutines.sync.Mutex()
    val alexaSettings: StateFlow<dev.heartline.service.assistant.AlexaSettings> = db.meta.observe(dev.heartline.service.assistant.AlexaSettings.KEY)
        .map { dev.heartline.service.assistant.AlexaSettings.parse(it) }.kept(scope, dev.heartline.service.assistant.AlexaSettings())
    fun updateAlexaSettings(change: (dev.heartline.service.assistant.AlexaSettings) -> dev.heartline.service.assistant.AlexaSettings) {
        scope.launch {
            alexaLock.withLock {
                val saved = dev.heartline.service.assistant.AlexaSettings.parse(db.meta.get(dev.heartline.service.assistant.AlexaSettings.KEY))
                db.meta.set(dev.heartline.service.assistant.AlexaSettings.KEY, change(saved).clamped().json())
            }
        }
    }
    val alexaTurns: StateFlow<List<dev.heartline.service.assistant.TurnRecord>> = db.meta.observe(dev.heartline.service.assistant.AlexaLog.KEY)
        .map { dev.heartline.service.assistant.AlexaLog.parse(it) }.kept(scope, emptyList())
    fun clearAlexaTurns() { scope.launch { db.meta.set(dev.heartline.service.assistant.AlexaLog.KEY, "[]") } }
    private class InsightsRun(val running: Boolean = false, val error: String? = null, val attempts: List<dev.heartline.service.assistant.InsightAttempt> = emptyList())
    /** The AI providers, models and router every AI feature shares. */
    val ai get() = (context.applicationContext as dev.heartline.HeartlineApp).ai
    private val insightsRun = MutableStateFlow(InsightsRun())
    val insights: StateFlow<InsightsUi> = db.meta.observe(dev.heartline.service.assistant.InsightReport.KEY)
        .map { dev.heartline.service.assistant.InsightReport.parse(it) }
        .combine(insightsRun) { report, r -> InsightsUi(report, r.running, r.error, r.attempts) }
        .kept(scope, InsightsUi())
    val insightsSettings: StateFlow<dev.heartline.service.assistant.InsightsSettings> = db.meta.observe(dev.heartline.service.assistant.InsightsSettings.KEY)
        .map { dev.heartline.service.assistant.InsightsSettings.parse(it) }.kept(scope, dev.heartline.service.assistant.InsightsSettings())
    fun setInsightsSettings(s: dev.heartline.service.assistant.InsightsSettings) { scope.launch { db.meta.set(dev.heartline.service.assistant.InsightsSettings.KEY, s.json()) } }
    private fun masked(s: dev.heartline.service.ai.AiSetup) = s.copy(providers = s.providers.map { p -> p.copy(keys = p.keys.map { "…" + it.takeLast(4) }) })
    val aiSetup: StateFlow<dev.heartline.service.ai.AiSetup> = db.meta.observe(dev.heartline.service.ai.AiSetup.KEY)
        .map { masked(dev.heartline.service.ai.AiSetup.parse(it) ?: ai.setup()) }.kept(scope, dev.heartline.service.ai.AiSetup())
    val aiCatalog: StateFlow<dev.heartline.service.ai.AiCatalog> = db.meta.observe(dev.heartline.service.ai.AiCatalog.KEY)
        .map { dev.heartline.service.ai.AiCatalog.parse(it) }.kept(scope, dev.heartline.service.ai.AiCatalog())
    val aiActivity: StateFlow<List<dev.heartline.service.ai.AiAttempt>> = db.meta.observe(dev.heartline.service.ai.AiAttempt.KEY)
        .map { dev.heartline.service.ai.AiAttempt.parseAll(it) }.kept(scope, emptyList())
    private fun aiProvider(id: String, change: (dev.heartline.service.ai.AiProvider) -> dev.heartline.service.ai.AiProvider) {
        scope.launch { ai.update { s -> s.provider(id)?.let { s.withProvider(change(it)) } ?: s } }
    }
    fun aiAddKey(provider: String, key: String) { key.trim().takeIf { it.isNotEmpty() }?.let { k -> aiProvider(provider) { it.copy(keys = (it.keys + k).distinct()) } } }
    fun aiRemoveKey(provider: String, index: Int) = aiProvider(provider) { it.copy(keys = it.keys.filterIndexed { i, _ -> i != index }) }
    fun aiMoveKey(provider: String, index: Int, up: Boolean) = aiProvider(provider) { p ->
        val j = if (up) index - 1 else index + 1
        if (index !in p.keys.indices || j !in p.keys.indices) p else p.copy(keys = p.keys.toMutableList().also { java.util.Collections.swap(it, index, j) })
    }
    fun aiSaveProvider(id: String?, kind: dev.heartline.service.ai.ProviderKind, name: String, baseUrl: String): String {
        val current = aiSetup.value
        val pid = id ?: generateSequence(0) { it + 1 }.map { n -> name.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "custom" } + if (n == 0) "" else "$n" }
            .first { c -> current.provider(c) == null }
        scope.launch { ai.update { s ->
            val old = s.provider(pid)
            s.withProvider(old?.copy(name = name.trim().ifEmpty { old.name }, baseUrl = if (old.builtIn) old.baseUrl else baseUrl.trim().trimEnd('/').ifEmpty { old.baseUrl })
                ?: dev.heartline.service.ai.AiProvider(pid, kind, name.trim().ifEmpty { pid }, baseUrl.trim().trimEnd('/').ifEmpty { dev.heartline.service.ai.AiProvider.defaultUrl(kind) }))
        } }
        return pid
    }
    fun aiDeleteProvider(id: String) { scope.launch { ai.update { s ->
        if (s.provider(id)?.builtIn != false) s
        else s.copy(providers = s.providers.filter { it.id != id }, picked = s.picked.filter { it.provider != id },
            sections = s.sections.mapValues { (_, v) -> v.copy(main = v.main?.takeIf { it.provider != id }, fallback1 = v.fallback1?.takeIf { it.provider != id },
                fallback2 = v.fallback2?.takeIf { it.provider != id }) })
    } } }
    fun aiSetPicked(ref: dev.heartline.service.ai.ModelRef, on: Boolean) { scope.launch { ai.update { s -> s.copy(picked = if (on) (s.picked + ref).distinct() else s.picked - ref) } } }
    fun aiSetSection(section: dev.heartline.service.ai.AiSection, setup: dev.heartline.service.ai.SectionSetup) {
        scope.launch { ai.update { it.withSection(section, setup.copy(policy = setup.policy.clamped())) } }
    }
    suspend fun aiRefreshModels(provider: String?) = withContext(Dispatchers.IO) { ai.refreshCatalog(provider) }
    suspend fun aiTestKeys(provider: String) = withContext(Dispatchers.IO) { ai.testKeys(provider) }
    suspend fun aiTrySection(section: dev.heartline.service.ai.AiSection): String = withContext(Dispatchers.IO) {
        if (section == dev.heartline.service.ai.AiSection.VOICE) return@withContext testSpeech().substringBefore('\n')
        val t0 = System.currentTimeMillis()
        fun failures(list: List<dev.heartline.service.ai.AiAttempt>) = list.filter { !it.ok }.joinToString("\n") { a ->
            "• ${a.model}" + (if (a.keyIndex >= 0) ", key ${a.keyIndex + 1}" else "") + ": " + (a.kind?.let { "${it.label}, " } ?: "") + (a.error ?: a.note ?: "") }
        try {
            val out = ai.router.run(section) { t ->
                ai.api.chat(t.provider, t.key, t.model, dev.heartline.service.ai.ChatRequest("You are being tested. Reply with only the word OK.",
                    listOf(dev.heartline.service.ai.ChatMsg.User("Test")), temperature = 0.0, maxTokens = 400), t.timeoutMs).text
                    ?: throw dev.heartline.service.ai.badAnswer("${t.model} gave no answer")
            }
            val t = out.target
            "\"${out.value.trim().take(60)}\" from ${t.provider.name}: ${t.model} (" + listOf("main model", "fallback 1", "fallback 2")[t.level] +
                ", key ${t.keyIndex + 1}) in ${"%.1f".format((System.currentTimeMillis() - t0) / 1000.0)} s." +
                failures(out.attempts).takeIf { it.isNotEmpty() }?.let { "\nOn the way:\n$it" }.orEmpty()
        } catch (e: dev.heartline.service.ai.AiFailed) { "No model answered.\n" + failures(e.attempts) }
    }

    /** Heart checks for the insights, newest first (they aren't among the Alexa tools). */
    private fun checksSummary(): String = checks.value.filter { !it.friend }.take(8).takeIf { it.isNotEmpty() }?.joinToString("\n", "## heart checks (HRV from a 1 to 5 minute rest recording, newest first)\n") { c ->
        val t = java.time.Instant.ofEpochSecond(c.start).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM HH:mm", java.util.Locale.ENGLISH))
        "$t: HRV (RMSSD) ${c.rmssd?.let { "%.0f ms".format(it) } ?: "not measured"}, heart rate ${c.hr?.let { "%.0f bpm".format(it) } ?: "-"}, rhythm ${c.rhythm.name.lowercase().replace('_', ' ')}"
    }.orEmpty()

    fun refreshInsights(model: dev.heartline.service.ai.ModelRef?) = runInsights(auto = false, model)
    private fun insightsWriter() = dev.heartline.service.assistant.HealthInsights(dev.heartline.service.assistant.HealthTools(controller), ai, extra = { checksSummary() })
    suspend fun insightsPreview() = insightsWriter().preview()
    private fun runInsights(auto: Boolean, model: dev.heartline.service.ai.ModelRef? = null) {
        if (insightsRun.value.running) return
        insightsRun.value = InsightsRun(running = true)
        scope.launch {
            val failure = try {
                db.meta.set(dev.heartline.service.assistant.InsightReport.KEY, insightsWriter().generate(auto, model).json()); null
            } catch (e: dev.heartline.service.assistant.InsightsFailed) { e
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                dev.heartline.service.assistant.InsightsFailed(listOf(dev.heartline.service.assistant.InsightAttempt("heartline", "-", 0, "timed out")))
            } catch (e: Exception) { dev.heartline.service.assistant.InsightsFailed(listOf(dev.heartline.service.assistant.InsightAttempt("heartline", "-", 0, e.message ?: e.toString()))) }
            insightsRun.value = InsightsRun(false, failure?.message, failure?.attempts ?: emptyList())
            if (auto) autoInsights.lastTry = System.currentTimeMillis()
            if (failure != null) db.events.add("warn", "AI insights failed: ${failure.message}") else db.events.add("info", "AI insights written" + if (auto) " (daily)" else "")
        }
    }

    /**
     * Daily insights: from the set hour, if today's haven't been written, try; if every model fails (Gemini's free
     * tier is often busy), try again every 30 minutes, up to 10 times a day.
     */
    private object autoInsights { var lastTry = 0L; var day = 0L; var tries = 0 }
    private val autoInsightsJob = scope.launch {
        while (true) {
            delay(5 * 60_000L)
            runCatching {
                val s = insightsSettings.value
                if (!s.auto || insightsRun.value.running) return@runCatching
                val now = java.time.ZonedDateTime.now()
                val today = now.toLocalDate().toEpochDay()
                if (autoInsights.day != today) { autoInsights.day = today; autoInsights.tries = 0 }
                val due = now.toLocalDate().atTime(s.autoHour, 0).atZone(now.zone).toEpochSecond()
                val last = insights.value.report?.at ?: 0L
                if (now.toEpochSecond() < due || last >= due || autoInsights.tries >= 10) return@runCatching
                if (System.currentTimeMillis() - autoInsights.lastTry < 30 * 60_000L) return@runCatching
                autoInsights.tries++; autoInsights.lastTry = System.currentTimeMillis()
                runInsights(auto = true)
            }
        }
    }
    val alexaTools: List<AlexaToolUi> by lazy {
        testAssistant.allTools.map { t ->
            val group = when {
                t.name == "web_search" -> "Web"
                t.name == "get_info" -> "Lookups"
                t.name == "phone" -> "Phone"
                t.name == dev.heartline.service.assistant.WatchAssistant.ASK_CLAUDE -> "Claude"
                else -> "Watch and Heartline actions"
            }
            AlexaToolUi(t.name, group, t.description, t.parameters.toString(2))
        }
    }
    suspend fun alexaPromptPreview(template: String): String = testAssistant.promptPreview(template)
    val alexaAlerts: StateFlow<List<AlexaAlertUi>> = db.meta.observe(dev.heartline.service.assistant.WatchAssistant.ALERTS)
        .map { json ->
            val now = java.time.ZonedDateTime.now()
            dev.heartline.service.assistant.WatchAssistant.parseAlerts(json).filter { it.at > now.toEpochSecond() }.sortedBy { it.at }.map { a ->
                AlexaAlertUi(a.id, when (a.kind) { dev.heartline.protocol.Alexa.ALERT_TIMER -> "Timer"; dev.heartline.protocol.Alexa.ALERT_ALARM -> "Alarm"; else -> "Reminder" },
                    a.describe(now), a.at)
            }
        }.kept(scope, emptyList())
    fun cancelAlexaAlert(id: Int) {
        scope.launch {
            val all = dev.heartline.service.assistant.WatchAssistant.parseAlerts(db.meta.get(dev.heartline.service.assistant.WatchAssistant.ALERTS))
            val a = all.firstOrNull { it.id == id } ?: return@launch
            db.meta.set(dev.heartline.service.assistant.WatchAssistant.ALERTS, org.json.JSONArray().apply { (all - a).forEach { put(it.json()) } }.toString())
            // Reminders live in the watch's reminder slots, which the agenda sync rewrites; alarms and timers are deleted on the watch.
            // The watch ignores deletes outside an Alexa conversation, so it's also queued for the next one.
            if (a.kind != dev.heartline.protocol.Alexa.ALERT_REMINDER) {
                dev.heartline.service.assistant.AlexaDeletes.queue(File(context.filesDir, "alexa"), a.kind, a.token)
                action { it.send2021(dev.heartline.protocol.Endpoint2021.ALEXA, dev.heartline.protocol.Alexa.deleteAlert(a.kind, a.token)) }
            }
        }
    }
    fun alexaRecording(name: String): Uri? {
        val wav = File(File(context.filesDir, "alexa"), "$name.wav")
        return if (wav.isFile) FileProvider.getUriForFile(context, "${context.packageName}.recordings", wav) else null
    }
    val webSearch: StateFlow<WebSearchUi> = db.meta.observe(dev.heartline.service.assistant.WebSearchConfig.KEY)
        .map { dev.heartline.service.assistant.WebSearchConfig.parse(it).let { c ->
            WebSearchUi(c.tavilyKey.takeIf { k -> k.isNotBlank() }?.takeLast(4), c.exaKey.takeIf { k -> k.isNotBlank() }?.takeLast(4)) } }
        .kept(scope, WebSearchUi())
    fun setWebSearchKey(service: String, key: String) {
        scope.launch {
            val saved = dev.heartline.service.assistant.WebSearchConfig.parse(db.meta.get(dev.heartline.service.assistant.WebSearchConfig.KEY))
            val next = if (service == "exa") saved.copy(exaKey = key.trim()) else saved.copy(tavilyKey = key.trim())
            db.meta.set(dev.heartline.service.assistant.WebSearchConfig.KEY, next.json())
        }
    }
    private val claudeDesk get() = (context.applicationContext as dev.heartline.HeartlineApp).claude
    val claude: StateFlow<ClaudeUi> = db.meta.observe(dev.heartline.service.assistant.ClaudeDesk.ASKS)
        .map { dev.heartline.service.assistant.ClaudeAsk.parseAll(it) }
        .combine(claudeDesk.changes.map { claudeDesk.link()?.key?.takeLast(4) }) { asks, end -> ClaudeUi(end, asks) }
        .kept(scope, ClaudeUi())
    suspend fun saveClaude(address: String, key: String): String? = claudeDesk.connect(address, key)
    fun removeClaude() { scope.launch { claudeDesk.disconnect() } }
    fun clearClaudeAsks() { scope.launch { claudeDesk.clearAsks() } }
    /** The same assistant the watch uses; the test buttons run it as a dry run. */
    private val testAssistant by lazy { dev.heartline.service.assistant.watchAssistant(context, db, settings, controller) }
    /** The last Alexa recording through Gemini and then the answers model, without sending anything to the watch. */
    private suspend fun testSpeech(): String = withContext(Dispatchers.IO) {
        val wav = java.io.File(context.filesDir, "alexa").listFiles { f -> f.name.endsWith("-16k.wav") }?.maxByOrNull { it.lastModified() }
            ?: return@withContext "No Alexa recording yet: ask the watch something first."
        val d = wav.readBytes()
        val pcm = ShortArray((d.size - 44) / 2) { i -> ((d[44 + 2 * i].toInt() and 255) or (d[45 + 2 * i].toInt() shl 8)).toShort() }
        val started = System.nanoTime()
        val heard = try { dev.heartline.service.assistant.VoiceToText(ai).transcribe(pcm, alexaSettings.value) } catch (e: Exception) { dev.heartline.ble.rethrowIfCancelled(e);
            return@withContext "Voice to text failed after ${"%.1f".format((System.nanoTime() - started) / 1e9)} s: ${e.message}"
        }
        "${heard.engine} heard \"${heard.text}\" (${"%.1f".format(pcm.size / 16_000.0)} s of audio, ${"%.1f".format((System.nanoTime() - started) / 1e9)} s).\n" + testAssistantAi(heard.text)
    }
    suspend fun testAssistantAi(question: String): String {
        val started = System.nanoTime()
        val answer = testAssistant.answer(question, dryRun = true)
        val ms = (System.nanoTime() - started) / 1_000_000
        runCatching {
            val a = answer.trace
            val record = dev.heartline.service.assistant.TurnRecord(System.currentTimeMillis(), "Tried in the app (nothing sent to the watch)", question, null, null,
                a?.prompt.orEmpty(), a?.memory ?: 0, a?.rounds?.toList().orEmpty(), answer.text ?: answer.summary,
                if (answer.text != null) "Would show a reply" else "Would show a card", answer.error, ms, null)
            db.meta.set(dev.heartline.service.assistant.AlexaLog.KEY, dev.heartline.service.assistant.AlexaLog.added(db.meta.get(dev.heartline.service.assistant.AlexaLog.KEY), record, alexaSettings.value.keepTurns))
        }
        return "The watch would show: ${answer.summary}\n${testAssistant.lastModel ?: "OpenRouter"} took ${"%.1f".format(ms / 1000.0)} s."
    }
}
