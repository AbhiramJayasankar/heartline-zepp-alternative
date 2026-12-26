package dev.heartline.service.assistant

/**
 * The Gemini text model older versions used by default for the daily insights ([InsightsSettings]). Requests now go
 * through the AI router ([dev.heartline.service.ai.AiRouter]); this name is only read when moving old settings over.
 */
object GeminiText {
    /** The smartest free text model on the owner's AI Studio plan (2026-11: 5 requests a minute, 20 a day). */
    const val DEFAULT_MODEL = "gemini-3.8-flash"
}
