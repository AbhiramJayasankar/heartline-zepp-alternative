package dev.heartline.ui.screens.today

import dev.heartline.ui.components.charts.of
import dev.heartline.ui.screens.Fold
import dev.heartline.ui.screens.Gap
import dev.heartline.ui.screens.NavRow
import dev.heartline.ui.screens.Screen
import dev.heartline.ui.screens.activity.setText
import dev.heartline.ui.screens.agoOf
import dev.heartline.ui.screens.ai.AiChainCard
import dev.heartline.ui.screens.ai.AiPages
import dev.heartline.ui.screens.heart.DayMetric
import dev.heartline.ui.screens.heart.dayRoute
import dev.heartline.ui.screens.section
import dev.heartline.ui.screens.watch.ToggleRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.HeartlineController
import dev.heartline.service.assistant.Insight
import dev.heartline.service.assistant.InsightAttempt
import dev.heartline.service.assistant.InsightReport
import dev.heartline.service.assistant.InsightsPreview
import dev.heartline.service.assistant.InsightsSettings
import dev.heartline.service.ai.AiSection
import dev.heartline.service.ai.AiSetup
import dev.heartline.service.ai.ModelRef
import dev.heartline.ui.Navigator
import dev.heartline.ui.Route
import dev.heartline.ui.Tab
import dev.heartline.ui.components.*
import dev.heartline.ui.theme.Area
import dev.heartline.ui.theme.HL
import dev.heartline.ui.theme.Palette
import dev.heartline.ui.theme.hue
import dev.heartline.ui.theme.raised
import java.time.LocalDate

private fun areaOf(name: String): Area = when (name) {
    "sleep" -> Area.SLEEP; "heart" -> Area.HEART; "activity" -> Area.MOVE; "stress" -> Area.STRESS; "body" -> Area.BODY; else -> Area.RECOVERY
}
private fun areaTitle(name: String) = when (name) { "activity" -> "Activity"; "body" -> "Body"; else -> name.replaceFirstChar { it.uppercase() } }

/**
 * AI insights: a model reads two weeks of Heartline data and writes what stands out. Separate from the Alexa assistant.
 * Everything is visible: the model and its fallbacks, every attempt, the data sent, the instructions and the raw reply.
 */
