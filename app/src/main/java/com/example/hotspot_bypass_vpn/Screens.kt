package com.example.hotspot_bypass_vpn

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** How to reach this phone while it shares. */
internal data class HostInfo(val ssid: String, val pass: String, val ip: String, val port: String)

internal enum class Page { HOME, SETTINGS, GUIDE }

/** Everything the screens show. MainActivity fills it in; the debug build also has examples of it. */
internal data class Ui(
    val page: Page = Page.HOME,
    val tab: Int = 0, // 0 share, 1 connect
    val sharing: Boolean = false,
    val details: HostInfo? = null, // null while sharing starts
    val vpn: Boolean = false,
    val vpnReady: Boolean = false,
    val onHostWifi: Boolean = false,
    val live: Live? = null,
    val band: Int = 1,
    val ownBand: Int? = null,
    val address: String = "192.168.49.1",
    val port: String = "8080",
    val problem: VpnProblem? = null,
    val autostartOff: Boolean = false,
    val coach: CoachPath = CoachPath.DONE,
    val log: List<String> = emptyList(),
    val version: String = "",
    val newer: String? = null, // the version that can be downloaded
    val newerLater: Boolean = false, // the user closed the message about it
    val check: UpdateCheck = UpdateCheck.IDLE,
    val showCode: Boolean = false
)

/** What came of the user's own question for a new version. */
internal enum class UpdateCheck(val text: String) {
    IDLE("The app tells you when there is a new one. It asks GitHub once a day."),
    ASKING("Looking for a new version…"),
    NEWEST("You have the newest version."),
    FAILED("GitHub did not answer. Check your internet, then try again.")
}

/** The VPN is on, but Android went to another Wi-Fi, as it can when the other phone was away for a moment. */
internal fun leftHostWifi(ui: Ui) =
    ui.vpn && (!ui.vpnReady || ui.live?.offline == true) && !ui.onHostWifi && ui.address.startsWith("192.168.49.")

/** What the user can do on the screens. */
internal interface Actions {
    fun open(page: Page) {}
    fun choose(tab: Int) {}
    fun coach(path: CoachPath) {}
    fun band(band: Int) {}
    fun startSharing() {}
    fun stopSharing() {}
    fun address(ip: String, port: String) {}
    fun startVpn() {}
    fun stopVpn() {}
    fun reconnect() {}
    fun joined() {}
    fun openSettings(action: String) {}
    fun checkForUpdate() {}
    fun download() {}
    fun notNow() {}
    fun credentials(): WifiCredentials = WifiCredentials(WifiCredentials.DEFAULT_SSID, "k7mp4x9t")
    fun save(credentials: WifiCredentials) {}
}

