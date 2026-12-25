package com.example.hotspot_bypass_vpn

import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.widget.VideoView
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private class GuideStep(val title: String, val text: String, @DrawableRes val picture: Int)

private val firstSteps = listOf(
    GuideStep(
        "Start sharing",
        "On the phone with mobile data, open the Share (Host) tab and tap START SERVICE. The first time, Android asks a few " +
            "questions: tap Allow, then tap START SERVICE again.",
        R.drawable.guide_phone_1
    ),
    GuideStep(
        "Find the Wi-Fi name and password",
        "They appear on the same screen. Your password will be different from the one in the picture.",
        R.drawable.guide_phone_2
    )
)

/** The videos and pictures come from user-guide/make.sh and are part of the app: a new device has no internet yet. */
private enum class Guide(val label: String, @RawRes val video: Int, val steps: List<GuideStep>) {
    PHONE(
        "Another phone", R.raw.guide_phone, firstSteps + listOf(
            GuideStep(
                "Join that Wi-Fi on phone 2",
                "Tap Show QR code on phone 1 and scan it with phone 2. Or pick the network in Wi-Fi settings and type the password. \"No internet access\" is normal here. If Android asks, stay connected.",
                R.drawable.guide_phone_3
            ),
            GuideStep(
                "Tap START VPN on phone 2",
                "Open this app on phone 2, go to Connect (Client) and tap START VPN. The address is already filled in.",
                R.drawable.guide_phone_4
            ),
            GuideStep("Tap OK", "Android asks this only the first time.", R.drawable.guide_phone_5),
            GuideStep("Phone 2 is online", "Keep phone 1 sharing while you use it.", R.drawable.guide_phone_6)
        )
    ),
    LAPTOP(
        "A laptop", R.raw.guide_laptop, firstSteps + listOf(
            GuideStep("Open the laptop app", "Open Hotspot Bypass VPN. When Windows asks, click Yes.", R.drawable.guide_laptop_3),
            GuideStep(
                "Type the Wi-Fi name and password",
                "Copy them from this phone. You only do this the first time.",
                R.drawable.guide_laptop_4
            ),
            GuideStep("Click Connect", "The app joins this phone's Wi-Fi and starts the VPN by itself.", R.drawable.guide_laptop_5),
            GuideStep("The laptop is online", "Keep the phone sharing while you use it.", R.drawable.guide_laptop_6)
        )
    )
}

@Composable
internal fun GuideScreen(onShowInApp: () -> Unit) {
    var guide by remember { mutableStateOf(Guide.PHONE) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("What do you want to connect?", modifier = Modifier.fillMaxWidth(), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Pills(Guide.entries.map { it to it.label }, guide, Modifier.fillMaxWidth().padding(vertical = 8.dp), boxed = true) { guide = it }
        Spacer(Modifier.height(8.dp))
        key(guide) { GuideVideo(guide.video) }
        Spacer(Modifier.height(12.dp))
        MainButton("Show me which button to press", Modifier.widthIn(max = 420.dp), onClick = onShowInApp)

        guide.steps.forEachIndexed { index, step ->
            Spacer(Modifier.height(28.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(32.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${index + 1}", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Text(step.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Text(
                step.text,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Image(
                painterResource(step.picture),
                contentDescription = null, // The title and text above say the same.
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF111C1F)),
                contentScale = ContentScale.Fit
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Plays by itself and starts over at the end. A tap pauses it. */
@Composable
private fun GuideVideo(@RawRes video: Int) {
    var playing by remember { mutableStateOf(true) }
    Box(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(720f / 1000f).clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = if (playing) "Pause" else "Play") { playing = !playing },
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                VideoView(context).apply {
                    // It has no sound, so music from another app can go on.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
                    setOnPreparedListener { it.isLooping = true }
                    setOnErrorListener { _, _, _ -> true } // The pictures below show the same steps.
                    setVideoURI(Uri.parse("android.resource://${context.packageName}/$video"))
                }
            },
            update = { if (playing) it.start() else it.pause() },
            onRelease = { it.stopPlayback() }
        )
        if (!playing) {
            Icon(
                Icons.Default.PlayArrow, null, tint = Color.White,
                modifier = Modifier.size(72.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(12.dp)
            )
        }
    }
}
