package com.example.hotspot_bypass_vpn.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.hotspot_bypass_vpn.R
import com.example.hotspot_bypass_vpn.core.Validation
import com.example.hotspot_bypass_vpn.ui.MainViewModel
import com.example.hotspot_bypass_vpn.ui.Screen
import com.example.hotspot_bypass_vpn.ui.components.FlowTopBar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val log by viewModel.log.collectAsStateWithLifecycle()

    var ssid by rememberSaveable { mutableStateOf(viewModel.prefs.wifiSsid) }
    var password by rememberSaveable { mutableStateOf(viewModel.prefs.wifiPassword) }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var logOpen by rememberSaveable { mutableStateOf(false) }

    val errors = viewModel.checkWifiSettings(ssid, password)
    val savedText = stringResource(R.string.settings_saved)
    val restartedText = stringResource(R.string.settings_saved_restarting)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            FlowTopBar(
                title = stringResource(R.string.settings_title),
                onBack = { viewModel.back() },
                onHelp = null,
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Section(stringResource(R.string.settings_wifi_section)) {
                OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text(stringResource(R.string.field_ssid)) },
                    leadingIcon = { Icon(Icons.Filled.Wifi, contentDescription = null) },
                    isError = showErrors && errors.ssid != null,
                    supportingText = (if (showErrors) errors.ssid else null)?.let { problem ->
                        {
                            Text(
                                stringResource(
                                    when (problem) {
                                        Validation.SsidProblem.EMPTY -> R.string.ssid_err_empty
                                        Validation.SsidProblem.MISSING_PREFIX -> R.string.ssid_err_prefix
                                        Validation.SsidProblem.TOO_LONG -> R.string.ssid_err_long
                                    }
                                )
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.field_password)) },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = stringResource(
                                    if (passwordVisible) R.string.cd_hide_password else R.string.cd_show_password
                                )
                            )
                        }
                    },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = showErrors && errors.password != null,
                    supportingText = (if (showErrors) errors.password else null)?.let { problem ->
                        {
                            Text(
                                stringResource(
                                    when (problem) {
                                        Validation.PasswordProblem.TOO_SHORT -> R.string.pass_err_short
                                        Validation.PasswordProblem.TOO_LONG -> R.string.pass_err_long
                                        Validation.PasswordProblem.NOT_ASCII -> R.string.pass_err_ascii
                                    }
                                )
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        showErrors = true
                        if (errors.isValid) {
                            val restarted = viewModel.saveWifiSettings(ssid, password)
                            scope.launch { snackbar.showSnackbar(if (restarted) restartedText else savedText) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.settings_save)) }
            }

            Section(stringResource(R.string.settings_help_section)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_show_guide)) },
                    leadingContent = { Icon(Icons.Filled.PlayCircle, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                    trailingContent = {
                        TextButton(onClick = { viewModel.navigate(Screen.Guide(chapter = null)) }) {
                            Text(stringResource(R.string.home_guide_button))
                        }
                    }
                )
            }

            Section(stringResource(R.string.settings_about_section)) {
                Text(
                    stringResource(R.string.settings_version, viewModel.appVersion),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_diagnostics), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.settings_diag_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { logOpen = !logOpen }) {
                        Icon(
                            if (logOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = stringResource(R.string.settings_diagnostics)
                        )
                    }
                }
                AnimatedVisibility(visible = logOpen) {
                    DiagnosticsLog(lines = log, onClear = viewModel::clearLog)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun DiagnosticsLog(lines: List<String>, onClear: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Column(Modifier.padding(top = 8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 80.dp, max = 260.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small)
                .padding(12.dp)
        ) {
            if (lines.isEmpty()) {
                Text(stringResource(R.string.settings_diag_empty), style = MaterialTheme.typography.bodySmall)
            } else {
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    lines.asReversed().forEach { line ->
                        Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClear, enabled = lines.isNotEmpty()) {
                Text(stringResource(R.string.settings_diag_clear))
            }
            Spacer(Modifier.width(4.dp))
            TextButton(
                onClick = { clipboard.setText(AnnotatedString(lines.joinToString("\n"))) },
                enabled = lines.isNotEmpty()
            ) { Text(stringResource(R.string.settings_diag_copy)) }
        }
    }
}
