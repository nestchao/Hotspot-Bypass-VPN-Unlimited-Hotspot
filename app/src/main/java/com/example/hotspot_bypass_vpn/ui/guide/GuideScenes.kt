package com.example.hotspot_bypass_vpn.ui.guide

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import com.example.hotspot_bypass_vpn.R
import com.example.hotspot_bypass_vpn.core.Prefs
import com.example.hotspot_bypass_vpn.ui.theme.successColor
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * The guide's pictures, drawn with Compose Canvas so the APK needs no video files and the
 * pictures follow the theme's colors. Each scene is a function of one clock value t in [0, 1)
 * that loops; pausing the guide freezes t.
 */

private const val SCENE_LOOP_MS = 5_000

/** Theme colors the scenes use, read once per composition. */
private class SceneColors(
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentContainer: Color,
    val device: Color,
    val screen: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val success: Color,
    val dim: Color
)

/** Words drawn inside the pictures, from string resources so they can be translated. */
private class SceneWords(
    val share: String,
    val useOther: String,
    val wifiName: String,
    val password: String,
    val copied: String,
    val start: String,
    val ok: String,
    val connect: String,
    val connected: String,
    val vpnRequest: String,
    val plugged: String,
    val battery: String,
    val dns: String,
    val phoneIp: String,
    val port: String
)

/** A looping 0..1 clock that stops (keeps its value) while [playing] is false. */
@Composable
private fun rememberSceneClock(playing: Boolean): Float {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        while (playing) {
            val remaining = ((1f - clock.value) * SCENE_LOOP_MS).toInt().coerceAtLeast(1)
            clock.animateTo(1f, tween(remaining, easing = LinearEasing))
            clock.snapTo(0f)
        }
    }
    return clock.value
}

@Composable
fun GuideSceneView(scene: GuideScene, chapter: GuideChapter, playing: Boolean, modifier: Modifier = Modifier) {
    val t = rememberSceneClock(playing)
    val scheme = MaterialTheme.colorScheme
    val colors = SceneColors(
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        accent = scheme.tertiary,
        accentContainer = scheme.tertiaryContainer,
        device = scheme.onSurface,
        screen = scheme.surfaceContainerHighest,
        ink = scheme.onSurface,
        muted = scheme.onSurfaceVariant,
        line = scheme.outline,
        success = successColor(),
        dim = scheme.scrim.copy(alpha = 0.35f)
    )
    val words = SceneWords(
        share = stringResource(R.string.home_share_title),
        useOther = stringResource(R.string.home_connect_title),
        wifiName = stringResource(R.string.label_wifi_name),
        password = stringResource(R.string.label_password),
        copied = stringResource(R.string.copied),
        start = stringResource(R.string.guide_art_start),
        ok = stringResource(R.string.guide_art_ok),
        connect = stringResource(R.string.guide_art_connect),
        connected = stringResource(R.string.guide_art_connected),
        vpnRequest = stringResource(R.string.guide_art_vpn_request),
        plugged = stringResource(R.string.guide_art_plugged),
        battery = stringResource(R.string.guide_art_battery),
        dns = stringResource(R.string.guide_art_dns),
        phoneIp = stringResource(R.string.guide_art_phone_ip),
        port = stringResource(R.string.label_port)
    )
    val measurer = rememberTextMeasurer()

    Canvas(modifier) {
        // Every scene is drawn in a centered square of side s.
        val s = min(size.width, size.height)
        translate(left = (size.width - s) / 2f, top = (size.height - s) / 2f) {
            val p = Painter(this, measurer, colors, s)
            when (scene) {
                GuideScene.HOST_TAP -> p.hostTap(t, words)
                GuideScene.COPY -> p.copyDetails(t, words)
                GuideScene.LAPTOP_JOIN -> p.laptopJoin(t)
                GuideScene.LAPTOP_APP -> p.laptopApp(t, words)
                GuideScene.PHONE_JOIN -> p.phoneJoin(t, words)
                GuideScene.PHONE_VPN -> p.phoneVpn(t, words)
                GuideScene.FLOW -> p.dataFlow(t, chapter)
                GuideScene.TIPS -> p.tips(t, words)
            }
        }
    }
}

// ---- Timing helpers ----

/** 0 before [start], 1 after [end], linear in between. */
private fun seg(t: Float, start: Float, end: Float): Float = ((t - start) / (end - start)).coerceIn(0f, 1f)

private fun smooth(x: Float): Float = x * x * (3f - 2f * x)

/** 1 while t is inside [start, end) with short fades at both ends. */
private fun window(t: Float, start: Float, end: Float, fade: Float = 0.04f): Float =
    min(seg(t, start, start + fade), 1f - seg(t, end - fade, end))

