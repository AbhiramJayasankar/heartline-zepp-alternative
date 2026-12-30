package dev.heartline.ui.screens.ai

import dev.heartline.ui.screens.Code
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.NavGroup
import dev.heartline.ui.screens.NavRow
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.dateTimeOf
import dev.heartline.ui.screens.section
import dev.heartline.ui.screens.watch.ToggleRow
import dev.heartline.ui.screens.watch.WebSearchSection
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.service.assistant.AlexaSettings
import dev.heartline.service.assistant.AssistantAi
import dev.heartline.service.assistant.ClaudeAsk
import dev.heartline.service.assistant.ClaudeDesk
import dev.heartline.service.assistant.TurnRecord
import dev.heartline.service.assistant.WatchAssistant
import dev.heartline.service.ai.AiSection
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.components.ButtonStyle
import dev.heartline.ui.components.MutedText
import dev.heartline.ui.components.PillButton
import dev.heartline.ui.components.SectionTitle
import dev.heartline.ui.components.Segmented
import dev.heartline.ui.components.switchColors
import dev.heartline.ui.theme.HL
import java.util.Locale
import kotlinx.coroutines.launch

/** The Alexa pages a [Route.AlexaPage] can open. */
object AlexaPages {
    const val LOG = "log"; const val VOICE = "voice"; const val BRAIN = "brain"; const val PROMPT = "prompt"
    const val TOOLS = "tools"; const val WEB = "web"; const val WATCH = "watch"; const val ALERTS = "alerts"
    const val CLAUDE = "claude"
}

private fun secs(ms: Long) = String.format(Locale.ROOT, "%.1f s", ms / 1000.0)

// ---------------- The hub ----------------

