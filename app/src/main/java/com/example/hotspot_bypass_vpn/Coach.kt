package com.example.hotspot_bypass_vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** What the first-time guide helps with. It is kept until its last step is done or the user closes it. */
internal enum class CoachPath { ASK, SHARE, CONNECT, DONE }

/** One card of the first-time guide. Each one sits right above the thing it is about. */
internal enum class CoachStep(val count: String, val title: String, val text: String, val pointsDown: Boolean = true) {
    HOST_START("1 of 2", "Press this button to start", "If Android asks a question, tap Allow, then press the button again."),
    HOST_DETAILS("2 of 2", "Use this on the other device", "Join this Wi-Fi: scan the QR code, or type the name and password. Then open this app there and choose Connect."),
    CLIENT_WIFI("1 of 2", "First, join the other phone's Wi-Fi", "Scan the QR code on the other phone, or type its password. \"No internet\" is normal: stay connected and come back here.", pointsDown = false),
    CLIENT_START("2 of 2", "Press this button to start", "The address is already filled in. If Android asks about a VPN connection, tap OK."),
    CLIENT_DONE("Done", "The VPN is on", "Open a website to check it. The other phone has to keep sharing while you use it.", pointsDown = false)
}

/** The card to show now, or null when none fits what the app is doing. */
internal fun coachStep(
    path: CoachPath, hostRunning: Boolean, detailsShown: Boolean, vpnRunning: Boolean, vpnReady: Boolean, onHostWifi: Boolean
): CoachStep? = when (path) {
    CoachPath.ASK, CoachPath.DONE -> null
    CoachPath.SHARE -> when {
        vpnRunning -> null
        !hostRunning -> CoachStep.HOST_START
        detailsShown -> CoachStep.HOST_DETAILS
        else -> null // Still starting.
    }
    CoachPath.CONNECT -> when {
        hostRunning -> null
        vpnRunning -> if (vpnReady) CoachStep.CLIENT_DONE else null
        onHostWifi -> CoachStep.CLIENT_START
        else -> CoachStep.CLIENT_WIFI
    }
}

private fun coachPrefs(context: Context) = context.getSharedPreferences("coach", Context.MODE_PRIVATE)

internal fun loadCoachPath(context: Context): CoachPath {
    val saved = coachPrefs(context).getString("path", null)
    return CoachPath.entries.find { it.name == saved } ?: CoachPath.ASK
}

internal fun saveCoachPath(context: Context, path: CoachPath) = coachPrefs(context).edit().putString("path", path.name).apply()

/** Whether this device is on the Wi-Fi of a sharing phone: Android gives that network the addresses 192.168.49.x. */
internal fun isOnHostWifi(context: Context): Boolean {
    val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    @Suppress("DEPRECATION")
    return connectivity.allNetworks.any { network ->
        connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
            connectivity.getLinkProperties(network)?.linkAddresses.orEmpty()
                .any { it.address.hostAddress?.startsWith("192.168.49.") == true }
    }
}

/** The first question, because the two phones need different buttons. */
@Composable
internal fun CoachQuestion(onAnswer: (CoachPath) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(CoachPath.DONE) },
        title = { Text("Which phone is this?", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("I'll show you which button to press.")
                Spacer(Modifier.height(16.dp))
                CoachAnswer("It has internet", "Share it with my other devices") { onAnswer(CoachPath.SHARE) }
                Spacer(Modifier.height(8.dp))
                CoachAnswer("It needs internet", "Connect it to the phone that is sharing") { onAnswer(CoachPath.CONNECT) }
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(CoachPath.DONE) }) { Text("SKIP") } }
    )
}

@Composable
private fun CoachAnswer(title: String, text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary), contentPadding = PaddingValues(14.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val CoachYellow = Color(0xFFFFC24B)
private val CoachArrow = Color(0xFF9A6200) // the yellow is too pale on a light page
private val CoachInk = Color(0xFF1C1B1F)

/** Shows [step] above [content], scrolls both into view and draws a frame around what to press. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CoachTarget(
    step: CoachStep?, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit
) {
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(step) {
        if (step == null) return@LaunchedEffect
        delay(400) // Until the screen around it has its final size.
        intoView.bringIntoView()
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(intoView)) {
        if (step != null) {
            Card(
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CoachYellow, contentColor = CoachInk)
            ) {
                Column(Modifier.padding(start = 16.dp, bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(step.count, modifier = Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close the guide") }
                    }
                    Text(step.title, modifier = Modifier.padding(end = 16.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(step.text, modifier = Modifier.padding(top = 4.dp, end = 16.dp), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
                }
            }
            if (step.pointsDown) {
                Icon(
                    Icons.Default.ArrowDownward, contentDescription = null, tint = if (LocalLook.current.bg.luminance() > .5f) CoachArrow else CoachYellow,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp).size(32.dp)
                )
            } else {
                Spacer(Modifier.height(12.dp))
            }
        }
        if (step?.pointsDown == true) {
            // Blinks a few times and then stays: an endless animation keeps the processor busy.
            val strength = remember(step) { Animatable(1f) }
            LaunchedEffect(step) {
                repeat(4) {
                    strength.animateTo(0.25f, tween(700))
                    strength.animateTo(1f, tween(700))
                }
            }
            val frame = Modifier.drawBehind {
                val width = 3.dp.toPx()
                drawRoundRect(
                    color = CoachYellow, alpha = strength.value, style = Stroke(width),
                    topLeft = Offset(width / 2, width / 2), size = Size(size.width - width, size.height - width),
                    cornerRadius = CornerRadius(20.dp.toPx())
                )
            }
            Box(frame.padding(6.dp)) { content() }
        } else {
            content()
        }
    }
}

/** A button on the yellow card. */
@Composable
internal fun CoachButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = CoachInk, contentColor = Color.White)
    ) { Text(text, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}
