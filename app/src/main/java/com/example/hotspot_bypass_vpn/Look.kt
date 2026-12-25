package com.example.hotspot_bypass_vpn

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** The colours, with the names and values of the laptop app: desktop/frontend/style.css. */
internal class Look(
    val bg: Color, val card: Color, val round: Color, val ink: Color, val mute: Color, val line: Color, val field: Color,
    val acc: Color, val accInk: Color, val soft: Color, val warn: Color, val warnInk: Color, val warnSoft: Color,
    val panel: Color, val panelBad: Color, val panelBadMute: Color, val panelOn: Color, val roundOn: Color
)

private val LightLook = Look(
    bg = Color(0xFFF2F5FA), card = Color.White, round = Color.White, ink = Color(0xFF121A2A), mute = Color(0xFF4B5668),
    line = Color(0xFFCCD4E1), field = Color(0xFF76839A), acc = Color(0xFF1D56D8), accInk = Color.White, soft = Color(0xFFDDE8FD),
    warn = Color(0xFF9A4300), warnInk = Color.White, warnSoft = Color(0xFFFBE5D2),
    panel = Color(0xFFDCE5F4), panelBad = Color(0xFFF9D9BD), panelBadMute = Color(0xFF5A3413), panelOn = Color(0xFF1D56D8), roundOn = Color(0xFF3B6CDD)
)

private val DarkLook = Look(
    bg = Color(0xFF0D121C), card = Color(0xFF172031), round = Color(0xFF2A3650), ink = Color(0xFFE8EDF7), mute = Color(0xFFA2AEC4),
    line = Color(0xFF32405A), field = Color(0xFF6E7F9E), acc = Color(0xFF82AEFF), accInk = Color(0xFF06183A), soft = Color(0xFF1A2F57),
    warn = Color(0xFFFFB27A), warnInk = Color(0xFF2B1400), warnSoft = Color(0xFF3C2614),
    panel = Color(0xFF1A2438), panelBad = Color(0xFF4A2C12), panelBadMute = Color(0xFFF0CFB4), panelOn = Color(0xFF1B47B0), roundOn = Color(0xFF3560C4)
)

internal val LocalLook = staticCompositionLocalOf { LightLook }

@Composable
internal fun BypassVPNTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val look = if (dark) DarkLook else LightLook
    val base = if (dark) darkColorScheme() else lightColorScheme()
    // For the parts that come from the library, such as dialogs and text fields.
    val colors = base.copy(
        primary = look.acc, onPrimary = look.accInk, primaryContainer = look.soft, onPrimaryContainer = look.acc, secondary = look.mute,
        background = look.bg, onBackground = look.ink, surface = look.card, onSurface = look.ink, surfaceTint = look.card,
        surfaceVariant = look.panel, onSurfaceVariant = look.mute, outline = look.field, outlineVariant = look.line, error = look.warn, onError = look.warnInk
    )
    // Android does not follow the page's colour everywhere: the clock would be white on a light page.
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalLook provides look) {
        MaterialTheme(colorScheme = colors) {
            Surface(Modifier.fillMaxSize(), color = look.bg, contentColor = look.ink, content = content)
        }
    }
}

private fun lines(vararg paths: String): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        for (path in paths) {
            addPath(
                addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
            )
        }
    }.build()