@Composable
fun AlexaScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    val turns by controller.alexaTurns.collectAsStateWithLifecycle()
    val aiSetup by controller.aiSetup.collectAsStateWithLifecycle()
    val cat by controller.aiCatalog.collectAsStateWithLifecycle()
    val web by controller.webSearch.collectAsStateWithLifecycle()
    val alerts by controller.alexaAlerts.collectAsStateWithLifecycle()
    val claude by controller.claude.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    Screen("Alexa", onBack = { nav.pop() },
        subtitle = "Press the watch's Alexa button and speak. One model writes down what you said, another answers using Heartline's tools, and the answer shows on the watch.") {
        val missing = listOfNotNull("voice to text".takeIf { !aiSetup.ready(AiSection.VOICE) },
            "the watch assistant".takeIf { !aiSetup.ready(AiSection.ASSISTANT) })
        if (missing.isNotEmpty()) {
            Text("Alexa can't answer until ${missing.joinToString(" and ")} ${if (missing.size > 1) "have" else "has"} a model with a key (AI models).", style = HL.type.bodyStrong, color = c.warn)
            Gap(12)
        }
        SectionTitle("Last question")
        Gap(6)
        turns.firstOrNull()?.let { NavGroup { TurnRow(it) { nav.push(Route.AlexaTurn(it.at)) } } } ?: MutedText("Nothing asked yet. Questions and everything done to answer them show up here.")
        Gap(20)
        SectionTitle("Set up")
        NavGroup {
            fun chain(sec: AiSection) = aiSetup.section(sec).chain.map { r -> cat.of(r)?.name ?: r.model.substringAfterLast('/') }
                .let { l -> if (l.isEmpty()) "No model chosen" else l.first() + if (l.size > 1) ", then ${l.size - 1} fallback${if (l.size > 2) "s" else ""}" else "" }
            NavRow("Voice", chain(AiSection.VOICE) + "; languages and words to expect") { nav.push(Route.AlexaPage(AlexaPages.VOICE)) }
            NavRow("Brain", chain(AiSection.ASSISTANT) + "; reasoning, length and memory") { nav.push(Route.AlexaPage(AlexaPages.BRAIN)) }
            NavRow("Web search", listOfNotNull("Tavily".takeIf { web.tavilyEnd != null }, "Exa".takeIf { web.exaEnd != null }).joinToString(" and ").ifEmpty { "Off: no key" }) { nav.push(Route.AlexaPage(AlexaPages.WEB)) }
            NavRow("Ask Claude", if (claude.keyEnd == null) "Off: no address and key" else "Starts your scheduled task in the cloud") { nav.push(Route.AlexaPage(AlexaPages.CLAUDE)) }
        }
        Gap(20)
        SectionTitle("How it answers")
        NavGroup {
            NavRow("Instructions", if (s.prompt.isBlank()) "Heartline's own" else "Your own, ${s.prompt.length} characters") { nav.push(Route.AlexaPage(AlexaPages.PROMPT)) }
            val toolCount = controller.alexaTools.size
            NavRow("Tools", "${controller.alexaTools.count { s.enabled(it.name) }} of $toolCount on") { nav.push(Route.AlexaPage(AlexaPages.TOOLS)) }
            NavRow("On the watch", "Replies up to ${"%,d".format(s.replyBytes)} bytes, then up to ${s.maxNotifications} notifications") { nav.push(Route.AlexaPage(AlexaPages.WATCH)) }
        }
        Gap(20)
        SectionTitle("What it did")
        NavGroup {
            NavRow("Conversation log", if (turns.isEmpty()) "Empty" else "${turns.size} question" + (if (turns.size > 1) "s" else "") + ", with every step") { nav.push(Route.AlexaPage(AlexaPages.LOG)) }
            NavRow("Set by voice", if (alerts.isEmpty()) "No alarms, timers or reminders" else "${alerts.size} still to come") { nav.push(Route.AlexaPage(AlexaPages.ALERTS)) }
        }
        Gap(20)
        SectionTitle("Try a question")
        Gap(6)
        OutlinedTextField(question, { question = it }, label = { Text("Question") }, modifier = Modifier.fillMaxWidth())
        Gap(8)
        PillButton(if (asking) "Asking…" else "Ask", {
            asking = true; result = null
            scope.launch { result = controller.testAssistantAi(question.trim()); asking = false }
        }, enabled = !asking && question.isNotBlank())
        result?.let { Gap(10); Text(it, style = HL.type.small, color = c.ink) }
        Gap(6)
        MutedText("Ask works out what the watch would do without sending anything to it, and adds the question to the conversation log.")
        Gap(20)
        SectionTitle("What leaves the phone")
        Gap(6)
        MutedText("Gemini gets the recording of each question. OpenRouter gets the words heard, the instructions (with the time, your latest heart rate and steps, a short summary of today and what's set by voice), " +
            "the earlier questions in the conversation and what each tool returns. Web searches go to Tavily or Exa. When you ask for Claude by name, Claude gets your words. Keys stay on the phone and are never logged.")
    }
}

/** One question in a list: what was heard, the start of the answer, and how it went. */
@Composable
private fun TurnRow(t: TurnRecord, onClick: () -> Unit) {
    val c = HL.colors
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Text(dateTimeOf(t.at / 1000) + if (t.source != "Watch") ", ${t.source.lowercase()}" else "", style = HL.type.label, color = c.inkSoft)
        Text(t.heard?.let { "“$it”" } ?: "Nothing heard", style = HL.type.bodyStrong, color = c.ink)
        t.reply?.let { Text(it.take(160) + if (it.length > 160) "…" else "", style = HL.type.small, color = c.ink) }
        val tools = t.rounds.flatMap { r -> r.calls.map { it.name } }.distinct()
        MutedText(listOfNotNull(secs(t.totalMs), "${t.rounds.size} request" + if (t.rounds.size != 1) "s" else "",
            tools.takeIf { it.isNotEmpty() }?.joinToString(", ")).joinToString(", "))
        t.error?.let { Text(it, style = HL.type.small, color = c.warn) }
    }
    HorizontalDivider(color = c.line)
}