@Composable
internal fun App(ui: Ui, act: Actions) {
    if (ui.coach == CoachPath.ASK && ui.page == Page.HOME) CoachQuestion(act::coach)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp // a tablet: the line stands beside the page, as on the laptop
        val (panel, nodes) = if (ui.tab == 0) shareLine(ui) else connectLine(ui)
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                val (back, front) = panelColors(panel)
                CompositionLocalProvider(LocalContentColor provides front) {
                    Column(
                        Modifier.width(272.dp).fillMaxHeight().background(back).systemBarsPadding()
                            .verticalScroll(rememberScrollState()).padding(start = 24.dp, top = 24.dp, end = 16.dp, bottom = 16.dp)
                    ) {
                        Brand()
                        Spacer(Modifier.height(28.dp))
                        ConnectionLine(nodes, panel, upright = true)
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().systemBarsPadding().imePadding()) {
                TopRow(ui, act, wide)
                val scroll = key(ui.page, ui.tab) { rememberScrollState() }
                Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (ui.page) {
                            Page.GUIDE -> GuideScreen(onShowInApp = { act.coach(CoachPath.ASK); act.open(Page.HOME) })
                            Page.SETTINGS -> SettingsScreen(ui, act)
                            Page.HOME -> {
                                if (!wide) {
                                    val (back, front) = panelColors(panel)
                                    CompositionLocalProvider(LocalContentColor provides front) {
                                        ConnectionLine(
                                            nodes, panel, upright = false,
                                            Modifier.clip(RoundedCornerShape(22.dp)).background(back).padding(horizontal = 8.dp, vertical = 16.dp)
                                        )
                                    }
                                }
                                if (ui.newer != null && !ui.newerLater) UpdateCard(ui.newer, ui, act)
                                if (ui.tab == 0) ShareScreen(ui, act) else ConnectScreen(ui, act)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateCard(newer: String, ui: Ui, act: Actions) {
    AppCard(LocalLook.current.soft) {
        Text("Update available", Modifier.padding(top = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Version $newer is here. You have ${ui.version}. After the download, open the file to install it.",
            Modifier.padding(top = 2.dp), fontSize = 15.sp, lineHeight = 21.sp
        )
        Row(Modifier.offset(x = (-8).dp).padding(vertical = 2.dp), Arrangement.spacedBy(12.dp)) {
            LinkButton("Download", icon = Pic.down, onClick = act::download)
            LinkButton("Later", onClick = act::notNow)
        }
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.app_logo), contentDescription = null, Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(12.dp))
        Text("Hotspot Bypass VPN", fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TopRow(ui: Ui, act: Actions, wide: Boolean) {
    @Composable
    fun Buttons() {
        IconButton({ act.open(Page.GUIDE) }) { Icon(Pic.play, contentDescription = "How it works") }
        IconButton({ act.open(Page.SETTINGS) }) { Icon(Pic.settings, contentDescription = "Settings") }
    }

    @Composable
    fun Tabs(modifier: Modifier = Modifier) =
        Pills(listOf(0 to "Share (Host)", 1 to "Connect (Client)"), ui.tab, modifier, role = Role.Tab, onChoose = act::choose)

    if (ui.page != Page.HOME) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ act.open(Page.HOME) }) { Icon(Pic.back, contentDescription = "Back") }
            Header(if (ui.page == Page.GUIDE) "How it works" else "Settings")
        }
        return
    }
    if (wide) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tabs(Modifier.weight(1f))
            Buttons()
        }
        return
    }
    Column(Modifier.padding(start = 16.dp, top = 6.dp, end = 6.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Brand() }
            Buttons()
        }
        Tabs()
    }
}

private fun shareLine(ui: Ui): Pair<PanelState, List<Node>> {
    val on = ui.sharing && ui.details != null
    val offline = on && ui.live?.offline == true
    val answers = on && ui.live?.delay != null && !offline
    val joined = if (on) ui.live?.joined?.size ?: 0 else 0
    return (if (offline) PanelState.BAD else if (on) PanelState.ON else PanelState.IDLE) to listOf(
        Node("Internet", if (offline) "No answer" else if (answers) "Online" else if (on) "Checking" else "Not checked yet", Pic.net, if (offline) Part.BAD else if (answers) Part.OK else Part.IDLE),
        Node(
            "This phone", if (on) "Sharing" else if (ui.sharing) "Starting" else "Not sharing", Pic.phone, if (on) Part.OK else Part.IDLE,
            before = if (offline) Part.BAD else if (answers) Part.OK else Part.IDLE
        ),
        Node(
            "Your devices", if (joined == 1) "1 joined" else if (joined > 1) "$joined joined" else if (on) "Waiting" else "Not joined", Pic.devices,
            if (joined > 0) Part.OK else Part.IDLE, before = if (joined > 0) Part.OK else if (on) Part.BUSY else Part.IDLE
        )
    )
}

