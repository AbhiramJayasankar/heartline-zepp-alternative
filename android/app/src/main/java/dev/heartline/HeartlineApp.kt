package dev.heartline

import android.app.Application
import dev.heartline.app.demo.DemoController
import dev.heartline.app.HeartlineController
import dev.heartline.app.RealController
import dev.heartline.app.WatchStore
import dev.heartline.app.perfLogging
import dev.heartline.ble.BleLog
import dev.heartline.ble.CrashGuard
import dev.heartline.data.AppSettings
import dev.heartline.data.HeartlineDatabase
import dev.heartline.data.KeyStore
import dev.heartline.data.SecretStore
import dev.heartline.service.ai.AiStore
import dev.heartline.service.assistant.ClaudeDesk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HeartlineApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CrashGuard.handler)
    /** For writing a background failure to the activity log. */
    private val logScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val db by lazy { HeartlineDatabase.get(this) }
    val settings by lazy { AppSettings(this) }
    val keys by lazy { KeyStore(this) }
    val watchStore by lazy { WatchStore(db, settings) }
    /** Heartline's AI providers, keys, models and the router every AI feature shares. */
    val ai by lazy { AiStore({ db.meta.get(it) }, { k, v -> db.meta.set(k, v) }) }
    /** The owner's scheduled task at Claude, for the watch's "ask Claude to…". Its address and key are encrypted, outside the database. */
    val claude by lazy {
        val secret = SecretStore(this, "claude")
        ClaudeDesk(secret::load, secret::save, secret::clear, { db.meta.get(it) }, { k, v -> db.meta.set(k, v) })
    }
    val realController by lazy { RealController(this, scope, db, settings, keys) }
    lateinit var controller: HeartlineController
        private set

    override fun onCreate() {
        super.onCreate()
        perfLogging = BuildConfig.TOOLS
        BleLog.init(filesDir)
        CrashGuard.report = { e ->
            logScope.launch { runCatching { db.events.add("error", "Background task failed: ${e.message ?: e.javaClass.simpleName}") } }
        }
        controller = realController
    }

    fun selectController(demo: Boolean): HeartlineController {
        controller = if (BuildConfig.TOOLS && demo) DemoController(scope) else realController
        return controller
    }
}
