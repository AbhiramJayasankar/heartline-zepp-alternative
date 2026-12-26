package dev.heartline.protocol

/**
 * The settings the watch really has, on its settings service ([Endpoint2021.CONFIG]), which reads as well as writes
 * them (found on the GTR 2e, 2026-12-22: `docs/watch-settings-service.md`). Everything else in [SETTINGS] goes to
 * CONFIG and can't be read back.
 *
 * Read: `03 00 01 group 01`, answered `04 01 01 group 01 00 count` and the entries. Write: `05 01 group 01 00 count` and
 * the entries, answered `06 01`. An entry is `code type value`. Names and values are Gadgetbridge's ZeppOsConfigService.
 */
object WatchConfig {
    const val DISPLAY = 1
    const val VIBRATION = 3
    /** The lock screen: it answers with the passcode in plain text, so it is neither read nor written. */
    const val LOCK_SCREEN = 4
    const val OFFLINE_VOICE = 6

    /** The groups Heartline reads. */
    val GROUPS = listOf(DISPLAY, VIBRATION, OFFLINE_VOICE)

    private const val BOOL = 0x0B
    private const val BYTE = 0x10
    private const val SHORT = 0x01
    private const val TIME = 0x30

    /** One setting's place on the service. */
    private data class Place(val group: Int, val code: Int, val type: Int)

    private val PLACES = mapOf(
        "auto_brightness" to Place(DISPLAY, 0x01, BOOL),
        "brightness" to Place(DISPLAY, 0x02, SHORT),
        "screen_timeout" to Place(DISPLAY, 0x03, BYTE),
        "aod_mode" to Place(DISPLAY, 0x04, BYTE),
        "aod_start" to Place(DISPLAY, 0x05, TIME),
        "aod_end" to Place(DISPLAY, 0x06, TIME),
        "notification_vibration" to Place(VIBRATION, 0x03, BOOL),
        "system_vibration" to Place(VIBRATION, 0x05, BOOL),
    )
    private const val LIFT_MODE = 0x08
    private const val LIFT_START = 0x09
    private const val LIFT_END = 0x0A
    private const val LIFT_SENSITIVITY = 0x0B

    /** Always-on display modes, by their number on the watch. */
    val AOD_MODES = listOf("off", "auto", "scheduled", "always")
    /** When the offline voice commands listen: the switch each choice turns on, of codes 1 to 3. */
    private val VOICE_MODES = listOf("wrist", "after", "lit")

    /** The group [key] is written to, or null for a setting that isn't on this service. */
    fun groupOf(key: String): Int? = if (key == "offline_voice") OFFLINE_VOICE else PLACES[key]?.group

    fun read(group: Int): ByteArray {
        require(group != LOCK_SCREEN) { "The lock screen settings hold the passcode" }
        return bytes(3, 0, 1, group, 1)
    }

    /** The message that sets [key] to [value] (already validated). */
    fun write(key: String, value: Any): ByteArray {
        if (key == "offline_voice") return header(OFFLINE_VOICE, 3) +
            VOICE_MODES.mapIndexed { i, m -> bytes(i + 1, BOOL, if (m == value) 1 else 0) }.reduce(ByteArray::plus)
        val p = PLACES[key] ?: throw IllegalArgumentException("$key isn't on the settings service")
        val data = when (p.type) {
            BOOL -> bytes(if (value == true) 1 else 0)
            SHORT -> (value as Number).toInt().let { bytes(it and 255, it shr 8) }
            TIME -> value.toString().split(':').let { (h, m) -> bytes(h.toInt(), m.toInt()) }
            else -> bytes(if (key == "aod_mode") AOD_MODES.indexOf(value) else (value as Number).toInt())
        }
        return header(p.group, 1) + bytes(p.code, p.type) + data
    }
    /** The CONFIG settings for lift to wake; writing them can put its sensitivity back to normal (see [liftSensitivity]). */
    val LIFT_KEYS = setOf("lift_wrist", "lift_wrist_when", "lift_wrist_start", "lift_wrist_end")

