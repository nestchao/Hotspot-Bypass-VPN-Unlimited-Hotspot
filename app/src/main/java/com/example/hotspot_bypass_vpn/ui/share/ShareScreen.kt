package com.example.hotspot_bypass_vpn.ui.share

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hotspot_bypass_vpn.R
import com.example.hotspot_bypass_vpn.core.CheckId
import com.example.hotspot_bypass_vpn.core.HostError
import com.example.hotspot_bypass_vpn.core.HostState
import com.example.hotspot_bypass_vpn.core.Prefs
import com.example.hotspot_bypass_vpn.core.isActive
import com.example.hotspot_bypass_vpn.ui.MainViewModel
import com.example.hotspot_bypass_vpn.ui.Screen
import com.example.hotspot_bypass_vpn.ui.components.CopyField
import com.example.hotspot_bypass_vpn.ui.components.ErrorCard
import com.example.hotspot_bypass_vpn.ui.components.FlowTopBar
import com.example.hotspot_bypass_vpn.ui.components.InfoCard
import com.example.hotspot_bypass_vpn.ui.components.ReadinessChecklist
import com.example.hotspot_bypass_vpn.ui.components.StepCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareScreen(viewModel: MainViewModel, onFix: (CheckId) -> Unit) {
    val host by viewModel.host.collectAsStateWithLifecycle()
    val client by viewModel.client.collectAsStateWithLifecycle()
    val checks by viewModel.shareChecks.collectAsStateWithLifecycle()
    val band by viewModel.band.collectAsStateWithLifecycle()

    val ready = checks.filter { it.required }.all { it.passed }
    val clientBusy = client.isActive
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            FlowTopBar(
                title = stringResource(R.string.share_title),
                onBack = { viewModel.back() },
                onHelp = { viewModel.navigate(Screen.Guide(chapter = null)) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (clientBusy) InfoCard(stringResource(R.string.conflict_vpn_on))

            val error = host as? HostState.Error
            if (error != null) {
                ErrorCard(
                    message = hostErrorText(error.reason),
                    actionLabel = if (error.reason == HostError.P2P_UNSUPPORTED) null else stringResource(R.string.action_try_again),
                    onAction = {
                        viewModel.dismissHostError()
                        viewModel.refreshChecks()
                        if (ready && !clientBusy) viewModel.startSharing()
                    },
                    onDismiss = { viewModel.dismissHostError() }
                )
            }

            AnimatedContent(
                targetState = when (host) {
                    is HostState.Sharing -> 2
                    HostState.Starting -> 1
                    else -> 0
                },
                transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
                label = "share-phase"
            ) { phase ->
                when (phase) {
                    0 -> SetupSteps(
                        checks = checks,
                        ready = ready,
                        band = band,
                        canStart = ready && !clientBusy,
                        onFix = onFix,
                        onBand = viewModel::setBand,
                        onStart = viewModel::startSharing
                    )
                    1 -> StartingCard(onStop = viewModel::stopSharing)
                    else -> (host as? HostState.Sharing)?.let { sharing ->
                        SharingCard(
                            state = sharing,
                            onStop = viewModel::stopSharing,
                            onShowMeHow = { viewModel.navigate(Screen.Guide(chapter = null)) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun hostErrorText(reason: HostError): String = stringResource(
    when (reason) {
        HostError.GROUP_FAILED -> R.string.err_host_group
        HostError.PORT_IN_USE -> R.string.err_host_port
        HostError.PROXY_FAILED -> R.string.err_host_proxy
        HostError.P2P_UNSUPPORTED -> R.string.err_host_p2p
        HostError.PERMISSION_MISSING -> R.string.err_host_permission
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupSteps(
    checks: List<com.example.hotspot_bypass_vpn.core.CheckItem>,
    ready: Boolean,
    band: Int,
    canStart: Boolean,
    onFix: (CheckId) -> Unit,
    onBand: (Int) -> Unit,
    onStart: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StepCard(number = 1, title = stringResource(R.string.step_get_ready), done = ready) {
            ReadinessChecklist(items = checks, onFix = onFix)
        }

        StepCard(number = 2, title = stringResource(R.string.step_choose_band), done = false, enabled = ready) {
            val options = listOf(
                Prefs.BAND_2_4_GHZ to stringResource(R.string.band_24),
                Prefs.BAND_5_GHZ to stringResource(R.string.band_5)
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = band == value,
                        onClick = { onBand(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
                    ) { Text(label) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.band_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        StepCard(number = 3, title = stringResource(R.string.step_start), done = false, enabled = ready) {
            Button(
                onClick = onStart,
                enabled = canStart,
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share_start), style = MaterialTheme.typography.titleMedium)
            }
            if (!ready) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.share_need_checks),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StartingCard(onStop: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.Center) {
                WifiWaves(Modifier.size(120.dp))
                CircularProgressIndicator(Modifier.size(40.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.share_starting), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onStop) { Text(stringResource(R.string.share_stop)) }
        }
    }
}

@Composable
private fun SharingCard(state: HostState.Sharing, onStop: () -> Unit, onShowMeHow: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val allText = stringResource(R.string.copy_all_text, state.ssid, state.password, state.ip, state.port)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WifiWaves(Modifier.size(48.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.sharing_title), style = MaterialTheme.typography.titleLarge)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Devices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                pluralStringResource(R.plurals.devices_connected, state.connectedDevices, state.connectedDevices),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                Spacer(Modifier.height(8.dp))
                CopyField(stringResource(R.string.label_wifi_name), state.ssid)
                CopyField(stringResource(R.string.label_password), state.password)
                CopyField(stringResource(R.string.label_proxy_ip), state.ip)
                CopyField(stringResource(R.string.label_port), state.port.toString())
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(allText)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_copy_all))
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.next_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                NumberedLine(1, stringResource(R.string.next_step_1))
                NumberedLine(2, stringResource(R.string.next_step_2))
                TextButton(onClick = onShowMeHow) { Text(stringResource(R.string.next_show_me)) }
            }
        }

        Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            Icon(Icons.Filled.Stop, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.share_stop), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun NumberedLine(number: Int, text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text("$number.", modifier = Modifier.width(24.dp), color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Three Wi-Fi arcs that pulse outward, drawn in the theme's primary color. */
@Composable
fun WifiWaves(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "waves")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "t"
    )
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height * 0.72f)
        val maxRadius = size.minDimension * 0.6f
        for (i in 0 until 3) {
            val phase = (t + i / 3f) % 1f
            val radius = maxRadius * (0.25f + 0.75f * phase)
            drawArc(
                color = color.copy(alpha = (1f - phase).coerceIn(0f, 1f)),
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = size.minDimension * 0.06f, cap = StrokeCap.Round)
            )
        }
        drawCircle(color, radius = size.minDimension * 0.05f, center = center)
    }
}
