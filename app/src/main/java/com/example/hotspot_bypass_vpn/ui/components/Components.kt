package com.example.hotspot_bypass_vpn.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.hotspot_bypass_vpn.R
import com.example.hotspot_bypass_vpn.core.CheckId
import com.example.hotspot_bypass_vpn.core.CheckItem
import com.example.hotspot_bypass_vpn.ui.theme.successColor
import kotlinx.coroutines.delay

/** Top bar with Back and Help; collapses as the screen scrolls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowTopBar(
    title: String,
    onBack: () -> Unit,
    onHelp: (() -> Unit)?,
    scrollBehavior: TopAppBarScrollBehavior
) {
    LargeTopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
        },
        actions = {
            if (onHelp != null) {
                IconButton(onClick = onHelp) {
                    Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = stringResource(R.string.cd_help))
                }
            }
        },
        scrollBehavior = scrollBehavior
    )
}

/** A numbered step. The number turns into a tick when [done]; [enabled] dims steps not reached yet. */
@Composable
fun StepCard(
    number: Int,
    title: String,
    done: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepBadge(number = number, done = done, enabled = enabled)
                Spacer(Modifier.width(12.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.size(12.dp))
            content()
        }
    }
}

@Composable
private fun StepBadge(number: Int, done: Boolean, enabled: Boolean) {
    val container = when {
        done -> successColor()
        enabled -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when {
        done -> MaterialTheme.colorScheme.surface
        enabled -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier.size(28.dp).background(container, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = done,
            transitionSpec = { scaleIn(spring(Spring.DampingRatioMediumBouncy)) + fadeIn() togetherWith fadeOut() },
            label = "badge"
        ) { isDone ->
            if (isDone) {
                Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.cd_done), tint = content, modifier = Modifier.size(18.dp))
            } else {
                Text("$number", color = content, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** The "Get ready" rows: a tick when a check passes, a Fix/Allow button when it does not. */
@Composable
fun ReadinessChecklist(items: List<CheckItem>, onFix: (CheckId) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item -> ChecklistRow(item, onFix) }
    }
}

@Composable
private fun ChecklistRow(item: CheckItem, onFix: (CheckId) -> Unit) {
    val (title, body) = checkText(item.id)
    val tickScale by animateFloatAsState(
        targetValue = if (item.passed) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "tick"
    )
    val stateText = stringResource(if (item.passed) R.string.cd_done else R.string.cd_not_done)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$title. $stateText" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(
                    if (item.passed) successColor().copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (item.passed || tickScale > 0f) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = successColor(),
                    modifier = Modifier.size(20.dp).scale(tickScale)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (!item.passed) {
                Text(
                    body + if (!item.required) " (" + stringResource(R.string.optional) + ")" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (!item.passed) {
            Spacer(Modifier.width(8.dp))
            val isPermission = item.id == CheckId.NEARBY_PERMISSION || item.id == CheckId.NOTIFICATIONS
            FilledTonalButton(onClick = { onFix(item.id) }) {
                Text(stringResource(if (isPermission) R.string.action_allow else R.string.action_fix))
            }
        }
    }
}

@Composable
private fun checkText(id: CheckId): Pair<String, String> = when (id) {
    CheckId.WIFI_ON -> stringResource(R.string.check_wifi_title) to stringResource(R.string.check_wifi_body)
    CheckId.BATTERY_UNRESTRICTED -> stringResource(R.string.check_battery_title) to stringResource(R.string.check_battery_body)
    CheckId.NEARBY_PERMISSION -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        stringResource(R.string.check_nearby_title) to stringResource(R.string.check_nearby_body)
    } else {
        stringResource(R.string.check_location_title) to stringResource(R.string.check_location_body)
    }
    CheckId.NOTIFICATIONS -> stringResource(R.string.check_notif_title) to stringResource(R.string.check_notif_body)
    CheckId.PRIVATE_DNS_OFF -> stringResource(R.string.check_dns_title) to stringResource(R.string.check_dns_body)
}

/** A label, a value in monospace, and a copy button that briefly shows "Copied". */
@Composable
fun CopyField(label: String, value: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
        val copyLabel = stringResource(R.string.action_copy) + " " + label
        if (copied) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = successColor(), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.copied), style = MaterialTheme.typography.labelLarge, color = successColor())
            }
        } else {
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(value))
                copied = true
            }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = copyLabel, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** A plain-words error with an optional action button. */
@Composable
fun ErrorCard(message: String, actionLabel: String?, onAction: (() -> Unit)?, onDismiss: (() -> Unit)?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            if (actionLabel != null || onDismiss != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (onDismiss != null) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_dismiss), color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                    if (actionLabel != null && onAction != null) {
                        TextButton(onClick = onAction) {
                            Text(actionLabel, color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

/** A quiet info line, used when one mode blocks the other. */
@Composable
fun InfoCard(message: String, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