private fun connectLine(ui: Ui): Pair<PanelState, List<Node>> {
    val on = ui.vpn && ui.vpnReady
    val left = leftHostWifi(ui)
    val offline = on && ui.live?.offline == true
    val answers = on && ui.live?.delay != null && !offline
    return (if (offline || left) PanelState.BAD else if (on) PanelState.ON else PanelState.IDLE) to listOf(
        Node("Internet", if (offline) "No answer" else if (answers) "Online" else if (on) "Checking" else "Waiting", Pic.net, if (offline) Part.BAD else if (answers) Part.OK else Part.IDLE),
        Node(
            "Other phone", if (left) "Not joined" else if (on) "Connected" else if (ui.onHostWifi) "Wi-Fi joined" else "Not joined", Pic.phone,
            if (left) Part.BAD else if (on || ui.onHostWifi) Part.OK else Part.IDLE,
            before = if (offline) Part.BAD else if (answers) Part.OK else Part.IDLE
        ),
        Node(
            "This device", if (on) "VPN is on" else if (ui.vpn) "Starting" else "VPN is off", Pic.phone, if (on) Part.OK else Part.IDLE,
            before = if (left) Part.BAD else if (on) Part.OK else if (ui.vpn || ui.onHostWifi) Part.BUSY else Part.IDLE
        )
    )
}

@Composable
private fun ShareScreen(ui: Ui, act: Actions) {
    val step = coachNow(ui)
    val close = { act.coach(CoachPath.DONE) }
    if (!ui.sharing) {
        Header("Share your connection", "Your other devices use this phone's internet.")
        if (ui.vpn) Warning("The VPN is on", "This phone can't share while it uses another phone's internet. Stop the VPN first.")
        AppCard {
            Item("Wi-Fi band", if (ui.band == 2) "Faster, for devices nearby" else "Reaches further") {
                Pills(listOf(1 to "2.4 GHz", 2 to "5 GHz"), ui.band, boxed = true, enabled = !ui.vpn, onChoose = act::band)
            }
            BandHint(ui)
        }
        CoachTarget(step.takeIf { it == CoachStep.HOST_START }, close) {
            MainButton("START SERVICE", enabled = !ui.vpn, onClick = act::startSharing)
        }
        HowItWorks(
            act, "Turn on mobile data and Wi-Fi on this phone.", "Tap START SERVICE. A Wi-Fi name and password appear here.",
            "On the other device, scan the QR code or join that Wi-Fi. Then open the app there."
        )
        return
    }

    val offline = ui.details != null && ui.live?.offline == true
    when {
        ui.details == null -> Header("Starting to share…", "This takes a few seconds.")
        offline -> Header("This phone has no internet", "Sharing is on, but nothing answers. Check mobile data on this phone.", bad = true)
        else -> Header("Sharing is on", "Join this Wi-Fi on your other device, or scan its QR code.")
    }
    var showCode by rememberSaveable { mutableStateOf(ui.showCode) }
    ui.details?.let { info ->
        if (showCode) WifiCode(info) { showCode = false }
        CoachTarget(
            step.takeIf { it == CoachStep.HOST_DETAILS }, close, actions = { CoachButton("GOT IT", close) }
        ) {
            AppCard {
                Value("Wi-Fi name", info.ssid)
                Separator()
                Value("Password", info.pass, secret = true)
                Separator()
                if (LocalConfiguration.current.fontScale > 1.15f) { // large letters need the whole width
                    Value("Proxy IP", info.ip, small = true)
                    Separator()
                    Value("Port", info.port, small = true)
                } else {
                    Row {
                        Box(Modifier.weight(1.4f)) { Value("Proxy IP", info.ip, small = true) }
                        Box(Modifier.weight(1f)) { Value("Port", info.port, small = true) }
                    }
                }
                Separator()
                LinkButton("Show QR code", Modifier.fillMaxWidth().padding(vertical = 2.dp), Pic.qr) { showCode = true }
            }
        }
        ui.live?.let { DeviceList(it.joined) }
        Dashboard(ui.live)
        if (ui.ownBand != null && ui.ownBand != ui.band) AppCard { BandHint(ui) }
    }
    SecondButton("STOP SERVICE", onClick = act::stopSharing)
}