// ---------------- Sub-pages ----------------

@Composable
fun AlexaPageScreen(controller: HeartlineController, page: String, nav: Navigator) {
    when (page) {
        AlexaPages.LOG -> LogPage(controller, nav)
        AlexaPages.VOICE -> VoicePage(controller, nav)
        AlexaPages.BRAIN -> BrainPage(controller, nav)
        AlexaPages.PROMPT -> PromptPage(controller, nav)
        AlexaPages.TOOLS -> ToolsPage(controller, nav)
        AlexaPages.WEB -> WebPage(controller, nav)
        AlexaPages.WATCH -> WatchPage(controller, nav)
        AlexaPages.ALERTS -> AlertsPage(controller, nav)
        AlexaPages.CLAUDE -> ClaudePage(controller, nav)
    }
}

@Composable
private fun LogPage(controller: HeartlineController, nav: Navigator) {
    val turns by controller.alexaTurns.collectAsStateWithLifecycle()
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    Screen("Conversation log", onBack = { nav.pop() }, subtitle = "The last ${s.keepTurns} questions, newest first. Open one to see every request, tool call and result.") {
        if (turns.isEmpty()) MutedText("Nothing asked yet.")
        turns.forEach { t -> TurnRow(t) { nav.push(Route.AlexaTurn(t.at)) } }
        if (turns.isNotEmpty()) {
            Gap(16)
            PillButton(if (confirm) "Tap again to clear the log" else "Clear the log", {
                if (confirm) { controller.clearAlexaTurns(); confirm = false } else confirm = true
            }, style = ButtonStyle.QUIET)
            Gap(6)
            MutedText("Clearing removes the log only; recordings are kept until newer questions replace them.")
        }
    }
}

@Composable
fun AlexaTurnScreen(controller: HeartlineController, at: Long, nav: Navigator) {
    val c = HL.colors
    val turns by controller.alexaTurns.collectAsStateWithLifecycle()
    val t = turns.firstOrNull { it.at == at }
    Screen("Question", onBack = { nav.pop() }, subtitle = t?.let { dateTimeOf(it.at / 1000) + ", " + it.source.lowercase() }) {
        if (t == null) { MutedText("This question is no longer in the log."); return@Screen }
        SectionTitle(if (t.audioS == null) "Asked" else "Heard")
        Gap(6)
        Text(t.heard?.let { "“$it”" } ?: "Nothing heard", style = HL.type.body, color = c.ink)
        MutedText(listOfNotNull(t.audioS?.let { String.format(Locale.ROOT, "%.1f s of audio", it) }, t.speechMs?.let { "Gemini took ${secs(it)}" }).joinToString(", ").ifEmpty { "Typed in the app" })
        t.recording?.let { name -> controller.alexaRecording(name)?.let { Gap(8); PlayButton(it) } }
        Gap(20)
        SectionTitle("Answer")
        Gap(6)
        t.reply?.let { SelectionContainer { Text(it, style = HL.type.body, color = c.ink) } }
        MutedText("${t.delivery}. ${secs(t.totalMs)} in all" + if (t.source == "Watch") " from the end of speech." else ".")
        t.error?.let { Gap(4); Text("What went wrong: $it", style = HL.type.small, color = c.warn) }
        Gap(20)
        SectionTitle("Steps")
        Gap(6)
        if (t.rounds.isEmpty()) MutedText("No request reached OpenRouter.")
        t.rounds.forEachIndexed { i, r ->
            Text("Request ${i + 1}: ${r.model}", style = HL.type.bodyStrong, color = c.ink)
            MutedText(listOfNotNull(secs(r.ms), "key ${r.key}", "reasoning ${r.reasoning}",
                r.tokensIn?.let { "$it tokens in" }, r.tokensOut?.let { "$it out" }).joinToString(", "))
            r.calls.forEach { call ->
                Gap(8)
                Text("Called ${call.name} (${secs(call.ms)})", style = HL.type.label, color = c.ink)
                Expandable("Arguments") { Code(call.args) }
                Expandable("What Heartline returned") { Code(call.result) }
            }
            r.text?.let { if (r.calls.isNotEmpty()) { Gap(6); MutedText("Also said: $it") } }
            Gap(12); HorizontalDivider(color = c.line); Gap(12)
        }
        SectionTitle("Instructions sent")
        Gap(6)
        MutedText(if (t.memory == 0) "No earlier questions were sent along." else "${t.memory} earlier question" + (if (t.memory > 1) "s and answers were" else " and answer was") + " sent along.")
        if (t.prompt.isNotBlank()) Expandable("Show the instructions") { Code(t.prompt) }
    }
}