/** The same line icons as in the laptop app: ICON in desktop/frontend/app.js. */
internal object Pic {
    private const val ROUND = "M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z"
    val net = lines(ROUND, "M3 12 h18 M12 3 c3 3 3 15 0 18 M12 3 c-3 3 -3 15 0 18")
    val phone = lines("M9.2 2.5 h5.6 a2.2 2.2 0 0 1 2.2 2.2 v14.6 a2.2 2.2 0 0 1 -2.2 2.2 h-5.6 a2.2 2.2 0 0 1 -2.2 -2.2 v-14.6 a2.2 2.2 0 0 1 2.2 -2.2 Z", "M11 18.5 h2")
    val devices = lines("M13 15.5 H4.6 V6.6 a1.6 1.6 0 0 1 1.6 -1.6 h12.3 M2 19 h11", "M17.3 8.5 h2.9 a1.3 1.3 0 0 1 1.3 1.3 v7.9 a1.3 1.3 0 0 1 -1.3 1.3 h-2.9 a1.3 1.3 0 0 1 -1.3 -1.3 v-7.9 a1.3 1.3 0 0 1 1.3 -1.3 Z")
    val play = lines(ROUND, "M10 8.5 l5.5 3.5 l-5.5 3.5 Z")
    val eye = lines("M2.5 12 S6 5.5 12 5.5 S21.5 12 21.5 12 S18 18.5 12 18.5 S2.5 12 2.5 12 Z", "M12 9 A3 3 0 1 0 12 15 A3 3 0 1 0 12 9 Z")
    val eyeOff = lines("M2.5 12 S6 5.5 12 5.5 S21.5 12 21.5 12 S18 18.5 12 18.5 S2.5 12 2.5 12 Z", "M4.5 4.500 L19.5 19.5")
    val copy = lines("M10.5 8.5 h8 a2 2 0 0 1 2 2 v8 a2 2 0 0 1 -2 2 h-8 a2 2 0 0 1 -2 -2 v-8 a2 2 0 0 1 2 -2 Z", "M15.5 8.5 v-3 a2 2 0 0 0 -2 -2 h-8 a2 2 0 0 0 -2 2 v8 a2 2 0 0 0 2 2 h3")
    val qr = lines("M4 4 h6 v6 h-6 Z", "M14 4 h6 v6 h-6 Z", "M4 14 h6 v6 h-6 Z", "M14 14 h2.5 M20 14 v2.5 M14 17.500 v2.5 h2.5 M20 20 h-0.500")
    val check = lines("M5 12.5 l4.5 4.5 L19 7.5")
    val down = lines("M12 4 v11 M7 10.5 l5 5 l5 -5 M5 20 h14")
    val back = lines("M19 12 H5 M11 6 l-6 6 l6 6")
    val settings = lines("M4 7.500 h8 M17 7.500 h3 M4 16.5 h3 M12 16.5 h8", "M14.5 5 A2.5 2.5 0 1 0 14.5 10 A2.5 2.5 0 1 0 14.5 5 Z", "M9.5 14 A2.5 2.5 0 1 0 9.5 19 A2.5 2.5 0 1 0 9.5 14 Z")
}

/** How a part of the connection is doing. As the line above a part: DOTS, or whole when OK. */
internal enum class Part { IDLE, BUSY, OK, BAD }

internal class Node(val name: String, val words: String, val icon: ImageVector, val state: Part, val before: Part = Part.IDLE)

internal enum class PanelState { IDLE, ON, BAD }

@Composable
internal fun panelColors(state: PanelState): Pair<Color, Color> {
    val look = LocalLook.current
    return when (state) {
        PanelState.IDLE -> look.panel to look.ink
        PanelState.ON -> look.panelOn to Color.White
        PanelState.BAD -> look.panelBad to look.ink
    }
}