/** Small helper that holds the draw scope and shared style for one frame. */
private class Painter(
    val scope: DrawScope,
    val measurer: TextMeasurer,
    val c: SceneColors,
    val s: Float
) {
    private val stroke = s * 0.012f

    // ---- Primitives ----

    fun text(
        value: String,
        center: Offset,
        sizeFraction: Float,
        color: Color,
        maxWidth: Float = s * 0.9f,
        bold: Boolean = false,
        mono: Boolean = false,
        alpha: Float = 1f
    ) = with(scope) {
        if (alpha <= 0f) return@with
        val style = TextStyle(
            fontSize = (s * sizeFraction).toSp(),
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            textAlign = TextAlign.Center
        )
        val layout = measurer.measure(
            AnnotatedString(value),
            style = style,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            constraints = Constraints(maxWidth = max(1, maxWidth.toInt()))
        )
        drawText(
            layout,
            color = color,
            topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
            alpha = alpha.coerceIn(0f, 1f)
        )
    }

    /** A phone body; returns the screen's top-left and size. */
    fun phone(center: Offset, w: Float, h: Float, accent: Boolean = false): Pair<Offset, Size> = with(scope) {
        val topLeft = Offset(center.x - w / 2f, center.y - h / 2f)
        drawRoundRect(
            color = if (accent) c.accent else c.device,
            topLeft = topLeft,
            size = Size(w, h),
            cornerRadius = CornerRadius(w * 0.16f)
        )
        val inset = w * 0.06f
        val screenTop = topLeft + Offset(inset, inset * 1.6f)
        val screenSize = Size(w - inset * 2, h - inset * 3.2f)
        drawRoundRect(c.screen, screenTop, screenSize, CornerRadius(w * 0.1f))
        screenTop to screenSize
    }

    /** A laptop; returns the screen's top-left and size. */
    fun laptop(center: Offset, w: Float): Pair<Offset, Size> = with(scope) {
        val h = w * 0.62f
        val topLeft = Offset(center.x - w / 2f, center.y - h / 2f)
        drawRoundRect(c.device, topLeft, Size(w, h), CornerRadius(w * 0.04f))
        val inset = w * 0.035f
        val screenTop = topLeft + Offset(inset, inset)
        val screenSize = Size(w - inset * 2, h - inset * 2)
        drawRoundRect(c.screen, screenTop, screenSize, CornerRadius(w * 0.02f))
        val base = Path().apply {
            moveTo(topLeft.x - w * 0.08f, topLeft.y + h + w * 0.07f)
            lineTo(topLeft.x + w * 1.08f, topLeft.y + h + w * 0.07f)
            lineTo(topLeft.x + w, topLeft.y + h)
            lineTo(topLeft.x, topLeft.y + h)
            close()
        }
        drawPath(base, c.device)
        screenTop to screenSize
    }

    /** Touch point: a dot that shrinks while pressing, with a ripple ring after the press. */
    fun touch(at: Offset, pressed: Float, ripple: Float, alpha: Float = 1f) = with(scope) {
        if (alpha <= 0f) return@with
        val r = s * 0.035f * (1f - 0.25f * pressed)
        drawCircle(c.ink.copy(alpha = 0.35f * alpha), r, at)
        drawCircle(c.ink.copy(alpha = 0.7f * alpha), r, at, style = Stroke(stroke * 0.6f))
        if (ripple in 0.001f..0.999f) {
            drawCircle(
                c.primary.copy(alpha = (1f - ripple) * 0.6f * alpha),
                r + s * 0.08f * ripple,
                at,
                style = Stroke(stroke)
            )
        }
    }

    fun button(topLeft: Offset, size: Size, label: String, pressed: Float, color: Color = c.primary, textColor: Color = c.onPrimary) =
        with(scope) {
            val fill = lerpColor(color, c.ink, 0.25f * pressed)
            drawRoundRect(fill, topLeft, size, CornerRadius(size.height / 2f))
            text(label, topLeft + Offset(size.width / 2f, size.height / 2f), 0.04f, textColor, maxWidth = size.width * 0.92f, bold = true)
        }

    fun check(center: Offset, radius: Float, progress: Float, color: Color = c.success) = with(scope) {
        if (progress <= 0f) return@with
        drawCircle(color.copy(alpha = 0.18f * progress), radius, center)
        val a = center + Offset(-radius * 0.45f, 0f)
        val b = center + Offset(-radius * 0.1f, radius * 0.35f)
        val e = center + Offset(radius * 0.5f, -radius * 0.35f)
        val first = seg(progress, 0f, 0.4f)
        val second = seg(progress, 0.4f, 1f)
        drawLine(color, a, lerp(a, b, first), stroke * 1.2f, StrokeCap.Round)
        if (second > 0f) drawLine(color, b, lerp(b, e, second), stroke * 1.2f, StrokeCap.Round)
    }

    /** Wi-Fi arcs above [origin]; [t] moves them outward and fades them. */
    fun wifiWaves(origin: Offset, maxRadius: Float, t: Float, color: Color = c.primary, alpha: Float = 1f) = with(scope) {
        if (alpha <= 0f) return@with
        for (i in 0 until 3) {
            val phase = (t + i / 3f) % 1f
            val r = maxRadius * (0.25f + 0.75f * phase)
            drawArc(
                color = color.copy(alpha = (1f - phase) * alpha),
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(origin.x - r, origin.y - r),
                size = Size(r * 2, r * 2),
                style = Stroke(stroke * 1.3f, cap = StrokeCap.Round)
            )
        }
    }

    /** A static Wi-Fi symbol. */
    fun wifiIcon(center: Offset, r: Float, color: Color) = with(scope) {
        for (i in 1..3) {
            val rr = r * i / 3f
            drawArc(
                color, 225f, 90f, false,
                topLeft = Offset(center.x - rr, center.y + r * 0.35f - rr),
                size = Size(rr * 2, rr * 2),
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        drawCircle(color, stroke * 0.9f, center + Offset(0f, r * 0.35f))
    }

    fun copyIcon(center: Offset, r: Float, color: Color) = with(scope) {
        val w = r * 1.1f
        drawRoundRect(color, center + Offset(-w * 0.35f, -w * 0.6f), Size(w, w * 1.15f), CornerRadius(w * 0.15f), style = Stroke(stroke * 0.8f))
        drawRoundRect(color, center + Offset(-w * 0.75f, -w * 0.3f), Size(w, w * 1.15f), CornerRadius(w * 0.15f), style = Stroke(stroke * 0.8f))
    }

    fun key(center: Offset, r: Float, color: Color) = with(scope) {
        drawCircle(color, r * 0.45f, center + Offset(-r * 0.5f, 0f), style = Stroke(stroke))
        drawLine(color, center + Offset(-r * 0.05f, 0f), center + Offset(r, 0f), stroke, StrokeCap.Round)
        drawLine(color, center + Offset(r * 0.75f, 0f), center + Offset(r * 0.75f, r * 0.35f), stroke, StrokeCap.Round)
    }

    fun tower(baseCenter: Offset, h: Float, t: Float) = with(scope) {
        val top = baseCenter + Offset(0f, -h)
        drawLine(c.device, top, baseCenter + Offset(-h * 0.3f, 0f), stroke, StrokeCap.Round)
        drawLine(c.device, top, baseCenter + Offset(h * 0.3f, 0f), stroke, StrokeCap.Round)
        drawLine(c.device, baseCenter + Offset(-h * 0.2f, -h * 0.33f), baseCenter + Offset(h * 0.2f, -h * 0.33f), stroke * 0.8f)
        drawLine(c.device, baseCenter + Offset(-h * 0.1f, -h * 0.66f), baseCenter + Offset(h * 0.1f, -h * 0.66f), stroke * 0.8f)
        drawCircle(c.primary, stroke * 1.4f, top)
        for (i in 1..2) {
            val r = h * 0.18f * i * (0.9f + 0.1f * sin(t * 2f * PI.toFloat()))
            drawArc(c.primary.copy(alpha = 0.7f), -40f, 80f, false, Offset(top.x - r, top.y - r), Size(r * 2, r * 2), style = Stroke(stroke * 0.8f, cap = StrokeCap.Round))
            drawArc(c.primary.copy(alpha = 0.7f), 140f, 80f, false, Offset(top.x - r, top.y - r), Size(r * 2, r * 2), style = Stroke(stroke * 0.8f, cap = StrokeCap.Round))
        }
    }

    fun globe(center: Offset, r: Float) = with(scope) {
        drawCircle(c.primary.copy(alpha = 0.15f), r, center)
        drawCircle(c.primary, r, center, style = Stroke(stroke))
        drawOval(c.primary, Offset(center.x - r * 0.45f, center.y - r), Size(r * 0.9f, r * 2), style = Stroke(stroke * 0.8f))
        drawLine(c.primary, center + Offset(-r, 0f), center + Offset(r, 0f), stroke * 0.8f)
        drawLine(c.primary, center + Offset(-r * 0.85f, -r * 0.5f), center + Offset(r * 0.85f, -r * 0.5f), stroke * 0.6f)
        drawLine(c.primary, center + Offset(-r * 0.85f, r * 0.5f), center + Offset(r * 0.85f, r * 0.5f), stroke * 0.6f)
    }

    fun toggle(center: Offset, w: Float, on: Float) = with(scope) {
        val h = w * 0.55f
        val track = lerpColor(c.line.copy(alpha = 0.4f), c.success, on)
        drawRoundRect(track, center + Offset(-w / 2f, -h / 2f), Size(w, h), CornerRadius(h / 2f))
        val x = center.x - w / 2f + h / 2f + (w - h) * on
        drawCircle(Color.White, h * 0.38f, Offset(x, center.y))
    }

    fun dashedLine(from: Offset, to: Offset, progress: Float, phase: Float, color: Color = c.line) = with(scope) {
        if (progress <= 0f) return@with
        drawLine(
            color,
            from,
            lerp(from, to, progress),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.025f, s * 0.02f), -phase * s * 0.09f)
        )
    }

    fun cursor(tip: Offset, pressed: Float) = with(scope) {
        val k = s * 0.05f * (1f - 0.15f * pressed)
        val path = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(tip.x, tip.y + k * 1.4f)
            lineTo(tip.x + k * 0.38f, tip.y + k * 1.05f)
            lineTo(tip.x + k * 0.7f, tip.y + k * 1.6f)
            lineTo(tip.x + k * 0.9f, tip.y + k * 1.5f)
            lineTo(tip.x + k * 0.62f, tip.y + k * 0.98f)
            lineTo(tip.x + k * 1.05f, tip.y + k * 0.98f)
            close()
        }
        drawPath(path, Color.White)
        drawPath(path, Color.Black, style = Stroke(stroke * 0.5f))
    }

    // ---- Scenes ----

    /** Host phone: tap "Share my internet", checklist ticks, Wi-Fi waves go out. */
    fun hostTap(t: Float, words: SceneWords) = with(scope) {
        val center = Offset(s * 0.5f, s * 0.52f)
        val (screenTop, screenSize) = phone(center, s * 0.42f, s * 0.8f)
        val buttonTop = screenTop + Offset(screenSize.width * 0.08f, screenSize.height * 0.12f)
        val buttonSize = Size(screenSize.width * 0.84f, screenSize.height * 0.13f)
        val buttonCenter = buttonTop + Offset(buttonSize.width / 2f, buttonSize.height / 2f)

        val press = window(t, 0.22f, 0.32f)
        button(buttonTop, buttonSize, words.share, press)

        // Checklist rows appear after the tap and tick one by one.
        val rowsAlpha = seg(t, 0.3f, 0.36f)
        for (i in 0 until 3) {
            val y = screenTop.y + screenSize.height * (0.4f + i * 0.13f)
            val rowLeft = screenTop.x + screenSize.width * 0.12f
            drawRoundRect(
                c.line.copy(alpha = 0.35f * rowsAlpha),
                Offset(rowLeft + screenSize.width * 0.2f, y - screenSize.height * 0.02f),
                Size(screenSize.width * 0.5f, screenSize.height * 0.04f),
                CornerRadius(screenSize.height * 0.02f)
            )
            val tick = seg(t, 0.38f + i * 0.08f, 0.46f + i * 0.08f)
            drawCircle(c.line.copy(alpha = 0.4f * rowsAlpha), screenSize.width * 0.07f, Offset(rowLeft + screenSize.width * 0.07f, y), style = Stroke(stroke * 0.6f))
            check(Offset(rowLeft + screenSize.width * 0.07f, y), screenSize.width * 0.07f, tick)
        }

        // Waves from the top of the phone once sharing is on.
        val wavesOn = seg(t, 0.66f, 0.72f)
        wifiWaves(Offset(center.x, screenTop.y - s * 0.02f), s * 0.28f, (t * 2f) % 1f, alpha = wavesOn)

        // Finger moves in, taps, then leaves.
        val start = Offset(s * 0.85f, s * 0.95f)
        val approach = smooth(seg(t, 0.02f, 0.22f))
        val leave = smooth(seg(t, 0.34f, 0.5f))
        val pos = lerp(lerp(start, buttonCenter, approach), start, leave)
        touch(pos, pressed = press, ripple = seg(t, 0.27f, 0.45f), alpha = 1f - seg(t, 0.45f, 0.5f))
    }

    /** Sharing card with Wi-Fi name and password; the copy buttons get tapped. */
    fun copyDetails(t: Float, words: SceneWords) = with(scope) {
        val center = Offset(s * 0.5f, s * 0.5f)
        val (screenTop, screenSize) = phone(center, s * 0.46f, s * 0.86f)
        val cardTop = screenTop + Offset(screenSize.width * 0.06f, screenSize.height * 0.16f)
        val cardSize = Size(screenSize.width * 0.88f, screenSize.height * 0.5f)
        drawRoundRect(c.primary.copy(alpha = 0.18f), cardTop, cardSize, CornerRadius(screenSize.width * 0.06f))
        wifiWaves(cardTop + Offset(cardSize.width * 0.14f, cardSize.height * 0.2f), cardSize.width * 0.12f, (t * 1.5f) % 1f)

        val rows = listOf(
            words.wifiName to Prefs.DEFAULT_SSID,
            words.password to Prefs.DEFAULT_PASSWORD
        )
        rows.forEachIndexed { i, (label, value) ->
            val rowY = cardTop.y + cardSize.height * (0.42f + i * 0.3f)
            val textX = cardTop.x + cardSize.width * 0.42f
            text(label, Offset(textX, rowY - cardSize.height * 0.07f), 0.026f, c.muted, maxWidth = cardSize.width * 0.75f)
            text(value, Offset(textX, rowY + cardSize.height * 0.05f), 0.03f, c.ink, maxWidth = cardSize.width * 0.75f, bold = true, mono = true)

            val iconCenter = Offset(cardTop.x + cardSize.width * 0.87f, rowY)
            val tapAt = 0.25f + i * 0.35f
            val copiedAlpha = window(t, tapAt + 0.04f, tapAt + 0.28f)
            if (copiedAlpha < 1f) copyIcon(iconCenter, cardSize.width * 0.06f, c.primary.copy(alpha = 1f - copiedAlpha))
            check(iconCenter, cardSize.width * 0.06f, copiedAlpha)
        }

        // "Copied" chip at the bottom of the screen.
        val chip = max(window(t, 0.29f, 0.53f), window(t, 0.64f, 0.88f))
        if (chip > 0f) {
            val chipSize = Size(screenSize.width * 0.6f, screenSize.height * 0.08f)
            val chipTop = Offset(center.x - chipSize.width / 2f, screenTop.y + screenSize.height * 0.82f)
            drawRoundRect(c.ink.copy(alpha = 0.85f * chip), chipTop, chipSize, CornerRadius(chipSize.height / 2f))
            text(words.copied, chipTop + Offset(chipSize.width / 2f, chipSize.height / 2f), 0.03f, c.screen, alpha = chip)
        }

        // Finger taps the first copy button, then the second.
        val icon1 = Offset(cardTop.x + cardSize.width * 0.87f, cardTop.y + cardSize.height * 0.42f)
        val icon2 = Offset(cardTop.x + cardSize.width * 0.87f, cardTop.y + cardSize.height * 0.72f)
        val rest = Offset(s * 0.85f, s * 0.95f)
        val pos = when {
            t < 0.25f -> lerp(rest, icon1, smooth(seg(t, 0.05f, 0.23f)))
            t < 0.6f -> lerp(icon1, icon2, smooth(seg(t, 0.4f, 0.58f)))
            else -> lerp(icon2, rest, smooth(seg(t, 0.68f, 0.85f)))
        }
        val press = max(window(t, 0.23f, 0.3f), window(t, 0.58f, 0.65f))
        touch(pos, press, max(seg(t, 0.26f, 0.4f) * (1f - seg(t, 0.4f, 0.41f)), seg(t, 0.61f, 0.75f)))
    }

    /** Laptop joins the phone's Wi-Fi: a dashed line connects them. */
    fun laptopJoin(t: Float) = with(scope) {
        val (laptopScreenTop, laptopScreenSize) = laptop(Offset(s * 0.3f, s * 0.5f), s * 0.44f)
        val phoneCenter = Offset(s * 0.8f, s * 0.5f)
        phone(phoneCenter, s * 0.18f, s * 0.34f)
        wifiWaves(phoneCenter + Offset(0f, -s * 0.2f), s * 0.12f, (t * 2f) % 1f)

        val joined = seg(t, 0.62f, 0.7f)
        val iconCenter = laptopScreenTop + Offset(laptopScreenSize.width / 2f, laptopScreenSize.height * 0.42f)
        wifiIcon(iconCenter, laptopScreenSize.height * 0.28f, lerpColor(c.muted, c.success, joined))
        text(Prefs.DEFAULT_SSID, iconCenter + Offset(0f, laptopScreenSize.height * 0.36f), 0.026f, c.ink, maxWidth = laptopScreenSize.width * 0.95f, mono = true)
        check(iconCenter + Offset(laptopScreenSize.width * 0.28f, -laptopScreenSize.height * 0.12f), laptopScreenSize.height * 0.1f, seg(t, 0.68f, 0.8f))

        val from = Offset(s * 0.53f, s * 0.5f)
        val to = Offset(s * 0.7f, s * 0.5f)
        dashedLine(from, to, smooth(seg(t, 0.15f, 0.6f)), t * 4f, lerpColor(c.line, c.success, joined))
    }

    /** Desktop app: fields already filled, cursor clicks START, status turns Connected. */
    fun laptopApp(t: Float, words: SceneWords) = with(scope) {
        val (screenTop, screenSize) = laptop(Offset(s * 0.5f, s * 0.45f), s * 0.82f)
        val pad = screenSize.width * 0.06f
        val fieldW = screenSize.width * 0.4f
        val fieldH = screenSize.height * 0.16f
        val labels = listOf(words.phoneIp to "192.168.49.1", words.port to "8080")
        labels.forEachIndexed { i, (label, value) ->
            val left = screenTop.x + pad + i * (fieldW + pad)
            val top = screenTop.y + screenSize.height * 0.22f
            text(label, Offset(left + fieldW / 2f, top - fieldH * 0.45f), 0.026f, c.muted, maxWidth = fieldW)
            drawRoundRect(c.line, Offset(left, top), Size(fieldW, fieldH), CornerRadius(fieldH * 0.25f), style = Stroke(stroke * 0.7f))
            text(value, Offset(left + fieldW / 2f, top + fieldH / 2f), 0.03f, c.ink, maxWidth = fieldW * 0.95f, mono = true)
        }

        val buttonSize = Size(screenSize.width * 0.36f, screenSize.height * 0.16f)
        val buttonTop = Offset(screenTop.x + (screenSize.width - buttonSize.width) / 2f, screenTop.y + screenSize.height * 0.52f)
        val press = window(t, 0.38f, 0.46f)
        button(buttonTop, buttonSize, words.start, press)

        val connected = seg(t, 0.5f, 0.56f)
        val statusCenter = Offset(screenTop.x + screenSize.width / 2f, screenTop.y + screenSize.height * 0.84f)
        drawCircle(c.success.copy(alpha = connected), screenSize.height * 0.035f, statusCenter + Offset(-screenSize.width * 0.14f, 0f))
        text(words.connected, statusCenter + Offset(screenSize.width * 0.03f, 0f), 0.032f, c.success, alpha = connected, bold = true)

        val buttonCenter = buttonTop + Offset(buttonSize.width * 0.6f, buttonSize.height * 0.6f)
        val rest = Offset(s * 0.88f, s * 0.86f)
        val pos = lerp(lerp(rest, buttonCenter, smooth(seg(t, 0.08f, 0.36f))), rest, smooth(seg(t, 0.62f, 0.85f)))
        cursor(pos, press)
    }

    /** Second phone: opens "Use another phone's internet", then joins the DIRECT- Wi-Fi. */
    fun phoneJoin(t: Float, words: SceneWords) = with(scope) {
        val center = Offset(s * 0.5f, s * 0.5f)
        val (screenTop, screenSize) = phone(center, s * 0.44f, s * 0.84f, accent = true)
        val listMode = seg(t, 0.42f, 0.5f)
        val cardW = screenSize.width * 0.84f
        val cardH = screenSize.height * 0.18f
        val left = screenTop.x + (screenSize.width - cardW) / 2f
        val firstTop = screenTop.y + screenSize.height * 0.2f
        val secondTop = firstTop + cardH * 1.3f
        val pressCard = window(t, 0.25f, 0.34f)

        if (listMode < 1f) {
            val a = 1f - listMode
            drawRoundRect(c.primary.copy(alpha = 0.2f * a), Offset(left, firstTop), Size(cardW, cardH), CornerRadius(cardH * 0.25f))
            text(words.share, Offset(left + cardW / 2f, firstTop + cardH / 2f), 0.03f, c.ink, maxWidth = cardW * 0.9f, alpha = a)
            drawRoundRect(
                lerpColor(c.accentContainer, c.accent, 0.5f * pressCard).copy(alpha = a),
                Offset(left, secondTop), Size(cardW, cardH), CornerRadius(cardH * 0.25f)
            )
            text(words.useOther, Offset(left + cardW / 2f, secondTop + cardH / 2f), 0.03f, c.ink, maxWidth = cardW * 0.9f, bold = true, alpha = a)
        }
        if (listMode > 0f) {
            val rowTop = firstTop
            val pressRow = window(t, 0.62f, 0.7f)
            drawRoundRect(
                lerpColor(c.screen, c.primary.copy(alpha = 0.25f), 0.6f + 0.4f * pressRow).copy(alpha = listMode),
                Offset(left, rowTop), Size(cardW, cardH), CornerRadius(cardH * 0.25f)
            )
            wifiIcon(Offset(left + cardW * 0.13f, rowTop + cardH * 0.45f), cardH * 0.32f, c.primary.copy(alpha = listMode))
            text(Prefs.DEFAULT_SSID, Offset(left + cardW * 0.58f, rowTop + cardH / 2f), 0.026f, c.ink, maxWidth = cardW * 0.7f, mono = true, alpha = listMode)
            check(Offset(left + cardW * 0.5f, rowTop + cardH * 1.9f), cardH * 0.35f, seg(t, 0.72f, 0.84f))
        }

        val second = Offset(left + cardW / 2f, secondTop + cardH / 2f)
        val row = Offset(left + cardW * 0.6f, firstTop + cardH / 2f)
        val rest = Offset(s * 0.86f, s * 0.96f)
        val pos = when {
            t < 0.42f -> lerp(rest, second, smooth(seg(t, 0.05f, 0.25f)))
            else -> lerp(lerp(second, row, smooth(seg(t, 0.45f, 0.62f))), rest, smooth(seg(t, 0.74f, 0.9f)))
        }
        touch(pos, max(pressCard, window(t, 0.62f, 0.7f)), max(seg(t, 0.3f, 0.42f) * (1f - seg(t, 0.42f, 0.43f)), seg(t, 0.66f, 0.8f)))
    }

    /** Second phone: Connect, Android's VPN dialog, OK, then the key icon in the status bar. */
    fun phoneVpn(t: Float, words: SceneWords) = with(scope) {
        val center = Offset(s * 0.5f, s * 0.5f)
        val (screenTop, screenSize) = phone(center, s * 0.44f, s * 0.84f, accent = true)
        val buttonSize = Size(screenSize.width * 0.8f, screenSize.height * 0.11f)
        val buttonTop = Offset(screenTop.x + (screenSize.width - buttonSize.width) / 2f, screenTop.y + screenSize.height * 0.62f)
        val pressConnect = window(t, 0.15f, 0.23f)
        button(buttonTop, buttonSize, words.connect, pressConnect)

        val connected = seg(t, 0.62f, 0.7f)
        text(words.connected, Offset(center.x, screenTop.y + screenSize.height * 0.4f), 0.04f, c.success, bold = true, alpha = connected)
        // Key icon in the status bar, pulsing gently.
        val pulse = 1f + 0.12f * sin(t * 6f * PI.toFloat()) * connected
        key(screenTop + Offset(screenSize.width * 0.8f, screenSize.height * 0.05f), screenSize.width * 0.07f * pulse, c.ink.copy(alpha = connected))

        // Android's dialog.
        val dialog = window(t, 0.28f, 0.6f)
        if (dialog > 0f) {
            drawRoundRect(c.dim.copy(alpha = c.dim.alpha * dialog), screenTop, screenSize, CornerRadius(screenSize.width * 0.08f))
            val dialogSize = Size(screenSize.width * 0.86f, screenSize.height * 0.36f)
            val dialogTop = Offset(screenTop.x + (screenSize.width - dialogSize.width) / 2f, screenTop.y + screenSize.height * 0.28f)
            drawRoundRect(c.screen.copy(alpha = dialog), dialogTop, dialogSize, CornerRadius(dialogSize.width * 0.08f))
            key(dialogTop + Offset(dialogSize.width * 0.5f, dialogSize.height * 0.2f), dialogSize.width * 0.08f, c.primary.copy(alpha = dialog))
            text(words.vpnRequest, dialogTop + Offset(dialogSize.width / 2f, dialogSize.height * 0.45f), 0.032f, c.ink, maxWidth = dialogSize.width * 0.9f, bold = true, alpha = dialog)
            val okPress = window(t, 0.5f, 0.57f)
            val okSize = Size(dialogSize.width * 0.36f, dialogSize.height * 0.2f)
            val okTop = dialogTop + Offset(dialogSize.width * 0.58f, dialogSize.height * 0.7f)
            drawRoundRect(lerpColor(c.primary, c.ink, 0.25f * okPress).copy(alpha = dialog), okTop, okSize, CornerRadius(okSize.height / 2f))
            text(words.ok, okTop + Offset(okSize.width / 2f, okSize.height / 2f), 0.032f, c.onPrimary, bold = true, alpha = dialog)
        }

        val connectAt = buttonTop + Offset(buttonSize.width / 2f, buttonSize.height / 2f)
        val okAt = Offset(screenTop.x + screenSize.width * 0.07f + screenSize.width * 0.86f * 0.76f, screenTop.y + screenSize.height * 0.28f + screenSize.height * 0.36f * 0.8f)
        val rest = Offset(s * 0.86f, s * 0.96f)
        val pos = when {
            t < 0.3f -> lerp(rest, connectAt, smooth(seg(t, 0.02f, 0.15f)))
            t < 0.6f -> lerp(connectAt, okAt, smooth(seg(t, 0.32f, 0.5f)))
            else -> lerp(okAt, rest, smooth(seg(t, 0.62f, 0.8f)))
        }
        touch(pos, max(pressConnect, window(t, 0.5f, 0.57f)), max(seg(t, 0.19f, 0.3f), seg(t, 0.54f, 0.66f)), alpha = 1f - seg(t, 0.8f, 0.86f))
    }

    /** Data dots flow device → host phone → cell tower → globe. */
    fun dataFlow(t: Float, chapter: GuideChapter) = with(scope) {
        val y = s * 0.5f
        val nodes = listOf(
            Offset(s * 0.12f, y), Offset(s * 0.38f, y), Offset(s * 0.64f, y), Offset(s * 0.88f, y)
        )
        for (i in 0 until nodes.lastIndex) {
            drawLine(
                c.line.copy(alpha = 0.6f), nodes[i], nodes[i + 1], stroke * 0.8f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.015f, s * 0.015f))
            )
        }

        // Dots, staggered along the whole path.
        val dots = 7
        for (k in 0 until dots) {
            val p = (t * 2f + k / dots.toFloat()) % 1f
            val segment = min((p * nodes.lastIndex).toInt(), nodes.lastIndex - 1)
            val local = p * nodes.lastIndex - segment
            val pos = lerp(nodes[segment], nodes[segment + 1], local)
            drawCircle(c.primary, s * 0.013f, pos)
        }

        if (chapter == GuideChapter.LAPTOP) {
            laptop(nodes[0], s * 0.18f)
        } else {
            phone(nodes[0], s * 0.1f, s * 0.19f, accent = true)
        }
        phone(nodes[1], s * 0.11f, s * 0.21f)
        wifiWaves(nodes[1] + Offset(0f, -s * 0.12f), s * 0.07f, (t * 2f) % 1f)
        tower(nodes[2] + Offset(0f, s * 0.1f), s * 0.22f, t)
        globe(nodes[3], s * 0.08f)
    }

    /** Tips: plugged in, battery unrestricted, Private DNS off, with toggles switching on. */
    fun tips(t: Float, words: SceneWords) = with(scope) {
        val rows = listOf(words.plugged, words.battery, words.dns)
        rows.forEachIndexed { i, label ->
            val y = s * (0.24f + i * 0.26f)
            val cardTop = Offset(s * 0.05f, y - s * 0.09f)
            val cardSize = Size(s * 0.9f, s * 0.18f)
            drawRoundRect(c.screen, cardTop, cardSize, CornerRadius(s * 0.04f))
            val on = smooth(seg(t, 0.12f + i * 0.22f, 0.22f + i * 0.22f))
            val iconCenter = Offset(s * 0.15f, y)
            when (i) {
                0 -> {
                    // Lightning bolt for "plugged in".
                    val bolt = Path().apply {
                        moveTo(iconCenter.x + s * 0.01f, iconCenter.y - s * 0.05f)
                        lineTo(iconCenter.x - s * 0.025f, iconCenter.y + s * 0.005f)
                        lineTo(iconCenter.x + s * 0.0f, iconCenter.y + s * 0.005f)
                        lineTo(iconCenter.x - s * 0.01f, iconCenter.y + s * 0.05f)
                        lineTo(iconCenter.x + s * 0.025f, iconCenter.y - s * 0.008f)
                        lineTo(iconCenter.x + s * 0.0f, iconCenter.y - s * 0.008f)
                        close()
                    }
                    drawPath(bolt, lerpColor(c.muted, c.success, on))
                }
                1 -> {
                    val body = Size(s * 0.045f, s * 0.08f)
                    val top = iconCenter + Offset(-body.width / 2f, -body.height / 2f)
                    drawRoundRect(c.muted, top, body, CornerRadius(s * 0.008f), style = Stroke(stroke * 0.8f))
                    drawRect(c.muted, top + Offset(body.width * 0.3f, -s * 0.01f), Size(body.width * 0.4f, s * 0.01f))
                    val fill = body.height * (0.3f + 0.6f * on)
                    drawRect(lerpColor(c.muted, c.success, on), Offset(top.x + s * 0.006f, top.y + body.height - fill), Size(body.width - s * 0.012f, fill - s * 0.006f))
                }
                else -> globe(iconCenter, s * 0.035f)
            }
            text(label, Offset(s * 0.48f, y), 0.034f, c.ink, maxWidth = s * 0.5f)
            toggle(Offset(s * 0.83f, y), s * 0.12f, if (i == 2) 1f - on else on)
        }
    }
}