@Composable
private fun PlayButton(uri: Uri) {
    val ctx = LocalContext.current
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(uri) { onDispose { player?.release() } }
    PillButton(if (player != null) "Stop" else "Play the recording", {
        if (player != null) { player?.release(); player = null }
        else player = MediaPlayer.create(ctx, uri)?.apply { setOnCompletionListener { it.release(); player = null }; start() }
    }, style = ButtonStyle.QUIET)
}

@Composable
private fun VoicePage(controller: HeartlineController, nav: Navigator) {
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    Screen("Voice", onBack = { nav.pop() }, subtitle = "A model turns each question's recording into words. Only the final words are used.") {
        AiChainCard(controller, AiSection.VOICE, nav)
        Gap(24)
        SectionTitle("Recognition")
        Gap(6)
        ListSetting("Languages", "Language codes Gemini listens for, one per line, such as en-IN.", s.languages) { v -> controller.updateAlexaSettings { it.copy(languages = v) } }
        ListSetting("Words to expect", "Names and terms Gemini should recognise, one per line.", s.vocabulary) { v -> controller.updateAlexaSettings { it.copy(vocabulary = v) } }
        MutedText("The time limit and retries are under AI models, Voice to text.")
    }
}

@Composable
private fun BrainPage(controller: HeartlineController, nav: Navigator) {
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    Screen("Brain", onBack = { nav.pop() }, subtitle = "The model reads the instructions and your question, calls tools as it needs, and writes the answer.") {
        AiChainCard(controller, AiSection.ASSISTANT, nav)
        Gap(24)
        SectionTitle("How it answers")
        Gap(6)
        Text("Reasoning", style = HL.type.bodyStrong, color = HL.colors.ink)
        MutedText("Auto asks for none and allows a little when a model insists. Thinking takes longer; the watch waits about 40 s.")
        Gap(8)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Segmented(AlexaSettings.REASONING.map { it to it.replaceFirstChar { c -> c.uppercase() } }, s.reasoning, { v -> controller.updateAlexaSettings { it.copy(reasoning = v) } })
        }
        Gap(12)
        DecimalSetting("Temperature", "0 is the most predictable, 2 the most varied (0 to 2).", s.temperature, 0.0..2.0) { v -> controller.updateAlexaSettings { it.copy(temperature = v) } }
        NumberSetting("Longest reply in tokens", "Without reasoning (200 to 64,000). A 1,000-word story is about 1,400. A model that refuses this many is asked again with 8,192.", s.maxTokens, 200..64_000) { v ->
            controller.updateAlexaSettings { it.copy(maxTokens = v) } }
        NumberSetting("Longest reply with reasoning", "Tokens, thinking included (500 to 64,000).", s.reasoningMaxTokens, 500..64_000) { v ->
            controller.updateAlexaSettings { it.copy(reasoningMaxTokens = v) } }
        NumberSetting("Requests per question", "Each round of tool calls is one request (1 to 40). A simple question takes one or two; research takes more.", s.maxRounds, 1..40) { v -> controller.updateAlexaSettings { it.copy(maxRounds = v) } }
        NumberSetting("Time limit", "Seconds for the whole answer (15 to 1,800). After the watch stops waiting, it comes as notifications. Each request's own limit is under AI models.", s.answerTimeoutS, 15..1800) { v ->
            controller.updateAlexaSettings { it.copy(answerTimeoutS = v) } }
        NumberSetting("Longest answer kept", "Characters (500 to 200,000); longer answers are cut. A 5,000-word story is about 30,000.", s.maxAnswerChars, 500..200_000) { v ->
            controller.updateAlexaSettings { it.copy(maxAnswerChars = v) } }
        Gap(16)
        SectionTitle("Memory")
        Gap(6)
        NumberSetting("Earlier questions sent along", "So follow-ups make sense (0 to 20; 0 forgets each question).", s.memoryTurns, 0..20) { v ->
            controller.updateAlexaSettings { it.copy(memoryTurns = v) } }
        NumberSetting("New conversation after", "Minutes without a question (0 to 120).", s.memoryMinutes, 0..120) { v ->
            controller.updateAlexaSettings { it.copy(memoryMinutes = v) } }
    }
}