    /**
     * Sets lift to wake's sensitivity. Turning lift to wake off and on with `06 05` took it from 1 (sensitive) to 0 on
     * the watch (2026-12-22), so it is written again after any of [LIFT_KEYS].
     */
    fun liftSensitivity(sensitive: Boolean): ByteArray = header(DISPLAY, 1) + bytes(LIFT_SENSITIVITY, BYTE, if (sensitive) 1 else 0)

    private fun header(group: Int, count: Int) = bytes(5, 1, group, 1, 0, count)

    fun accepted(answer: ByteArray?): Boolean = answer != null && answer.starts(6, 1)

    /** Whether [message] answers a read of [group], whatever it says. */
    fun answers(message: ByteArray, group: Int): Boolean = message.size >= 2 && message.u8(0) == 4 &&
        (message.u8(1) != 1 || (message.size >= 4 && message.u8(3) == group))

    /**
     * The settings in the answer to a [read], by [SETTINGS] key. Empty for anything that isn't a complete answer without
     * limits. A code Heartline has no setting for is passed over; one of an unknown type ends the list, as its length isn't known.
     */
    fun parse(answer: ByteArray): Map<String, Any> {
        if (answer.size < 7 || !answer.starts(4, 1, 1) || answer.u8(5) != 0) return emptyMap()
        val group = answer.u8(3)
        if (group == LOCK_SCREEN) return emptyMap()
        val found = mutableMapOf<Int, Any>()
        var at = 7
        for (n in 0 until answer.u8(6)) {
            if (at + 2 > answer.size) break
            val code = answer.u8(at)
            val length = when (answer.u8(at + 1)) { BOOL, BYTE -> 1; SHORT, TIME -> 2; else -> 0 }
            if (length == 0 || at + 2 + length > answer.size) break
            found[code] = when (answer.u8(at + 1)) {
                BOOL -> answer.u8(at + 2) != 0
                SHORT -> answer.u16(at + 2)
                TIME -> "%02d:%02d".format(java.util.Locale.ROOT, answer.u8(at + 2), answer.u8(at + 3))
                else -> answer.u8(at + 2)
            }
            at += 2 + length
        }
        val out = mutableMapOf<String, Any>()
        for ((key, p) in PLACES) if (p.group == group) found[p.code]?.let { v ->
            if (key != "aod_mode") out[key] = v else AOD_MODES.getOrNull(v as? Int ?: -1)?.let { out[key] = it }
        }
        if (group == OFFLINE_VOICE && found.isNotEmpty())
            // More than one can be on; the one that listens longest is what the wearer notices.
            out["offline_voice"] = VOICE_MODES.indices.lastOrNull { found[it + 1] == true }?.let { VOICE_MODES[it] } ?: "off"
        if (group == DISPLAY) out += liftWrist(found)
        return out
    }

    /**
     * Lift to wake, as the CONFIG command that sets it sees it: that command turns it on for the whole day as a schedule
     * from 00:00 to 00:00, which the watch reports as mode 1 (scheduled) with both times 00:00.
     */
    private fun liftWrist(found: Map<Int, Any>): Map<String, Any> {
        val out = mutableMapOf<String, Any>()
        val start = found[LIFT_START]; val end = found[LIFT_END]
        when (found[LIFT_MODE]) {
            0 -> out["lift_wrist"] = false
            1 -> {
                out["lift_wrist"] = true
                if (start != null && end != null) {
                    if (start == end) out["lift_wrist_when"] = "always"
                    else { out["lift_wrist_when"] = "scheduled"; out["lift_wrist_start"] = start; out["lift_wrist_end"] = end }
                }
            }
            2 -> { out["lift_wrist"] = true; out["lift_wrist_when"] = "always" }
        }
        (found[LIFT_SENSITIVITY] as? Int)?.let { out["lift_wrist_sensitive"] = it != 0 }
        return out
    }
}