@Composable
fun InsightsScreen(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val state by controller.insights.collectAsStateWithLifecycle()
    val aiSetup by controller.aiSetup.collectAsStateWithLifecycle()
    val settings by controller.insightsSettings.collectAsStateWithLifecycle()
    val report = state.report
    val watch = report?.insights?.count { it.tone == "watch" } ?: 0; val good = report?.insights?.count { it.tone == "good" } ?: 0
    Screen("AI insights", onBack = { nav.pop() }, foot = {
        val line = when { state.running -> "Reading your data…"; report == null -> "What stands out in your last two weeks"; else -> report.headline.ifEmpty { report.insights.first().title } }
        Text(line, style = if (line.length > 70) HL.type.title.copy(fontSize = 27.sp, lineHeight = 32.sp) else HL.type.title.copy(fontSize = 36.sp, lineHeight = 39.sp), color = c.ink, modifier = Modifier.semantics { heading() })
        if (report != null) {
            Gap(10)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (good > 0) Delta("$good going well", true)
                if (good > 0 && watch > 0) Spacer(Modifier.width(8.dp))
                if (watch > 0) Delta("$watch to watch", false)
                Text(agoOf(report.at) + if (report.auto) ", daily" else "", style = HL.type.small, color = c.inkSoft, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }) {
        if (!aiSetup.ready(AiSection.INSIGHTS)) {
            Card {
                Text("Choose a model with a key first", style = HL.type.bodyStrong, color = c.ink)
                MutedText("Insights can be written by any model you've picked under AI models, with fallbacks if it's busy or out of quota.")
                Gap(10)
                PillButton("Choose the models", { nav.push(Route.AiPage(AiPages.section(AiSection.INSIGHTS))) }, style = ButtonStyle.QUIET)
            }
            return@Screen
        }
        report?.insights?.forEachIndexed { k, i -> if (k > 0) Gap(10); InsightCard(i, c, nav) }
        if (report != null) Gap(16)
        val main = aiSetup.section(AiSection.INSIGHTS).main
        PillButton(when { state.running -> "Reading your data…"; report == null -> "Write my insights"; else -> "Write new insights" },
            { controller.refreshInsights() }, Modifier.fillMaxWidth(), enabled = !state.running)
        if (state.running) {
            Gap(10)
            LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)), color = c.pulse, trackColor = c.line)
            Gap(6)
            MutedText("Gathering two weeks of data and asking ${state.failedAttempts.firstOrNull()?.model?.let { shortModel(it) } ?: main?.let(::shortModel) ?: "the model"}, once.")
        }
        state.error?.let { err ->
            Gap(10)
            val who = state.failedAttempts.lastOrNull()?.model?.let(::shortModel) ?: "The model"
            Note("$who didn't answer: ${err.substringAfter(": ", err)}. Insights you ask for aren't retried; pick a model to try now.", color = c.pulse, title = "Couldn't write insights")
            if (state.failedAttempts.isNotEmpty()) { Gap(8); Attempts(state.failedAttempts) }
            Gap(10)
            TryAnotherModel(aiSetup, state.failedAttempts.lastOrNull()?.model, enabled = !state.running) { controller.refreshInsights(it) }
        }
        Gap(10)
        Fold("How insights are written", status = aiSetup.section(AiSection.INSIGHTS).main?.let(::shortModel)) {
            MutedText("One you ask for goes to the main model once, so it answers or fails quickly. The daily run goes on to the fallbacks.")
            Gap(10)
            AiChainCard(controller, AiSection.INSIGHTS, nav)
            DailyInsights(controller, settings)
            NavRow("What's sent to the AI", "The exact instructions and data a run sends, gathered now") { nav.push(Route.AiPage(AiPages.INSIGHTS_SENT)) }
        }
        if (report == null) {
            Gap(10)
            Note("Heartline gathers readiness, two weeks of trends, the last two nights of sleep, heart rate variability, heart rate, activity, stress, SpO2 and temperature for yesterday and today, workout captures and heart checks, and sends them with its instructions to the model. Nothing is sent until you ask, or until the daily run if it's on.",
                title = "What is sent")
            return@Screen
        }

        // ---- Transparency ----
        Gap(10)
        Fold("How this set was made", status = "${"%.0f".format(report.tookMs / 1000.0)} s") {
            MutedText("Written ${agoOf(report.at)}${if (report.auto) " (daily)" else ""} by ${report.model.substringAfter('/')}.")
            Gap(10)
            HowItWasMade(report)
        }
        Gap(18)
        MutedText("Written by an AI model from your Heartline data. It can be wrong and is not medical advice; for anything that worries you, talk to a doctor.")
    }
}