@Composable
private fun PromptPage(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var text by remember(s.prompt) { mutableStateOf(s.promptTemplate) }
    var preview by remember { mutableStateOf<String?>(null) }
    val changed = text != s.promptTemplate
    Screen("Instructions", onBack = { nav.pop() }, subtitle = "What the model is told before every question. Placeholders in braces are filled in each time.") {
        MutedText(if (s.prompt.isBlank()) "Using Heartline's instructions." else "Using your own instructions.")
        Gap(8)
        OutlinedTextField(text, { text = it; preview = null }, textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, color = c.ink),
            modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp))
        Gap(10)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton("Save", { controller.updateAlexaSettings { it.copy(prompt = if (text.trim() == AssistantAi.DEFAULT_PROMPT.trim()) "" else text) } }, enabled = changed)
            Spacer(Modifier.width(10.dp))
            PillButton("Use Heartline's", { text = AssistantAi.DEFAULT_PROMPT; controller.updateAlexaSettings { it.copy(prompt = "") } },
                style = ButtonStyle.QUIET, enabled = s.prompt.isNotBlank() || changed)
        }
        Gap(10)
        PillButton("Show what the model gets now", { scope.launch { preview = controller.alexaPromptPreview(text) } }, style = ButtonStyle.QUIET)
        preview?.let { Gap(8); Code(it) }
        Gap(20)
        SectionTitle("Placeholders")
        Gap(6)
        AssistantAi.PLACEHOLDERS.forEach { (k, v) ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Text(k, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = c.ink), modifier = Modifier.width(130.dp))
                Text(v, style = HL.type.small, color = c.inkSoft)
            }
        }
        Gap(12)
        MutedText("The tools' own descriptions are sent separately; change them on the Tools page.")
    }
}

@Composable
private fun ToolsPage(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val claude by controller.claude.collectAsStateWithLifecycle()
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    Screen("Tools", onBack = { nav.pop() }, subtitle = "What the model can look up and do. A tool that's off isn't offered to it. Tap one to change how it's described.") {
        controller.alexaTools.groupBy { it.group }.forEach { (group, tools) ->
            Gap(12); SectionTitle(group); Gap(4)
            tools.forEach { t ->
                Row(Modifier.fillMaxWidth().clickable { nav.push(Route.AlexaTool(t.name)) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = if (s.enabled(t.name)) c.ink else c.inkSoft))
                        Text((s.toolDescriptions[t.name] ?: t.description), style = HL.type.small, color = c.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (s.toolDescriptions.containsKey(t.name)) Text("Your description", style = HL.type.label, color = c.pulse)
                        if (t.name == WatchAssistant.ASK_CLAUDE && claude.keyEnd == null) Text("Not offered until Ask Claude is set up", style = HL.type.label, color = c.warn)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(s.enabled(t.name), { on -> controller.updateAlexaSettings { it.copy(disabledTools = if (on) it.disabledTools - t.name else it.disabledTools + t.name) } },
                        modifier = Modifier.semantics { contentDescription = "Let Alexa use ${t.name}" },
                        colors = switchColors())
                }
                HorizontalDivider(color = c.line)
            }
        }
    }
}