@Composable
private fun NodeCircle(node: Node, panel: PanelState) {
    val look = LocalLook.current
    val on = panel == PanelState.ON
    val (back, front) = when {
        node.state == Part.BAD -> look.warn to look.warnInk
        node.state == Part.OK -> if (on) Color.White to Color(0xFF1D56D8) else look.acc to look.accInk
        on -> look.roundOn to Color.White
        else -> look.round to look.mute
    }
    Box(Modifier.size(52.dp).background(back, CircleShape), contentAlignment = Alignment.Center) {
        Icon(node.icon, contentDescription = null, tint = front, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun wordsColor(panel: PanelState) = when (panel) {
    PanelState.IDLE -> LocalLook.current.mute
    PanelState.ON -> Color(0xFFDCE7FF)
    PanelState.BAD -> LocalLook.current.panelBadMute
}

@Composable
private fun gapColor(gap: Part, panel: PanelState): Color {
    val look = LocalLook.current
    return when {
        gap == Part.BAD -> look.warn
        panel == PanelState.ON -> if (gap == Part.OK) Color.White else Color(0xFF8FB0F5)
        gap == Part.IDLE -> look.field
        else -> look.acc
    }
}

private fun DrawScope.gap(from: Offset, to: Offset, whole: Boolean, color: Color) {
    val width = 5.dp.toPx()
    if (whole) return drawLine(color, from, to, width, StrokeCap.Round)
    val length = (to - from).getDistance()
    val count = (length / 11.dp.toPx()).toInt().coerceIn(2, 6)
    repeat(count) { drawCircle(color, width / 2, from + (to - from) * (it / (count - 1f))) }
}

/** The way from the internet to the last device, as in the laptop app. Upright beside the page when [upright]. */
@Composable
internal fun ConnectionLine(nodes: List<Node>, panel: PanelState, upright: Boolean, modifier: Modifier = Modifier) {
    val gaps = nodes.map { gapColor(it.before, panel) }
    if (upright) {
        Column(modifier) {
            nodes.forEachIndexed { i, node ->
                if (i > 0) {
                    Box(Modifier.size(52.dp, 52.dp).drawBehind {
                        val x = size.width / 2
                        gap(Offset(x, 8.dp.toPx()), Offset(x, size.height - 8.dp.toPx()), node.before == Part.OK, gaps[i])
                    })
                }
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    NodeCircle(node, panel)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(node.name, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(node.words, fontSize = 14.sp, color = wordsColor(panel))
                    }
                }
            }
        }
        return
    }
    Row(modifier.fillMaxWidth().drawBehind {
        val each = size.width / nodes.size
        val away = 34.dp.toPx() // from the middle of a circle
        for (i in 1 until nodes.size) {
            val y = 26.dp.toPx()
            gap(Offset(each * (i - .5f) + away, y), Offset(each * (i + .5f) - away, y), nodes[i].before == Part.OK, gaps[i])
        }
    }) {
        for (node in nodes) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                NodeCircle(node, panel)
                Spacer(Modifier.height(8.dp))
                Text(node.name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(node.words, fontSize = 13.sp, lineHeight = 17.sp, color = wordsColor(panel), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun Header(title: String, text: String? = null, bad: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title, modifier = Modifier.semantics { heading() }, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
            color = if (bad) LocalLook.current.warn else LocalLook.current.ink
        )
        if (text != null) Text(text, modifier = Modifier.padding(top = 4.dp), fontSize = 16.sp, lineHeight = 22.sp, color = LocalLook.current.mute)
    }
}

@Composable
internal fun AppCard(color: Color = LocalLook.current.card, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color).padding(horizontal = 18.dp, vertical = 4.dp), content = content)
}

/** One line of a card: words on the left, something to press on the right. */
@Composable
internal fun Item(title: String, note: String? = null, end: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, fontSize = 14.sp, lineHeight = 19.sp, color = LocalLook.current.mute)
        }
        end()
    }
}

@Composable
internal fun Separator() = Box(Modifier.fillMaxWidth().height(1.dp).background(LocalLook.current.line))

@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val look = LocalLook.current
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(look.acc, look.accInk, look.acc.copy(alpha = .4f), look.accInk)
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun SecondButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val look = LocalLook.current
    OutlinedButton(
        onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, look.line), colors = ButtonDefaults.outlinedButtonColors(contentColor = look.ink)
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
internal fun LinkButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = LocalLook.current.acc, onClick: () -> Unit) {
    TextButton(onClick, modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = color), contentPadding = PaddingValues(horizontal = 8.dp)) {
        if (icon != null) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A choice between a few things, as the page names and the Wi-Fi band. [boxed] draws a frame around what can be chosen. */
@Composable
internal fun <T> Pills(
    choices: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, boxed: Boolean = false, enabled: Boolean = true,
    role: Role = Role.RadioButton, onChoose: (T) -> Unit
) {
    val look = LocalLook.current
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(if (boxed) 8.dp else 4.dp)) {
        for ((choice, label) in choices) {
            val on = choice == chosen
            Box(
                Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) look.soft else Color.Transparent)
                    .then(if (boxed) Modifier.border(if (on) 2.dp else 1.5.dp, if (on) look.acc else look.field, CircleShape) else Modifier)
                    .selectable(on, enabled = enabled, role = role) { onChoose(choice) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = (if (on) look.acc else look.mute).copy(alpha = if (enabled) 1f else .6f)
                )
            }
        }
    }
}

/** Numbered things to do, on a card. */
@Composable
internal fun Steps(steps: List<String>) {
    val look = LocalLook.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        steps.forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).background(look.acc, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = look.accInk)
                }
                Spacer(Modifier.width(14.dp))
                Text(step, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp)
            }
        }
    }
}