/** On two bands, the phone's radio may have to switch between them, which delays every packet. */
@Composable
private fun BandHint(ui: Ui) {
    if (ui.ownBand == null || ui.ownBand == ui.band) return
    val name = if (ui.ownBand == 1) "2.4 GHz" else "5 GHz"
    Text(
        "This phone's own Wi-Fi is on $name. For less delay in games and calls, " +
            (if (ui.sharing) "stop sharing, then choose $name." else "choose $name here too."),
        Modifier.padding(vertical = 8.dp), fontSize = 14.sp, lineHeight = 19.sp, color = LocalLook.current.acc
    )
}

@Composable
private fun ConnectScreen(ui: Ui, act: Actions) {
    val step = coachNow(ui)
    val close = { act.coach(CoachPath.DONE) }
    val offline = ui.vpnReady && ui.live?.offline == true
    if (ui.vpn) {
        when {
            leftHostWifi(ui) -> {
                Header("Not on the other phone's Wi-Fi", "This device went to another Wi-Fi. Join the other phone's again, and the VPN goes on by itself.", bad = true)
                MainButton("Open Wi-Fi") { act.openSettings(Settings.ACTION_WIFI_SETTINGS) }
            }
            !ui.vpnReady -> Header("Starting the VPN…", "This takes a few seconds.")
            offline -> Header("No internet right now", "The VPN is on, but nothing answers. Check that the other phone is near and has mobile data.", bad = true)
            else -> Header("You're connected", "Every app on this device now uses the other phone's internet.")
        }
        if (ui.vpnReady) Dashboard(ui.live)
        AutostartHint(ui, act)
        CoachTarget(
            step.takeIf { it == CoachStep.CLIENT_DONE }, close, actions = { CoachButton("GOT IT", close) }
        ) { SecondButton("STOP VPN", onClick = act::stopVpn) }
        if (ui.vpnReady) LinkButton("RECONNECT VPN", Modifier.fillMaxWidth(), onClick = act::reconnect)
        return
    }

    Header("Connect to the other phone", "This device uses the internet of the phone that is sharing.")
    if (ui.sharing) Warning("Sharing is on", "This phone can't use another phone's internet while it shares its own. Stop sharing first.")
    if (step == CoachStep.CLIENT_WIFI) {
        CoachTarget(
            step, close,
            actions = {
                CoachButton("OPEN WI-FI") { act.openSettings(Settings.ACTION_WIFI_SETTINGS) }
                CoachButton("I HAVE JOINED", act::joined)
            }
        ) {}
    }
    ui.problem?.let { Problem(it, act) }
    AppCard {
        if (step != CoachStep.CLIENT_WIFI) {
            Item(
                if (ui.onHostWifi) "On the other phone's Wi-Fi" else "First, join the other phone's Wi-Fi",
                if (ui.onHostWifi) "“No internet” is normal here" else "Scan the QR code on that phone, or type its password"
            ) {
                if (ui.onHostWifi) Icon(Pic.check, contentDescription = null, tint = LocalLook.current.acc)
                else LinkButton("Open Wi-Fi") { act.openSettings(Settings.ACTION_WIFI_SETTINGS) }
            }
            Separator()
        }
        Row(Modifier.padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Host IP address", ui.address, Modifier.weight(1.7f), KeyboardType.Decimal, enabled = !ui.sharing) { act.address(it, ui.port) }
            Field("Port", ui.port, Modifier.weight(1f), KeyboardType.Number, enabled = !ui.sharing) { act.address(ui.address, it) }
        }
    }
    AutostartHint(ui, act)
    CoachTarget(step.takeIf { it == CoachStep.CLIENT_START }, close) {
        MainButton("START VPN", enabled = !ui.sharing, onClick = act::startVpn)
    }
    HowItWorks(
        act, "Join the other phone's Wi-Fi in Android's settings.", "Check that the IP and port are the ones that phone shows. They almost always are.",
        "Tap START VPN. If Android asks about a connection, tap OK."
    )
}