@Composable
fun AlexaToolScreen(controller: HeartlineController, name: String, nav: Navigator) {
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    val t = controller.alexaTools.firstOrNull { it.name == name }
    Screen(name, onBack = { nav.pop() }, subtitle = t?.group) {
        if (t == null) { MutedText("No such tool."); return@Screen }
        ToggleRow("Offered to the model", if (s.enabled(name)) "The model can call it." else "Off: the model isn't told about it.", s.enabled(name)) { on ->
            controller.updateAlexaSettings { it.copy(disabledTools = if (on) it.disabledTools - name else it.disabledTools + name) }
        }
        Gap(16)
        var text by remember(s.toolDescriptions[name]) { mutableStateOf(s.toolDescriptions[name] ?: t.description) }
        Text("Description", style = HL.type.bodyStrong, color = HL.colors.ink)
        MutedText("The model decides when to call the tool from this.")
        Gap(8)
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth())
        Gap(10)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton("Save", { controller.updateAlexaSettings {
                it.copy(toolDescriptions = if (text.trim() == t.description || text.isBlank()) it.toolDescriptions - name else it.toolDescriptions + (name to text.trim()))
            } }, enabled = text.trim() != (s.toolDescriptions[name] ?: t.description))
            if (s.toolDescriptions.containsKey(name)) {
                Spacer(Modifier.width(10.dp))
                PillButton("Use Heartline's", { text = t.description; controller.updateAlexaSettings { it.copy(toolDescriptions = it.toolDescriptions - name) } }, style = ButtonStyle.QUIET)
            }
        }
        Gap(20)
        SectionTitle("What it takes")
        Gap(6)
        MutedText("The arguments the model fills in, as JSON Schema.")
        Gap(6)
        Code(t.parameters)
    }
}

@Composable
private fun WebPage(controller: HeartlineController, nav: Navigator) {
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    Screen("Web search", onBack = { nav.pop() }, subtitle = "The web_search tool, for news, scores, prices and anything recent.") {
        WebSearchSection(controller)
        Gap(20)
        NumberSetting("Pages per search", "How many results the model reads (1 to 10). Exa charges more for more.", s.webResults, 1..10) { v ->
            controller.updateAlexaSettings { it.copy(webResults = v) } }
    }
}

@Composable
private fun WatchPage(controller: HeartlineController, nav: Navigator) {
    val s by controller.alexaSettings.collectAsStateWithLifecycle()
    Screen("On the watch", onBack = { nav.pop() }, subtitle = "How answers reach the watch. Measured on the GTR 2e: a reply shows about 2,045 bytes, and a notification takes 1,024 bytes (1,025 restarts the watch).") {
        NumberSetting("Reply length", "Bytes on the reply screen (100 to 2,000); the rest goes out as notifications of up to 960 bytes.", s.replyBytes, 100..2000) { v ->
            controller.updateAlexaSettings { it.copy(replyBytes = v) } }
        NumberSetting("Most notifications", "Per answer (0 to 150), about 150 words each; a longer answer ends \"(cut short)\".", s.maxNotifications, 0..150) { v ->
            controller.updateAlexaSettings { it.copy(maxNotifications = v) } }
        NumberSetting("Wait before \"Still thinking\"", "Seconds after you stop talking (5 to 28). The watch gives up about 30 s after, so a slower answer comes as notifications.", s.watchWaitS, 5..28) { v ->
            controller.updateAlexaSettings { it.copy(watchWaitS = v) } }
        ToggleRow("Listen again for a reply", "When the answer needs your reply, the watch opens the mic again.", s.listenAgain) { v ->
            controller.updateAlexaSettings { it.copy(listenAgain = v) } }
        NumberSetting("Questions kept", "Recordings and log entries (1 to 200).", s.keepTurns, 1..200) { v -> controller.updateAlexaSettings { it.copy(keepTurns = v) } }
    }
}

