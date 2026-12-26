package dev.heartline.debug

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import dev.heartline.service.WatchService
import dev.heartline.service.phone.ZeppApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Debug builds only: what Zepp's watch face store answers for each path (space separated), saved as store-0.json,
 * store-1.json... in the app's external files folder. The sign-in itself is never written or logged.
 *
 *     adb shell am broadcast -n dev.heartline/dev.heartline.debug.StoreProbeReceiver --es paths "market/devices/209/watch/homepage?list_new_ids="
 */
class StoreProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val paths = intent.getStringExtra("paths")?.split(' ')?.filter { it.startsWith("market/") } ?: return
        // `--es headers "fv=1.7.3.1,api_level=0"`: sent as well, or in place of the app's own.
        val more = intent.getStringExtra("headers")?.split(',')?.associate { it.substringBefore('=') to it.substringAfter('=') }.orEmpty()
        val app = context.applicationContext
        val connection = object : ServiceConnection {
            override fun onServiceConnected(component: ComponentName?, binder: IBinder?) {
                val service = (binder as? WatchService.LocalBinder)?.service ?: return
                val self = this
                scope.launch {
                    try {
                        val session = service.agps.session() ?: error("not signed in to Zepp")
                        paths.forEachIndexed { i, p ->
                            runCatching { ZeppApi.market(session, p, more) }
                                .onSuccess { File(app.getExternalFilesDir(null), "store-$i.json").writeText(it); Log.i(TAG, "$i: ${it.length} characters") }
                                .onFailure { Log.w(TAG, "$i failed: ${it.message}") }
                        }
                        Log.i(TAG, "done")
                    } catch (e: Exception) { Log.w(TAG, "failed: ${e.message}") } finally { app.unbindService(self) }
                }
            }
            override fun onServiceDisconnected(component: ComponentName?) {}
        }
        app.bindService(Intent(app, WatchService::class.java), connection, 0)
    }

    private companion object {
        const val TAG = "StoreProbe"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