private fun coachNow(ui: Ui): CoachStep? {
    if (ui.problem != null) return null // That card already says what to do.
    return coachStep(ui.coach, ui.sharing, ui.details != null, ui.vpn, ui.vpnReady, ui.onHostWifi)
}

@Composable
private fun HowItWorks(act: Actions, vararg steps: String) {
    AppCard {
        Text("How it works", Modifier.padding(top = 12.dp, bottom = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Steps(steps.toList())
        LinkButton("Watch the video", Modifier.padding(top = 4.dp).offset(x = (-8).dp), Pic.play) { act.open(Page.GUIDE) }
    }
}

/** The Wi-Fi as a code to scan. Always dark on white: many cameras do not read it the other way round. */
@Composable
private fun WifiCode(info: HostInfo, onClose: () -> Unit) {
    val code = remember(info) { qrCode(wifiQrText(info.ssid, info.pass)) }
    val about = @Composable {
        Header("Scan to join", "Point the other device's camera at this code. It joins this phone's Wi-Fi without typing the password.")
        Text("Then open this app on that device and tap START VPN.", fontSize = 15.sp, lineHeight = 21.sp)
        SecondButton("CLOSE", onClick = onClose)
    }
    val picture = @Composable { size: Modifier ->
        Canvas(
            size.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(Color.White)
                .semantics { contentDescription = "QR code for the Wi-Fi ${info.ssid}" }
        ) { drawCode(code) }
    }
    val height = LocalConfiguration.current.screenHeightDp
    val low = height < 520 // a phone held sideways
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = !low)) {
        val card = Modifier.clip(RoundedCornerShape(24.dp)).background(LocalLook.current.card).padding(20.dp)
        if (low) {
            Row(Modifier.padding(12.dp).widthIn(max = 720.dp).then(card), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                picture(Modifier.width((height - 110).dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) { about() }
            }
        } else {
            Column(Modifier.widthIn(max = 380.dp).verticalScroll(rememberScrollState()).then(card), Arrangement.spacedBy(14.dp)) {
                picture(Modifier.fillMaxWidth())
                about()
            }
        }
    }
}

private fun DrawScope.drawCode(code: Array<BooleanArray>) {
    val module = size.width / (code.size + 8) // four modules of white on each side
    fun at(n: Int) = Math.round((n + 4) * module).toFloat()
    code.forEachIndexed { y, row ->
        var x = 0
        while (x < row.size) { // whole pieces of a row, so that no thin lines show between modules
            val from = x
            while (x < row.size && row[x]) x++
            if (x > from) drawRect(Color.Black, Offset(at(from), at(y)), Size(at(x) - at(from), at(y + 1) - at(y)))
            x++
        }
    }
}

/** A [secret] is not shown in the preview that Android makes of copied text, and keyboards do not suggest it. */
private fun copy(context: Context, label: String, text: String, secret: Boolean) {
    val clip = ClipData.newPlainText(label, text)
    if (secret) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

@Composable
private fun Value(label: String, value: String, small: Boolean = false, secret: Boolean = false) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(label, fontSize = 14.sp, color = LocalLook.current.mute)
            SelectionContainer { Text(value, fontSize = if (small) 16.sp else 21.sp, lineHeight = if (small) 21.sp else 27.sp, fontWeight = FontWeight.Bold) }
        }
        IconButton({ copy(context, label, value, secret) }) {
            Icon(Pic.copy, contentDescription = "Copy the $label", tint = LocalLook.current.mute, modifier = Modifier.size(if (small) 20.dp else 24.dp))
        }
    }
}

@Composable
private fun Warning(title: String, text: String, modifier: Modifier = Modifier, button: @Composable () -> Unit = {}) {
    val look = LocalLook.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(look.warnSoft).padding(18.dp)) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = look.warn)
        Text(text, Modifier.padding(top = 4.dp), fontSize = 15.sp, lineHeight = 21.sp)
        button()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Problem(problem: VpnProblem, act: Actions) {
    // The message can start out of sight when the page was scrolled down to the button.
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(problem) { intoView.bringIntoView() }
    Warning(problem.title, problem.message, Modifier.bringIntoViewRequester(intoView)) {
        if (problem.settingsLabel != null && problem.settingsAction != null) {
            LinkButton(problem.settingsLabel, Modifier.offset(x = (-8).dp), color = LocalLook.current.warn) { act.openSettings(problem.settingsAction) }
        }
    }
}

