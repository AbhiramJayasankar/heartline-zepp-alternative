package dev.heartline.debug

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import dev.heartline.HeartlineApp
import dev.heartline.service.WatchService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Debug builds only: tries one command on the watch and logs what comes back in the next 4 s, under "WatchProbe".
 *
 *     adb shell am broadcast -n dev.heartline/dev.heartline.debug.WatchProbeReceiver --es <what> <value>
 *
 * `config <hex>` asks on 0003; `chunk2 <hex>` sends a chunked type-2 message; `m2021 <endpoint hex>:<hex>` a message on
 * the 2021 channel; `read <16-bit uuid>` reads a characteristic; `write <16-bit uuid>:<hex>` writes the few that are
 * allowed; `history <from>-<to> <days>` asks which history types the watch keeps, without fetching them; `save <type> <days>` fetches one to a file; `music PLAY` presses a music button; `nudge <title>|<body>` shows the full-screen heart; `alert <icon>|<title>|<body>` a notification.
 */
class WatchProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HeartlineApp
        val what = listOf("music", "config", "chunk2", "m2021", "read", "write", "nudge", "alert", "history", "save", "import").firstOrNull { intent.hasExtra(it) }
            ?: run { Log.w(TAG, "nothing to do"); return }
        val value = intent.getStringExtra(what).orEmpty().replace("\\n", "\n")
        val connection = object : ServiceConnection {
            override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                val service = (binder as? WatchService.LocalBinder)?.service ?: return
                val watch = service.watch
                val self = this
                scope.launch {
                    val from = System.currentTimeMillis() / 1000.0
                    try {
                        val answer: Any? = when (what) {
                            "music" -> if (value == "OPEN") {
                                // As if the session had gone: straight to opening the app by the last session's link.
                                val link = app.getSystemService(android.media.session.MediaSessionManager::class.java)
                                    .getActiveSessions(ComponentName(app, dev.heartline.service.NotificationForwarder::class.java)).firstOrNull()?.sessionActivity
                                dev.heartline.service.phone.MediaResume(app).play({ null }, link) { Log.i(TAG, "phone locked") }
                            } else service.phoneFeatures.musicButton(dev.heartline.protocol.PhoneEvent.valueOf(value))
                            "config" -> watch.queryConfig(hex(value))?.show()
                            "chunk2" -> watch.writeChunkedType2(hex(value), "probe $value")
                            "m2021" -> watch.send2021(value.substringBefore(':').toInt(16), hex(value.substringAfter(':')))
                            "read" -> watch.probeCharacteristic(uuid(value))?.show()
                            "write" -> watch.probeCharacteristic(uuid(value.substringBefore(':')), hex(value.substringAfter(':')))
                            // First and last type in hex, then how many days back: `00-ff 3`.
                            "history" -> value.split('-', ' ').let { (a, b, days) ->
                                watch.probeHistoryTypes(a.toInt(16)..b.toInt(16), System.currentTimeMillis() / 1000 - days.toLong() * 86_400)
                            }
                            // Type in hex and how many days back; the file lands in the app's own files/watchdump.
                            "save" -> value.split(' ').let { (code, days) ->
                                val now = System.currentTimeMillis() / 1000
                                watch.saveHistory(code.toInt(16), now - days.toLong() * 86_400, java.io.File(app.filesDir, "watchdump/$code-$now.bin"))
                            }
                            // Stores what `save` left in files/watchdump, for types that empty on transfer: `import 27`.
                            "import" -> {
                                val type = dev.heartline.protocol.FetchType.entries.first { it.code == value.toInt(16) }
                                java.io.File(app.filesDir, "watchdump").listFiles { f -> f.name.startsWith("$value-") }.orEmpty().sumOf { f ->
                                    val now = System.currentTimeMillis() / 1000
                                    app.db.health.addRawFetch(now.toDouble(), type.key, null, byteArrayOf(), f.readBytes())
                                    app.db.health.upsert(dev.heartline.protocol.parseHealth(type, f.readBytes(), null, now).map {
                                        dev.heartline.data.model.HealthPoint(it.type, it.ts, it.value, org.json.JSONObject(it.extra).toString())
                                    })
                                }
                            }
                            "nudge" -> watch.nudge(value.substringBefore('|'), value.substringAfter('|', ""))
                            else -> value.split('|').let { watch.notify(it[1], it[2], icon = it[0].toInt()) }
                        }
                        Log.i(TAG, "$what $value -> ${answer ?: "no answer"}")
                    } catch (e: Exception) { Log.w(TAG, "$what $value failed: $e") }
                    delay(4000)
                    app.db.events.recent(40).filter { it.ts >= from }.sortedBy { it.ts }.forEach { Log.i(TAG, "  log: ${it.msg}") }
                    app.unbindService(self)
                }
            }
            override fun onServiceDisconnected(component: ComponentName?) {}
        }
        if (!app.bindService(Intent(app, WatchService::class.java), connection, 0)) Log.w(TAG, "watch service not running")
    }

    private companion object {
        const val TAG = "WatchProbe"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        fun hex(s: String) = s.filter { !it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        fun ByteArray.show() = joinToString("") { "%02x".format(it) }
        /** `000f` is Huami's own; `2a..` and `fed.` are on the Bluetooth base; `4a02` too. */
        fun uuid(s: String): UUID = UUID.fromString(if (s.startsWith("00")) "0000$s-0000-3512-2118-0009af100700" else "0000$s-0000-1000-8000-00805f9b34fb")
    }
}