@Composable
private fun InsightCard(i: Insight, c: Palette, nav: Navigator) {
    // Where the finding lives in the app: its tab, page or trend.
    val today = LocalDate.now().toEpochDay()
    val (linkLabel, open) = when (i.area) {
        "sleep" -> "Open Sleep" to { nav.toTab(Tab.SLEEP) }
        "heart" -> "Open Heart" to { nav.toTab(Tab.HEART) }
        "activity" -> "Open Activity" to { nav.toTab(Tab.ACTIVITY) }
        "stress" -> "Open today's stress" to { nav.push(dayRoute(DayMetric.STRESS, today)) }
        "body" -> "Open blood oxygen and temperature" to { nav.push(dayRoute(DayMetric.BODY, today)) }
        else -> "How readiness is worked out" to { nav.push(Route.Readiness()) }
    }
    val area = areaOf(i.area)
    val toneColor: Color = when (i.tone) { "good" -> c.ok; "watch" -> c.pulse; else -> c.inkSoft }
    Card(padding = 16.dp, onClick = open, onClickLabel = linkLabel) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AreaLabel(areaTitle(i.area), c.hue(area), Modifier.weight(1f))
            Delta(when (i.tone) { "good" -> "Going well"; "watch" -> "Watch"; else -> "Note" }, when (i.tone) { "good" -> true; "watch" -> false; else -> null })
        }
        Gap(6)
        Text(i.title, style = HL.type.bodyStrong.copy(fontSize = 18.sp, lineHeight = 24.sp), color = c.ink)
        Gap(4)
        Text(i.detail, style = HL.type.body, color = c.ink)
        i.action?.let { a ->
            Gap(10)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(toneColor.copy(alpha = 0.10f)).padding(10.dp)) {
                Text("Try: ", style = HL.type.rowTitle, color = toneColor)
                Text(a, style = HL.type.bodySmall, color = c.ink)
            }
        }
        if (i.basis.isNotEmpty()) {
            Details("Based on ${i.basis.size} reading${if (i.basis.size == 1) "" else "s"}", key = "basis-${i.title}") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                i.basis.forEach { b ->
                    Box(Modifier.clip(RoundedCornerShape(50)).background(c.raised).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(b, style = HL.type.caption, color = c.ink)
                    }
                }
            }
            }
        }
        Gap(10)
        Text("$linkLabel ›", style = HL.type.label, color = c.inkSoft)
    }
}

/** Step by step: what was gathered, what the model was told, each attempt, tokens, and the raw reply. */
@Composable
private fun HowItWasMade(r: InsightReport) {
    val c = HL.colors
    if (r.digest.isEmpty() && r.attempts.isEmpty()) {
        Note("This set was written before Heartline kept a record of how insights are made. Write new insights to see the exact data the model saw, its instructions, every request and its raw reply.")
        return
    }
    Card(padding = 16.dp) {
        Step("1", "Your data was gathered", "${r.digest.lines().count { it.startsWith("## ") }} sections, ${"%,d".format(r.digest.length)} characters, read from the same lookups the Alexa button uses.")
        r.digest.takeIf { it.isNotEmpty() }?.let { d ->
            val sections = d.split("\n## ").map { it.removePrefix("## ") }
            FlowRow(Modifier.padding(start = 34.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sections.forEach { s -> Box(Modifier.clip(RoundedCornerShape(50)).background(c.raised).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(s.lineSequence().first(), style = HL.type.caption, color = c.ink)
                } }
            }
            Expandable("See the exact data sent", d)
        }
        Gap(12)
        Step("2", "With these instructions", "Heartline's instructions ask for 4 to 7 findings with your numbers, the data each rests on, and no diagnosis.")
        r.system.takeIf { it.isNotEmpty() }?.let { Expandable("See the instructions", it) }
        Gap(12)
        Step("3", "Sent to the model", "${r.attempts.size} request" + (if (r.attempts.size == 1) "" else "s") + "; the first that answered wrote these.")
        if (r.attempts.isNotEmpty()) { Gap(6); Box(Modifier.padding(start = 34.dp)) { Attempts(r.attempts) } }
        Gap(12)
        Step("4", "The reply came back", listOfNotNull(
            r.promptTokens?.let { "%,d tokens in".format(it) }, r.outputTokens?.let { "%,d out".format(it) },
            "${r.insights.size} insights parsed from its JSON",
        ).joinToString(", ") + ".")
        r.raw.takeIf { it.isNotEmpty() }?.let { Expandable("See the raw reply", it) }
    }
}

@Composable
private fun Step(n: String, title: String, detail: String) {
    val c = HL.colors
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.width(24.dp).height(24.dp).clip(RoundedCornerShape(50)).background(c.raised), contentAlignment = Alignment.Center) {
            Text(n, style = HL.type.tag, color = c.ink)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = HL.type.bodyStrong, color = c.ink)
            Text(detail, style = HL.type.small, color = c.inkSoft)
        }
    }
}