@Composable
private fun AutostartHint(ui: Ui, act: Actions) {
    if (!ui.autostartOff) return
    AppCard {
        Item("Turn on Autostart", "This device can close the VPN when a game needs memory. With Autostart it connects again by itself.") {
            LinkButton("Open") { act.openSettings(AUTOSTART_SETTINGS) }
        }
    }
}

@Composable
private fun Field(
    label: String, value: String, modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text, enabled: Boolean = true,
    problem: String? = null, hidden: Boolean = false, end: (@Composable () -> Unit)? = null, onChange: (String) -> Unit
) {
    val look = LocalLook.current
    Column(modifier) {
        Text(label, Modifier.padding(bottom = 6.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label }, enabled = enabled, singleLine = true,
            textStyle = TextStyle(fontSize = 16.sp), shape = RoundedCornerShape(14.dp), trailingIcon = end,
            isError = problem != null, supportingText = problem?.let { { Text(it) } },
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = look.card, unfocusedContainerColor = look.card)
        )
    }
}

@Composable
private fun SettingsScreen(ui: Ui, act: Actions) {
    val saved = remember { act.credentials() }
    var ssid by remember { mutableStateOf(saved.ssid) }
    var password by remember { mutableStateOf(saved.password) }
    var visible by remember { mutableStateOf(false) }
    val problem = WifiCredentials.passwordProblem(password)

    AppCard {
        Text("Wi-Fi of this phone", Modifier.padding(top = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            if (ui.sharing) "Sharing starts again when you save, and your devices have to join again." else "What your other devices see when this phone shares.",
            Modifier.padding(top = 2.dp, bottom = 14.dp), fontSize = 14.sp, lineHeight = 19.sp, color = LocalLook.current.mute
        )
        Field("Wi-Fi name (SSID)", ssid) { ssid = it }
        Spacer(Modifier.height(14.dp))
        Field(
            // The password keyboard: others suggest and learn the password, and Chinese ones convert it.
            "Password", password, keyboard = KeyboardType.Password, problem = problem, hidden = !visible,
            end = { IconButton({ visible = !visible }) { Icon(if (visible) Pic.eyeOff else Pic.eye, contentDescription = if (visible) "Hide the password" else "Show the password") } }
        ) { password = it }
        Spacer(Modifier.height(18.dp))
        MainButton("SAVE", enabled = problem == null) { act.save(WifiCredentials(ssid, password)) }
        Spacer(Modifier.height(14.dp))
    }

    AppCard {
        Item("Version ${ui.version}", if (ui.newer != null) "Version ${ui.newer} is here" else if (BuildConfig.FDROID) "F-Droid tells you when there is a new one." else ui.check.text) {
            if (ui.newer != null) LinkButton("Download", icon = Pic.down, onClick = act::download)
            else if (!BuildConfig.FDROID && ui.check != UpdateCheck.ASKING) LinkButton("Check now", onClick = act::checkForUpdate)
        }
    }

    val clipboard = LocalClipboardManager.current
    AppCard {
        Item("Activity log", "Copy this when you ask for help. It never lists the sites you visit.") {
            LinkButton("Copy") { clipboard.setText(AnnotatedString(ui.log.joinToString("\n"))) }
        }
        SelectionContainer {
            Column {
                if (ui.log.isEmpty()) Text("Nothing has happened yet.", Modifier.padding(bottom = 14.dp), fontSize = 14.sp, color = LocalLook.current.mute)
                for (line in ui.log.asReversed()) {
                    Separator()
                    Text(line, Modifier.padding(vertical = 9.dp), fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
        }
    }
}
