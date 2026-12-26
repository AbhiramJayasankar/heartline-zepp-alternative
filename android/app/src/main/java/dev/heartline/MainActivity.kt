package dev.heartline

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heartline.app.demo.DemoController
import dev.heartline.app.watch.SharedToWatch
import dev.heartline.ui.AppRoot
import dev.heartline.ui.theme.HeartlineTheme
import dev.heartline.ui.theme.paletteFor
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {
    private val callPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        // Ending calls from the watch is optional; seeing that the phone rings is what call alerts need.
        (application as HeartlineApp).realController.callPermissionResult(granted[Manifest.permission.READ_PHONE_STATE] == true ||
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as HeartlineApp
        val demo = BuildConfig.TOOLS && intent.getBooleanExtra("demo", false)
        val controller = app.selectController(demo)
        // The owner's builds only: "demo" plus "onboarding" shows the welcome screens over the demo data, to check their design.
        if (demo && intent.getBooleanExtra("onboarding", false)) (controller as? DemoController)?.prefs?.update { it.copy(onboarded = false) }
        // Only setForwarding (the forwarding screen's call switch) invokes this permission request.
        app.realController.requestCallPermission = { callPermission.launch(arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)) }
        if (!demo) app.realController.startFromActivity(BuildConfig.TOOLS && intent.getBooleanExtra("verify_idle", false))
        // Not again when the phone rebuilds the page: it has been taken by then.
        if (savedInstanceState == null) SharedToWatch.take(intent)
        setContent {
            val prefs by controller.prefs.collectAsStateWithLifecycle()
            val dark = paletteFor(prefs.theme, isSystemInDarkTheme()).isDark
            // Status and navigation bar icons follow the app's theme, not the phone's.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            HeartlineTheme(prefs.theme) { AppRoot(controller) }
        }
    }
    override fun onDestroy() {
        (application as HeartlineApp).realController.requestCallPermission = null
        super.onDestroy()
    }
}
