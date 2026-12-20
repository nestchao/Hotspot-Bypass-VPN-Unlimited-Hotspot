package com.example.hotspot_bypass_vpn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.example.hotspot_bypass_vpn.core.CheckId
import com.example.hotspot_bypass_vpn.core.ConnectionState
import com.example.hotspot_bypass_vpn.core.FixAction
import com.example.hotspot_bypass_vpn.core.SystemChecks
import com.example.hotspot_bypass_vpn.ui.AppNavigation
import com.example.hotspot_bypass_vpn.ui.MainViewModel
import com.example.hotspot_bypass_vpn.ui.Screen
import com.example.hotspot_bypass_vpn.ui.UiEvent
import com.example.hotspot_bypass_vpn.ui.theme.AppTheme

/**
 * Thin host for the Compose UI: edge-to-edge, the VPN and runtime-permission launchers, and
 * opening a screen from a notification. Everything else lives in [MainViewModel] and the screens.
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_SCREEN = "open_screen"
        const val SCREEN_SHARE = "share"
        const val SCREEN_CONNECT = "connect"
    }

    private val viewModel: MainViewModel by viewModels()

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        viewModel.onVpnPermissionResult(result.resultCode == RESULT_OK)
    }

    private val runtimePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        // Coarse location alone (the "approximate" choice) is not enough, so judge by what the checks need.
        val needed = SystemChecks.nearbyPermissions() + SystemChecks.notificationPermissions()
        val denied = results.filter { (permission, granted) -> !granted && permission in needed }.keys
        // Denied twice ("don't ask again"): Android no longer shows the dialog, so open App info.
        if (denied.isNotEmpty() && denied.none { shouldShowRequestPermissionRationale(it) }) {
            SystemChecks.launch(this, SystemChecks.appDetailsIntent(this))
        }
        viewModel.refreshChecks()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleOpenScreen(intent)

        setContent {
            AppTheme {
                LaunchedEffect(Unit) {
                    viewModel.uiEvents.collect { event ->
                        when (event) {
                            is UiEvent.RequestVpnPermission -> vpnPermission.launch(event.intent)
                        }
                    }
                }
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppNavigation(
                        viewModel = viewModel,
                        onFix = ::runFix,
                        onOpenWifiSettings = { SystemChecks.launch(this, SystemChecks.wifiSettingsIntent()) }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenScreen(intent)
    }

    override fun onStart() {
        super.onStart()
        ConnectionState.setUiVisible(true)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshChecks()
    }

    override fun onStop() {
        ConnectionState.setUiVisible(false)
        super.onStop()
    }

    private fun handleOpenScreen(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_OPEN_SCREEN)) {
            SCREEN_SHARE -> viewModel.openFromNotification(Screen.Share)
            SCREEN_CONNECT -> viewModel.openFromNotification(Screen.Connect)
        }
    }

    private fun runFix(id: CheckId) {
        when (val fix = SystemChecks.fixFor(this, id)) {
            is FixAction.OpenIntent -> SystemChecks.launch(this, fix.intent, fix.fallback)
            is FixAction.RequestPermissions -> runtimePermissions.launch(fix.permissions.toTypedArray())
        }
    }
}
