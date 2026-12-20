package com.example.hotspot_bypass_vpn.ui.connect

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hotspot_bypass_vpn.R
import com.example.hotspot_bypass_vpn.core.CheckId
import com.example.hotspot_bypass_vpn.core.ClientError
import com.example.hotspot_bypass_vpn.core.ClientState
import com.example.hotspot_bypass_vpn.core.Validation
import com.example.hotspot_bypass_vpn.core.isActive
import com.example.hotspot_bypass_vpn.ui.MainViewModel
import com.example.hotspot_bypass_vpn.ui.Screen
import com.example.hotspot_bypass_vpn.ui.components.ErrorCard
import com.example.hotspot_bypass_vpn.ui.components.FlowTopBar
import com.example.hotspot_bypass_vpn.ui.components.InfoCard
import com.example.hotspot_bypass_vpn.ui.components.ReadinessChecklist
import com.example.hotspot_bypass_vpn.ui.components.StepCard
import com.example.hotspot_bypass_vpn.ui.guide.GuideChapter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    viewModel: MainViewModel,
    onFix: (CheckId) -> Unit,
    onOpenWifiSettings: () -> Unit
) {
    val client by viewModel.client.collectAsStateWithLifecycle()
    val host by viewModel.host.collectAsStateWithLifecycle()
    val checks by viewModel.connectChecks.collectAsStateWithLifecycle()
    val currentWifi by viewModel.currentWifi.collectAsStateWithLifecycle()
    val vpnDenied by viewModel.vpnDenied.collectAsStateWithLifecycle()

    var ip by rememberSaveable { mutableStateOf(viewModel.prefs.lastProxyIp) }
    var port by rememberSaveable { mutableStateOf(viewModel.prefs.lastProxyPort.toString()) }
    var showErrors by rememberSaveable { mutableStateOf(false) }

    val ipValid = Validation.isValidIpv4(ip)
    val portValid = Validation.parsePort(port) != null
    val ready = checks.filter { it.required }.all { it.passed }
    val hostBusy = host.isActive
    val running = client.isActive

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            FlowTopBar(
                title = stringResource(R.string.connect_title),
                onBack = { viewModel.back() },
                onHelp = { viewModel.navigate(Screen.Guide(chapter = GuideChapter.PHONE)) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (hostBusy) InfoCard(stringResource(R.string.conflict_sharing_on))

            val error = client as? ClientState.Error
            if (error != null || vpnDenied) {
                ErrorCard(
                    message = if (error != null) clientErrorText(error) else stringResource(R.string.err_vpn_denied),
                    actionLabel = stringResource(R.string.action_try_again),
                    onAction = {
                        viewModel.dismissClientError()
                        if (ipValid && portValid && ready && !hostBusy) viewModel.connect(ip, port)
                    },
                    onDismiss = { viewModel.dismissClientError() }
                )
            }

            AnimatedContent(
                targetState = running,
                transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
                label = "connect-phase"
            ) { isRunning ->
                if (isRunning) {
                    StatusCard(
                        state = client,
                        onReconnect = viewModel::reconnect,
                        onDisconnect = viewModel::disconnect
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StepCard(
                            number = 1,
                            title = stringResource(R.string.step_join),
                            done = currentWifi?.startsWith(Validation.SSID_PREFIX) == true
                        ) {
                            Text(stringResource(R.string.join_body), style = MaterialTheme.typography.bodyMedium)
                            currentWifi?.let {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.join_current, it), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            FilledTonalButton(onClick = onOpenWifiSettings) {
                                Text(stringResource(R.string.join_open))
                            }
                        }

                        StepCard(number = 2, title = stringResource(R.string.step_get_ready), done = ready) {
                            ReadinessChecklist(items = checks, onFix = onFix)
                        }

                        StepCard(
                            number = 3,
                            title = stringResource(R.string.step_host_address),
                            done = ipValid && portValid
                        ) {
                            Text(
                                stringResource(R.string.host_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = ip,
                                onValueChange = { ip = it.trim() },
                                label = { Text(stringResource(R.string.field_ip)) },
                                leadingIcon = { Icon(Icons.Filled.Lan, contentDescription = null) },
                                isError = showErrors && !ipValid,
                                supportingText = if (showErrors && !ipValid) {
                                    { Text(stringResource(R.string.err_ip)) }
                                } else null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            OutlinedTextField(
                                value = port,
                                onValueChange = { new -> port = new.filter(Char::isDigit).take(5) },
                                label = { Text(stringResource(R.string.field_port)) },
                                leadingIcon = { Icon(Icons.Filled.Numbers, contentDescription = null) },
                                isError = showErrors && !portValid,
                                supportingText = if (showErrors && !portValid) {
                                    { Text(stringResource(R.string.err_port)) }
                                } else null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        StepCard(number = 4, title = stringResource(R.string.step_connect), done = false, enabled = ready) {
                            Button(
                                onClick = {
                                    showErrors = true
                                    if (ipValid && portValid) viewModel.connect(ip, port)
                                },
                                enabled = ready && !hostBusy,
                                modifier = Modifier.fillMaxWidth().height(56.dp)
                            ) {
                                Icon(Icons.Filled.Link, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.connect_button), style = MaterialTheme.typography.titleMedium)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.connect_vpn_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun clientErrorText(error: ClientState.Error): String = when (error.reason) {
    ClientError.HOST_UNREACHABLE -> stringResource(R.string.err_client_unreachable, error.ip, error.port)
    ClientError.HOST_LOST -> stringResource(R.string.err_client_lost)
    ClientError.VPN_INTERFACE_FAILED -> stringResource(R.string.err_client_interface)
    ClientError.ENGINE_FAILED -> stringResource(R.string.err_client_engine)
    ClientError.REVOKED -> stringResource(R.string.err_client_revoked)
}

@Composable
private fun StatusCard(state: ClientState, onReconnect: () -> Unit, onDisconnect: () -> Unit) {
    val connected = state as? ClientState.Connected
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (connected != null) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (connected != null) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface
            )
        ) {
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                if (connected != null) {
                    Icon(Icons.Filled.VpnKey, contentDescription = null, modifier = Modifier.size(40.dp))
                } else {
                    CircularProgressIndicator(Modifier.size(40.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    val title = when (state) {
                        is ClientState.Connected -> stringResource(R.string.status_connected)
                        is ClientState.Reconnecting -> stringResource(R.string.status_reconnecting, state.attempt)
                        else -> stringResource(R.string.status_checking)
                    }
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    if (connected != null) {
                        Text(
                            stringResource(R.string.status_connected_body, connected.ip, connected.port),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onReconnect,
            enabled = state is ClientState.Connected || state is ClientState.Reconnecting,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_reconnect))
        }
        Button(
            onClick = onDisconnect,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            Icon(Icons.Filled.LinkOff, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_disconnect), style = MaterialTheme.typography.titleMedium)
        }
    }
}
