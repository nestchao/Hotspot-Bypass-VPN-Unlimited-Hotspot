package com.example.hotspot_bypass_vpn

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * In-app user guide. All text lives in string resources (values/ and
 * values-zh/) so the guide follows the phone's language.
 */
@Composable
fun UserGuideScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("bypass_vpn_prefs", Context.MODE_PRIVATE) }
    val ssid = remember { prefs.getString("wifi_ssid", "DIRECT-HotspotBypass") ?: "DIRECT-HotspotBypass" }
    val password = remember { prefs.getString("wifi_password", "87654321") ?: "87654321" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            stringResource(R.string.guide_heading),
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.guide_intro),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(16.dp))

        GuideCard(
            icon = Icons.Default.Checklist,
            title = stringResource(R.string.guide_before_title),
            steps = stringArrayResource(R.array.guide_before_items).toList(),
            numbered = false
        )

        GuideCard(
            icon = Icons.Default.CellTower,
            title = stringResource(R.string.guide_host_title),
            who = stringResource(R.string.guide_host_who),
            steps = stringArrayResource(R.array.guide_host_steps).toList(),
            tip = stringResource(R.string.guide_host_tip)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.guide_details_title),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            GuideCopyRow(stringResource(R.string.guide_label_ssid), ssid)
            GuideCopyRow(stringResource(R.string.guide_label_password), password)
            GuideCopyRow(stringResource(R.string.guide_label_ip), "192.168.49.1")
            GuideCopyRow(stringResource(R.string.guide_label_port), "8080")
        }

        GuideCard(
            icon = Icons.Default.PhoneAndroid,
            title = stringResource(R.string.guide_client_title),
            who = stringResource(R.string.guide_client_who),
            steps = stringArrayResource(R.array.guide_client_steps).toList(),
            tip = stringResource(R.string.guide_client_tip)
        )

        GuideCard(
            icon = Icons.Default.Laptop,
            title = stringResource(R.string.guide_laptop_title),
            who = stringResource(R.string.guide_laptop_who),
            steps = stringArrayResource(R.array.guide_laptop_steps).toList(),
            tip = stringResource(R.string.guide_laptop_tip)
        )

        GuideCard(
            icon = Icons.Default.SportsEsports,
            title = stringResource(R.string.guide_console_title),
            who = stringResource(R.string.guide_console_who),
            steps = stringArrayResource(R.array.guide_console_steps).toList()
        )

        GuideCard(
            icon = Icons.Default.Settings,
            title = stringResource(R.string.guide_settings_title),
            steps = stringArrayResource(R.array.guide_settings_steps).toList()
        )

        TroubleshootingCard(
            problems = stringArrayResource(R.array.guide_trouble_problems).toList(),
            fixes = stringArrayResource(R.array.guide_trouble_fixes).toList()
        )

        val guideUrl = stringResource(R.string.guide_online_url)
        OutlinedButton(
            onClick = {
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(guideUrl))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: ActivityNotFoundException) {
                    // No browser installed; nothing else to do.
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Default.OpenInBrowser, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.guide_online_button), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun GuideCard(
    icon: ImageVector,
    title: String,
    steps: List<String>,
    who: String? = null,
    tip: String? = null,
    numbered: Boolean = true,
    extra: @Composable ColumnScope.() -> Unit = {}
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            if (who != null) {
                Spacer(Modifier.height(6.dp))
                Text(who, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            steps.forEachIndexed { index, step ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Text(
                        if (numbered) "${index + 1}." else "•",
                        modifier = Modifier.width(24.dp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(step, modifier = Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            extra()
            if (tip != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Default.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tip, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun TroubleshootingCard(problems: List<String>, fixes: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.guide_trouble_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            problems.zip(fixes).forEach { (problem, fix) ->
                Spacer(Modifier.height(10.dp))
                Text(problem, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(fix, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GuideCopyRow(label: String, value: String) {
    val clipboardManager = LocalClipboardManager.current
    Row(modifier = Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            Text(
                value,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        IconButton(
            onClick = { clipboardManager.setText(AnnotatedString(value)) },
            modifier = Modifier
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f), CircleShape)
                .size(36.dp)
        ) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.guide_copy, label),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