/** A list of requests: model, time and the error each failed one gave. */
@Composable
private fun Attempts(list: List<InsightAttempt>) {
    val c = HL.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.raised).padding(10.dp)) {
        list.forEachIndexed { i, a ->
            if (i > 0) Gap(8)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (a.error == null) "✓" else "✕", style = HL.type.bodyStrong, color = if (a.error == null) c.ok else c.pulse, modifier = Modifier.width(18.dp))
                Text("${if (a.provider == InsightsSettings.GEMINI) "Gemini" else "OpenRouter"} · ${a.model.substringAfter('/')}", style = HL.type.small.copy(fontSize = 13.sp),
                    color = c.ink, modifier = Modifier.weight(1f))
                Text("%.1f s".format(a.ms / 1000.0), style = HL.type.small, color = c.inkSoft)
            }
            a.error?.let { Text(it.take(220), style = HL.type.caption, color = c.inkSoft, modifier = Modifier.padding(start = 18.dp)) }
        }
    }
}

/** A titled block of text that opens on tap, in a monospace face, selectable. */
@Composable
private fun Expandable(title: String, text: String) {
    val c = HL.colors
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 34.dp, top = 6.dp)) {
        Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClickLabel = if (open) "Hide" else "Show") { open = !open }
            .padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
            Text((if (open) "Hide: " else "") + title, style = HL.type.label, color = c.pulse)
        }
        if (open) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.raised).padding(10.dp).horizontalScroll(rememberScrollState())) {
            SelectionContainer { Text(text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, color = c.ink)) }
        }
    }
}

/** A model's short name: the part after the vendor, without :free. */
internal fun shortModel(ref: ModelRef) = shortModel(ref.model)
internal fun shortModel(model: String) = model.substringAfterLast('/').removeSuffix(":free").removePrefix("models/")

/** After a failed run: the models with a key, as chips, to ask one of them once. */
@Composable
private fun TryAnotherModel(setup: AiSetup, failed: String?, enabled: Boolean, onPick: (ModelRef) -> Unit) {
    val c = HL.colors
    val sec = setup.section(AiSection.INSIGHTS)
    val models = (sec.chain + setup.picked).distinct().filter { r -> setup.provider(r.provider)?.keys?.isNotEmpty() == true }
        .sortedBy { if (it.model == failed) 1 else 0 }
    if (models.isEmpty()) return
    Text("Try with", style = HL.type.label, color = c.inkSoft)
    Gap(6)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        models.forEach { r ->
            val again = r.model == failed
            Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(if (again) c.raised else c.ink)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Write insights with ${shortModel(r)}") { onPick(r) }
                .padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text((if (again) "Again: " else "") + shortModel(r), style = HL.type.label, color = if (again) c.ink else c.paper)
            }
        }
    }
}

/**
 * Settings: exactly what an insights run sends, gathered now from your data. Who gets it (when you ask, and the daily
 * run), the instructions, each data section with its text, and the message around them. Nothing is sent from here.
 */
