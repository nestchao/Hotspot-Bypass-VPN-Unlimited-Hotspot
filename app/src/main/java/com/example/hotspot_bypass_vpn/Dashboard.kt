package com.example.hotspot_bypass_vpn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Delay, speeds, time and the delay of the last minutes, as in the laptop app. [live] is null until the service answers. */
@Composable
internal fun Dashboard(live: Live?) {
    val (time, unit) = timeText(live?.seconds ?: 0)
    val (used, usedUnit) = dataText(live?.used)
    val (month, monthUnit) = dataText(live?.month)
    val figures = listOf(
        Triple("Delay", live?.delay?.toString() ?: "–", "ms"), Triple("Download", speedText(live?.down), "Mbps"),
        Triple("Upload", speedText(live?.up), "Mbps"), Triple("Time", if (live == null) "–" else time, unit),
        Triple("Data used", used, usedUnit), Triple("This month", month, monthUnit)
    )
    val look = LocalLook.current
    AppCard {
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints {
            // Two beside each other, and more when there is room, also for large letters.
            val room = maxWidth.value / LocalConfiguration.current.fontScale
            val columns = if (room >= 780) 6 else if (room >= 400) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in figures.chunked(columns)) {
                    Row {
                        for ((name, number, unitName) in row) {
                            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                                Text(name, fontSize = 14.sp, color = look.mute)
                                Text(
                                    buildAnnotatedString {
                                        append(number)
                                        withStyle(SpanStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)) { append(" $unitName") }
                                    },
                                    fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                    style = TextStyle(fontFeatureSettings = "tnum") // digits of the same width, so that nothing jumps
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text("Delay, last 5 minutes", Modifier.weight(1f), fontSize = 13.sp, color = look.mute)
            Text("Lines at 50 and 100 ms", fontSize = 13.sp, color = look.mute)
        }
        DelayChart(live)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DelayChart(live: Live?) {
    val look = LocalLook.current
    val words = live?.delay?.let { "Delay now $it milliseconds" } ?: "No delay measured yet"
    Canvas(Modifier.fillMaxWidth().height(88.dp).semantics { contentDescription = words }) {
        val known = live?.delays.orEmpty().filter { it.ms >= 0 }
        val top = maxOf(120f, (known.maxOfOrNull { it.ms } ?: 0) * 1.08f)
        fun y(ms: Float) = size.height * (1 - ms / top)
        if (live != null) {
            fun x(at: Long) = size.width * (1 - (live.now - at).toFloat() / LiveReport.HISTORY_MS)
            for (piece in pieces(live.delays)) {
                val line = Path().apply {
                    moveTo(x(piece.first().at), y(piece.first().ms.toFloat()))
                    for (d in piece) lineTo(x(d.at), y(d.ms.toFloat()))
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(x(piece.last().at), size.height)
                    lineTo(x(piece.first().at), size.height)
                    close()
                }
                drawPath(area, look.soft)
                drawPath(line, look.acc, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        for (ms in listOf(50f, 100f)) drawLine(look.field.copy(alpha = .5f), Offset(0f, y(ms)), Offset(size.width, y(ms)), 1.dp.toPx())
    }
}

/** The devices on this phone's Wi-Fi and how much data each has used. */
@Composable
internal fun DeviceList(joined: List<Joined>) {
    val look = LocalLook.current
    AppCard {
        Text("Connected devices", Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (joined.isEmpty()) Text("None yet. Scan the QR code with the other device.", Modifier.padding(bottom = 14.dp), fontSize = 14.sp, color = look.mute)
        joined.forEachIndexed { i, device ->
            if (i > 0) Separator()
            Item(device.name ?: if (device.ip == null) "New device" else "Unnamed device", device.ip ?: "Just joined") {
                val (number, unit) = dataText(device.bytes)
                Text("$number $unit", Modifier.padding(start = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (joined.any { it.name == null && it.ip != null }) {
            Text(
                "A name shows when the newest version of this app connects on that device.",
                Modifier.padding(bottom = 14.dp), fontSize = 14.sp, lineHeight = 19.sp, color = look.mute
            )
        }
    }
}

/** The parts of the line without a gap: nothing is measured while the app is closed, and an answer can be missing. */
internal fun pieces(delays: List<Delay>): List<List<Delay>> {
    val all = mutableListOf<MutableList<Delay>>()
    var last: Delay? = null
    for (d in delays) {
        if (d.ms >= 0) {
            if (last == null || last.ms < 0 || d.at - last.at > 6_000) all += mutableListOf<Delay>()
            all.last() += d
        }
        last = d
    }
    return all
}