@Composable
private fun AlertsPage(controller: HeartlineController, nav: Navigator) {
    val alerts by controller.alexaAlerts.collectAsStateWithLifecycle()
    Screen("Set by voice", onBack = { nav.pop() }, subtitle = "Alarms, timers and reminders set with the Alexa button. Reminders use the watch's reminder slots, shared with the calendar.") {
        if (alerts.isEmpty()) MutedText("Nothing set by voice is still to come.")
        else if (alerts.any { it.kind != "Reminder" }) {
            MutedText("The watch keeps alarms and timers set by voice: removing one here takes it off this list only. Stop it on the watch, or delete it with a long press in the watch's Alarm app.")
            Gap(8)
        }
        alerts.forEach { a ->
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.kind, style = HL.type.bodyStrong, color = HL.colors.ink)
                    MutedText(a.text.replaceFirstChar { it.uppercase() })
                }
                PillButton(if (a.kind == "Reminder") "Cancel" else "Remove", { controller.cancelAlexaAlert(a.id) }, style = ButtonStyle.QUIET)
            }
            HorizontalDivider(color = HL.colors.line)
        }
    }
}

/** The scheduled task at Claude that "ask Claude to…" starts: how to make it, its address and key, and what was sent. */
@Composable
private fun ClaudePage(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val ui by controller.claude.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    fun open(url: String) { runCatching { links.openUri(url) } }
    val saved = ui.keyEnd != null
    Screen("Ask Claude", onBack = { nav.pop() },
        subtitle = "Say \"ask Claude to…\" on the watch, and Claude starts on it in the cloud. The watch says that it started; you read the answer in the Claude app.") {
        if (ui.asks.isNotEmpty()) {
            SectionTitle("Sent to Claude")
            NavGroup { ui.asks.forEach { AskRow(it, ::open) } }
            Gap(8)
            PillButton("Clear this list", { controller.clearClaudeAsks() }, style = ButtonStyle.QUIET)
            Gap(20)
        }
        SectionTitle("Make the scheduled task")
        MutedText("1. Open Claude's scheduled tasks and make a new one. Pick the repositories Claude may work in, and remove the connected apps it doesn't need.")
        Gap(6)
        MutedText("2. Paste the prompt below. Without it, Claude won't act on what you say.")
        Gap(6)
        MutedText("3. Choose API as the trigger. Claude shows an address and a key. The key is shown only once.")
        Gap(10)
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            PillButton("Open scheduled tasks", { open(ClaudeDesk.TASKS_PAGE) }, style = ButtonStyle.QUIET)
            Spacer(Modifier.width(10.dp))
            PillButton(if (copied) "Prompt copied" else "Copy the prompt", { clipboard.setText(AnnotatedString(ClaudeDesk.SAVED_PROMPT)); copied = true }, style = ButtonStyle.QUIET)
        }
        Expandable("Show the prompt") { Code(ClaudeDesk.SAVED_PROMPT) }
        Gap(20)
        SectionTitle("Address and key")
        MutedText(ui.keyEnd?.let { "Saved. The key ends in $it." } ?: "Not set up yet, so the watch can't reach Claude.")
        Gap(8)
        OutlinedTextField(address, { address = it.trim(); problem = null }, label = { Text(if (saved) "New address, if it changed" else "Address, ending in /fire") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        Gap(8)
        OutlinedTextField(key, { key = it.trim(); problem = null }, label = { Text(if (saved) "New key" else "Key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        problem?.let { Gap(6); Text(it, style = HL.type.small, color = c.warn) }
        Gap(10)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton("Save", {
                saving = true
                scope.launch {
                    problem = controller.saveClaude(address, key)
                    if (problem == null) { address = ""; key = "" }
                    saving = false
                }
            }, enabled = !saving && key.isNotEmpty())
            if (saved) {
                Spacer(Modifier.width(10.dp))
                PillButton("Remove", { controller.removeClaude() }, style = ButtonStyle.QUIET)
            }
        }
        Gap(6)
        MutedText("Both are encrypted on this phone and never exported. The key can only start this one task. If you lose the phone, make a new key in Claude and the old one stops working.")
        Gap(20)
        SectionTitle("What each ask does")
        MutedText("Each one starts a new session and counts towards your Claude plan's limits. Claude gets your words as they were heard, with up to ${WatchAssistant.CLAUDE_EARLIER} earlier questions when " +
            "they're needed to make sense of it. It gets no health data unless you say it. Heartline never sends the same ask twice by itself.")
    }
}

/** One ask: when, the words, how it went; a tap opens its session. */
@Composable
private fun AskRow(a: ClaudeAsk, open: (String) -> Unit) {
    val c = HL.colors
    val link = a.link
    Column(Modifier.fillMaxWidth().then(if (link != null) Modifier.clickable(onClickLabel = "Open in Claude") { open(link) } else Modifier).padding(vertical = 12.dp)) {
        Text(dateTimeOf(a.at / 1000), style = HL.type.label, color = c.inkSoft)
        Text("“${a.words}”", style = HL.type.bodyStrong, color = c.ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
        when (a.state) {
            ClaudeAsk.State.STARTED -> Text(if (link != null) "Started. Tap to open it in Claude." else "Started. ${a.note.orEmpty()}", style = HL.type.small, color = if (link != null) c.pulse else c.inkSoft)
            ClaudeAsk.State.UNCLEAR, ClaudeAsk.State.FAILED -> Text(a.note.orEmpty(), style = HL.type.small, color = c.warn)
        }
    }
    HorizontalDivider(color = c.line)
}

// ---------------- Building blocks ----------------

@Composable
private fun Expandable(title: String, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Text((if (open) "Hide " else "Show ") + title.replaceFirstChar { it.lowercase() }.removePrefix("show "), style = HL.type.label, color = HL.colors.pulse,
        modifier = Modifier.clickable { open = !open }.padding(vertical = 6.dp))
    if (open) content()
}

@Composable
private fun SettingLabel(title: String, detail: String) {
    Text(title, style = HL.type.bodyStrong, color = HL.colors.ink)
    MutedText(detail)
    Gap(6)
}

/** A whole number saved as soon as it's in [range]. */
@Composable
private fun NumberSetting(title: String, detail: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val valid = text.toIntOrNull()?.let { it in range } == true
    Column(Modifier.padding(vertical = 8.dp)) {
        SettingLabel(title, detail)
        OutlinedTextField(text, { v -> text = v.filter { it.isDigit() }.take(6); text.toIntOrNull()?.takeIf { it in range && it != value }?.let(onChange) },
            singleLine = true, isError = !valid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(160.dp))
    }
}

@Composable
private fun DecimalSetting(title: String, detail: String, value: Double, range: ClosedFloatingPointRange<Double>, onChange: (Double) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val valid = text.toDoubleOrNull()?.let { it in range } == true
    Column(Modifier.padding(vertical = 8.dp)) {
        SettingLabel(title, detail)
        OutlinedTextField(text, { v -> text = v.filter { it.isDigit() || it == '.' }.take(5); text.toDoubleOrNull()?.takeIf { it in range && it != value }?.let(onChange) },
            singleLine = true, isError = !valid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(160.dp))
    }
}

/** One value per line. */
@Composable
private fun ListSetting(title: String, detail: String, values: List<String>, onChange: (List<String>) -> Unit) {
    var text by remember { mutableStateOf(values.joinToString("\n")) }
    Column(Modifier.padding(vertical = 8.dp)) {
        SettingLabel(title, detail)
        OutlinedTextField(text, { v -> text = v; onChange(v.lines().map { it.trim() }.filter { it.isNotEmpty() }) }, modifier = Modifier.fillMaxWidth())
    }
}