@Composable
fun InsightsSentPage(controller: HeartlineController, nav: Navigator) {
    val c = HL.colors
    val setup by controller.aiSetup.collectAsStateWithLifecycle()
    val sec = setup.section(AiSection.INSIGHTS)
    var preview by remember { mutableStateOf<InsightsPreview?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var gathering by remember { mutableStateOf(true) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        gathering = true
        runCatching { controller.insightsPreview() }.onSuccess { preview = it; failed = null }.onFailure { failed = it.message ?: it.toString() }
        gathering = false
    }
    val clipboard = LocalClipboardManager.current
    Screen("What's sent to the AI", onBack = { nav.pop() },
        subtitle = "Gathered just now from your data, exactly as an insights run would send it. Nothing is sent from this page.") {
        SectionTitleRow("Who gets it")
        Card(padding = 14.dp) {
            Text("When you tap Write", style = HL.type.bodyStrong, color = c.ink)
            MutedText(sec.main?.let { "${shortModel(it)} (${setup.provider(it.provider)?.name ?: it.provider}), once: no retry and no fallback. If it fails, you can pick another model there." }
                ?: "No main model chosen yet.")
            Gap(10)
            Text("The daily run", style = HL.type.bodyStrong, color = c.ink)
            MutedText(if (sec.chain.isEmpty()) "No models chosen yet." else sec.chain.joinToString(", then ") { shortModel(it) } +
                ", each retried by its rules (up to ${sec.policy.busyRetries} times when busy, ${sec.policy.timeoutS} s to answer); if all fail, again every 30 minutes, up to 10 times a day.")
            Gap(10)
            PillButton("Change the models", { nav.push(Route.AiPage(AiPages.section(AiSection.INSIGHTS))) }, style = ButtonStyle.QUIET)
        }
        val p = preview
        if (gathering && p == null) { Gap(14); MutedText("Gathering your data…") }
        failed?.let { Gap(14); Note(it, color = c.pulse, title = "Couldn't gather the data") }
        if (p == null) return@Screen
        val sections = p.digest.split("\n## ").map { it.removePrefix("## ") }.filter { it.isNotBlank() }
        Gap(18)
        SectionTitleRow("The data")
        MutedText("${sections.size} sections, ${"%,d".format(p.digest.length)} characters (about ${"%,d".format(p.digest.length / 4)} tokens). Tap one to read it as the model does.")
        Gap(8)
        sections.forEach { s ->
            val title = s.lineSequence().first()
            val body = s.substringAfter('\n', "").trim()
            DataSection(title, body)
        }
        Gap(18)
        SectionTitleRow("The instructions")
        MutedText("Sent as the system prompt, with today's date and time filled in.")
        Mono(p.system)
        Gap(18)
        SectionTitleRow("The message")
        MutedText("The data above goes in one message, between these lines:")
        Mono(p.ask.substringBefore(p.digest).trim() + "\n\n[the data above]\n\n" + p.ask.substringAfter(p.digest).trim())
        Gap(18)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Copy all of it", { clipboard.setText(AnnotatedString("SYSTEM:\n${p.system}\n\nUSER:\n${p.ask}")) }, style = ButtonStyle.QUIET)
            PillButton(if (gathering) "Gathering…" else "Gather again", { round++ }, style = ButtonStyle.QUIET, enabled = !gathering)
        }
    }
}

@Composable
private fun SectionTitleRow(text: String) { SectionTitle(text); Gap(4) }

/** One data section: its title and size, opening to the text the model reads. */
@Composable
private fun DataSection(title: String, body: String) {
    val c = HL.colors
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = if (open) "Hide $title" else "Show $title") { open = !open },
            verticalAlignment = Alignment.CenterVertically) {
            Text(title.replaceFirstChar { it.uppercase() }, style = HL.type.body, color = c.ink, modifier = Modifier.weight(1f))
            Text(body.lines().size.let { if (it == 1) "1 line" else "$it lines" }, style = HL.type.small, color = c.inkSoft)
            Spacer(Modifier.width(10.dp))
            Text(if (open) "−" else "+", style = HL.type.bodyStrong, color = c.pulse)
        }
        if (open) { Mono(body); Gap(8) }
        HorizontalDivider(color = c.line)
    }
}

@Composable
private fun Mono(text: String) {
    val c = HL.colors
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(c.raised).padding(10.dp)) {
        SelectionContainer { Text(text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, color = c.ink)) }
    }
}

/** The daily run: saved as soon as it changes. The models and their fallbacks are under AI models. */
@Composable
private fun DailyInsights(controller: HeartlineController, s: InsightsSettings) {
    val c = HL.colors
    fun set(n: InsightsSettings) = controller.setInsightsSettings(n)
    Card(padding = 14.dp) {
        ToggleRow("Write new insights every day", "After the hour below, once a day. The daily run goes down the whole chain, main model then fallbacks, with retries; if every model is busy it tries again every 30 minutes.", s.auto) { set(s.copy(auto = it)) }
        if (s.auto) {
            Gap(4)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("From", style = HL.type.body, color = c.ink, modifier = Modifier.weight(1f))
                Segmented(listOf(7 to "07:00", 9 to "09:00", 12 to "12:00", 18 to "18:00"), s.autoHour, { set(s.copy(autoHour = it)) })
            }
        }
    }
}
