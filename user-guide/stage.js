// Draws the user guide at any moment: draw(seconds). render.mjs turns it into videos and pictures.
// stage.html?guide=phone|laptop&lang=en|zh&layout=wide|tall   (add &play=1 to watch it in a browser)
const Q = new URLSearchParams(location.search);
const GUIDE = Q.get('guide') || 'phone', ZH = Q.get('lang') === 'zh', TALL = Q.get('layout') === 'tall';
document.body.className = TALL ? 'tall' : 'wide';
const $ = (s) => document.querySelector(s);
const P = {
  play: 'M8 5v14l11-7z', 
  wifi: 'M1 9l2 2c4.97-4.97 13.03-4.97 18 0l2-2C16.93 2.93 7.08 2.93 1 9zm8 8l3 3 3-3a4.24 4.24 0 00-6 0zm-4-4l2 2a7.07 7.07 0 0110 0l2-2C15.14 9.14 8.87 9.14 5 13z',
  lock: 'M18 8h-1V6A5 5 0 007 6v2H6a2 2 0 00-2 2v10c0 1.1.9 2 2 2h12a2 2 0 002-2V10a2 2 0 00-2-2zM8.9 6a3.1 3.1 0 016.2 0v2H8.9V6z',
  
  
  
  
  
  key: 'M12.650 10A6 6 0 107 18a6 6 0 005.650-4H17v4h4v-4h2v-4H12.650zM7 14a2 2 0 110-4 2 2 0 010 4z',
  
};
const i = (n) => `<svg viewBox="0 0 24 24"><path d="${P[n]}"/></svg>`;
const LOGO = '../app/src/main/res/drawable/app_logo.png', SSID = 'DIRECT-HotspotBypass', PASS = 'k7mp4x9t';
const T = (en, zh) => (ZH ? zh : en);

const bar = (key, dark) => `<div class="sb" style="color:${dark ? '#fff' : '#1c1b1f'}"><b>9:41</b>${key ? i('key') : ''}${i('wifi')}<span>82%</span></div>`;
const home = (id) => `<div class="scr"><div class="home"></div>${bar(0, 1)}<div class="clock">9:41</div><div class="icons">
 <div><i style="background:#7a5af5"></i>Phone</div><div><i style="background:#4285f4"></i>Messages</div><div><i style="background:#fbbc04"></i>Photos</div><div><i style="background:#ea4335"></i>Mail</div>
 <div data-t="${id}"><img src="${LOGO}">Hotspot-Bypass</div></div></div>`;
// The phone app's own screens, as in app/src/main/java/…/Look.kt and Screens.kt.
const ROUND = 'M12 3 A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z', LINES = {
  net: ROUND + 'M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18', play: ROUND + 'M10 8.5l5.5 3.5-5.5 3.500Z', check: 'M5 12.5l4.5 4.5L19 7.5',
  phone: 'M9.2 2.5h5.6a2.2 2.2 0 0 1 2.2 2.2v14.6a2.2 2.2 0 0 1-2.2 2.2h-5.6a2.2 2.2 0 0 1-2.2-2.2v-14.6a2.2 2.2 0 0 1 2.2-2.2ZM11 18.5h2',
  devices: 'M13 15.5H4.6V6.6a1.6 1.6 0 0 1 1.6-1.6h12.3M2 19h11M17.3 8.5h2.9a1.3 1.3 0 0 1 1.3 1.3v7.9a1.3 1.3 0 0 1-1.3 1.3h-2.9a1.3 1.3 0 0 1-1.3-1.3v-7.9a1.3 1.3 0 0 1 1.3-1.3Z',
  copy: 'M10.5 8.5h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2ZM15.5 8.5v-3a2 2 0 0 0-2-2h-8a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h3',
  qr: 'M4 4h6v6h-6ZM14 4h6v6h-6ZM4 14h6v6h-6ZM14 14h2.5M20 14v2.5M14 17.5v2.5h2.5M20 20h-.5',
  settings: 'M4 7.5h8M17 7.5h3M4 16.5h3M12 16.5h8M14.5 5A2.5 2.5 0 1 0 14.5 10A2.5 2.5 0 1 0 14.5 5ZM9.5 14A2.5 2.5 0 1 0 9.5 19A2.5 2.5 0 1 0 9.5 14Z',
};
const li = (n) => `<svg class="li" viewBox="0 0 24 24"><path d="${LINES[n]}"/></svg>`;
const top_ = (tab, id) => `<div class="brand"><img src="${LOGO}"><b>Hotspot Bypass VPN</b>${li('play')}${li('settings')}</div>
 <div class="tabs"><span class="${tab ? '' : 'on'}">Share (Host)</span><span class="${tab ? 'on' : ''}" ${id ? `data-t="${id}"` : ''}>Connect (Client)</span></div>`;
// nodes: name, words, icon, fine?, is the line before it whole?
const way = (on, nodes) => `<div class="way ${on ? 'on' : ''}">${nodes.map(([name, words, icon, ok, gap], n) => `${n ? `<u class="${gap ? 'ok' : ''}" style="left:${n * 109 + 30 - 25}px"></u>` : ''}<div class="${ok ? 'ok' : ''}"><i>${li(icon)}</i><b>${name}</b><small>${words}</small></div>`).join('')}</div>`;
const head = (title, text) => `<h2>${title}</h2><p class="sub">${text}</p>`;
const how = (a) => `<div class="card how"><b>How it works</b>${a.map((x, n) => `<p><i>${n + 1}</i>${x}</p>`).join('')}</div>`;
const row = (k, v, cls = '') => `<div class="row ${cls}"><div><small>${k}</small><b>${v}</b></div>${li('copy')}</div>`;
const LINE = Array.from({ length: 146 }, (_, x) => `${x ? 'L' : 'M'}${x * 2} ${(44 - 3 * Math.sin(x * 1.7) - 2 * Math.sin(x * .6) - (x % 37 === 20 ? 24 : 0)).toFixed(1)}`).join('');
const dash = (time) => `<div class="card dash"><div class="figs">${[['Delay', '48', 'ms'], ['Download', '24', 'Mbps'], ['Upload', '6.2', 'Mbps'], ['Time', time, 's'], ['Data used', '3.4', 'MB'], ['This month', '1.27', 'GB']].map(([k, v, u]) => `<div><small>${k}</small><b>${v} <em>${u}</em></b></div>`).join('')}</div>
 <div class="legend"><span>Delay, last 5 minutes</span><span>Lines at 50 and 100 ms</span></div><svg class="chart" viewBox="0 0 290 74"><path class="area" d="${LINE}L290 74L0 74Z"/><path class="line" d="${LINE}"/><path class="grid" d="M0 43H290M0 12H290"/></svg></div>`;
function host(s, on, hl, tabId) {
  return `<div class="scr">${bar(0)}${top_(0, tabId)}<div class="cont">${way(on, [['Internet', on ? 'Online' : 'Not checked yet', 'net', on], ['This phone', on ? 'Sharing' : 'Not sharing', 'phone', on, on], ['Your devices', on ? 'Waiting' : 'Not joined', 'devices']])}
  ${on ? `${head('Sharing is on', 'Join this Wi-Fi on your other device, or scan its QR code.')}<div class="card info">${row('Wi-Fi name', SSID, hl ? 'hl' : '')}${row('Password', PASS, hl ? 'hl' : '')}<div class="two">${row('Proxy IP', '192.168.49.1', 'sm')}${row('Port', '8080', 'sm')}</div><div class="qr">${li('qr')}Show QR code</div></div><div class="card none"><b>Connected devices</b><small>None yet. Scan the QR code with the other device.</small></div>${dash('12')}`
    : `${head('Share your connection', "Your other devices use this phone's internet.")}<div class="card band"><div><b>Wi-Fi band</b><small>Faster, for devices nearby</small></div><u>2.4 GHz</u><u class="on">5 GHz</u></div>
  <div class="btn" data-t="start">START SERVICE</div>${how(['Turn on mobile data and Wi-Fi on this phone.', 'Tap START SERVICE. A Wi-Fi name and password appear here.', 'Join that Wi-Fi on the other device and open the app there.'])}`}</div></div>`;
}
function client(on, ask) {
  const box = (k, v) => `<div><b>${k}</b><span>${v}</span></div>`;
  return `<div class="scr">${bar(on)}${top_(1)}<div class="cont">${way(on, [['Internet', on ? 'Online' : 'Waiting', 'net', on], ['Other phone', on ? 'Connected' : 'Wi-Fi joined', 'phone', 1, on], ['This device', on ? 'VPN is on' : 'VPN is off', 'phone', on, on]])}
  ${on ? `${head("You're connected", "Every app on this device now uses the other phone's internet.")}${dash('3')}<div class="btn second">STOP VPN</div><div class="btn link">RECONNECT VPN</div>`
    : `${head('Connect to the other phone', 'This device uses the internet of the phone that is sharing.')}<div class="card"><div class="joined"><div><b>On the other phone's Wi-Fi</b><small>“No internet” is normal here</small></div>${li('check')}</div><div class="fields">${box('Host IP address', '192.168.49.1')}${box('Port', '8080')}</div></div>
  <div class="btn" data-t="startvpn">START VPN</div>${how(["Join the other phone's Wi-Fi in Android's settings.", 'Check that the IP and port are the ones that phone shows.', 'Tap START VPN. If Android asks about a connection, tap OK.'])}`}</div>
  ${ask ? `<div class="shade"></div><div class="dlg" style="top:235px"><h3>Connection request</h3><p>Hotspot-Bypass-VPN wants to set up a VPN connection that allows it to monitor network traffic. Only accept if you trust the source.</p><div class="acts"><span>Cancel</span><span class="pri" data-t="ok">OK</span></div></div>` : ''}</div>`;
}
function wifi(dlg, typed, joined) {
  const net = (n) => `<div>${i('wifi')}<span>${n}</span><svg class="lk" viewBox="0 0 24 24"><path d="${P.lock}"/></svg></div>`;
  return `<div class="scr">${bar(0)}<div class="wf"><h1>Wi-Fi</h1><div class="wl"><div><span>Wi-Fi</span><i class="tog"></i></div></div>
  <div class="wl"><div class="${joined ? 'sel' : ''}" data-t="net">${i('wifi')}<span>${SSID}${joined ? '<small>Connected / No internet access</small>' : ''}</span><svg class="lk" viewBox="0 0 24 24"><path d="${P.lock}"/></svg></div>${net('Home Wi-Fi')}${net('Cafe')}${net('Neighbour')}</div></div>
  ${dlg ? `<div class="shade"></div><div class="dlg" style="top:215px"><h3>${SSID}</h3><div class="field" style="border:2px solid #0b74e5"><small>Password</small>${PASS.slice(0, typed)}<span style="margin-left:-13px;color:#0b74e5">|</span></div><div class="acts"><span>Cancel</span><span class="pri" data-t="connect">Connect</span></div></div>` : ''}</div>`;
}
const page = (key) => `<div class="play">${i('play')}</div>`;
const online = () => `<div class="scr"><div class="web"></div>${bar(1)}<div class="url">www.youtube.com</div>${page()}<div class="ln" style="top:322px;width:300px"></div><div class="ln" style="top:348px;width:210px"></div><div class="okp" style="top:420px">✓ ${T('This phone is online', '这部手机已经上网了')}</div><div class="ln" style="top:530px;width:328px"></div><div class="ln" style="top:556px;width:260px"></div><div class="ln" style="top:582px;width:300px"></div></div>`;

// The laptop app is the real page from desktop/frontend, so a new look there only needs a new run of make.sh.
const read = (file) => { const r = new XMLHttpRequest(); r.open('GET', `../desktop/frontend/${file}`, false); r.send(); return r.responseText; };
const REAL = GUIDE === 'laptop' && (() => {
  const css = read('style.css').replace(/:root\[/g, ':host([').replace(/:host\(\[([^\]]*)\]/g, ':host([$1])').replace(/:root/g, ':host').replace(/(^|\n)body \{/, '$1.body {');
  const icons = new Function(`return ${read('app.js').match(/const ICON = (\{[\s\S]*?\n\});?/)[1]}`)();
  return { css, icons, page: new DOMParser().parseFromString(read('index.html'), 'text/html') };
})();
const pic = (n) => `<svg data-icon="${n}" viewBox="0 0 24 24">${REAL.icons[n]}</svg>`;
const WAITING = ['Waiting', 'Not checked yet', 'Online'];
function app(s) {
  const page = REAL.page.cloneNode(true), $p = (q) => page.querySelector(q), mode = s.vpn2 || 0; // 0 the form, 1 connecting, 2 connected
  page.querySelectorAll('img').forEach((e) => e.setAttribute('src', LOGO)); // its own path does not lead anywhere from here
  page.querySelectorAll('main > section, #guide, #test').forEach((e) => { if (e.id !== ['form', 'connecting', 'connected'][mode]) e.remove(); });
  const nodes = [['Internet', 'net', WAITING[mode], mode === 2 ? 'ok' : ''], ['Your phone', 'phone', ['Looking for it', s.at > 1 ? 'Answering' : 'Connecting', 'Connected'][mode], mode === 2 || s.at > 1 ? 'ok' : '', mode === 2 ? 'ok' : ''],
    ['This laptop', 'pc', mode === 2 ? 'On the VPN' : 'On', 'ok', mode === 2 || s.at > 1 ? 'ok' : mode ? 'busy' : ''], ['Console', 'pad', 'Not sharing', '', '']];
  $p('#line').innerHTML = nodes.map(([name, icon, words, look, gap], n) => (n ? `<li class="gap ${gap}"><i></i></li>` : '') + `<li class="node ${look}"><span>${pic(icon)}</span><div><b>${name}</b><small>${words}</small></div></li>`).join('');
  $p('#panel').className = mode === 2 ? 'on' : ''; $p('[data-go=connection]').setAttribute('aria-current', 'page');
  if (mode === 0) {
    $p('#name').setAttribute('value', SSID.slice(0, s.name2 ?? 0)); $p('#password').setAttribute('value', PASS.slice(0, s.pass2 ?? 0)); $p('#password').type = 'text';
    $p('#coach').remove(); $p('#back').remove(); $p('#joinnow').dataset.t = 'joinnow'; $p('#name').dataset.t = 'name2';
  }
  if (mode === 1) $p('#steps').innerHTML = [['Joining ' + SSID, 'Joined ' + SSID], ['Finding the phone', 'The phone is answering'], ['Starting the VPN', 'The VPN is on'], ['Checking the internet']].map(([now, done], n) => `<li class="${n < s.at ? 'done' : n === s.at ? 'now' : ''}"><i style="transform:rotate(${s.t % 1}turn)">${n < s.at ? pic('check') : ''}</i><span>${n < s.at ? done : now}</span></li>`).join('').replaceAll(/(class="done"><i) style="[^"]*"/g, '$1');
  if (mode === 2) {
    $p('#connectedtitle').textContent = 'You’re online'; $p('#connectedtext').textContent = 'This laptop uses your phone’s mobile data.';
    for (const [k, v] of Object.entries({ delay: '48 <small>ms</small>', down: '24 <small>Mbps</small>', up: '6.2 <small>Mbps</small>', time: '1 <small>min</small>' })) $p('#' + k).innerHTML = v;
    const line = Array.from({ length: 70 }, (_, x) => `${x ? 'L' : 'M'}${229 + x} ${(70 + 9 * Math.sin(x * 1.7) + 7 * Math.sin(x * .6)).toFixed(1)}`).join('');
    $p('#chart .delay').setAttribute('d', line); $p('#chart .area').setAttribute('d', `${line}L298 111L229 111Z`); $p('#chart .lines').setAttribute('d', 'M0 69.600H299M0 28.100H299');
  }
  page.querySelectorAll('svg[data-icon]').forEach((e) => { e.setAttribute('viewBox', '0 0 24 24'); if (!e.innerHTML) e.innerHTML = REAL.icons[e.dataset.icon]; });
  return `<style>${REAL.css} .body { height: 100%; } * { animation: none !important; transition: none !important; }</style><div class="body">${$p('.window').outerHTML}</div>`;
}

function desk(s) {
  let w = '';
  if (s.app) w += `<div class="app"><div class="tb"><img src="${LOGO}"><b>Hotspot Bypass VPN</b>—&nbsp;&nbsp;☐&nbsp;&nbsp;✕</div><div class="real" data-shows="${[s.vpn2, s.at, s.name2, s.pass2, s.vpn2 === 1 ? (s.t % 1).toFixed(2) : '']}"></div></div>`;
  if (s.lweb) w += `<div class="brw"><div class="url">www.youtube.com</div>${page()}<div class="okp" style="top:360px;left:200px;right:200px">✓ ${T('This laptop is online', '这台电脑已经上网了')}</div><div class="ln" style="top:448px;width:600px"></div><div class="ln" style="top:474px;width:460px"></div></div>`;
  if (s.uac) w += `<div class="shade"></div><div class="uac"><p>Do you want to allow this app to make changes to your device?</p><div class="a"><span class="pri" data-t="yes">Yes</span><span>No</span></div></div>`;
  return `<div class="dico" data-t="icon"><img src="${LOGO}">Hotspot Bypass VPN</div>${w}<div class="task"><i></i><i style="background:#f3b73b"></i><i style="background:#23a6a0"></i><div class="tray"><span>${i('wifi')}</span>9:41</div></div>`;
}

// ---- the story. Values stay as they are until a later beat changes them; numbers in SLIDE glide.
const SLIDE = ['focus', 'cx', 'cy', 'cz'];
const start = [
  { step: 1, d: 2.2, set: { focus: 0, a: 'home', cx: 480, cy: 300, cz: 1 }, tap: 'aapp' },
  { d: 2.8, set: { a: 'host' }, tap: 'start' }, { d: 1.6, set: { on: 1 } },
  { step: 2, d: 4.6, set: { hl: 1 } },
];
const phone = [...start,
  { step: 3, d: 2.6, set: { focus: 1, b: 'wifi' }, tap: 'net' }, { d: 3.6, set: { dlg: 1 }, type: 1, tap: 'connect' }, { d: 3, set: { dlg: 0, joined: 1 } },
  { step: 4, d: 2.2, set: { b: 'home' }, tap: 'bapp' }, { d: 2.4, set: { b: 'host' }, tap: 'clienttab' }, { d: 3.2, set: { b: 'client' }, tap: 'startvpn' },
  { step: 5, d: 3.4, set: { ask: 1 }, tap: 'ok' },
  { step: 6, d: 2.8, set: { ask: 0, vpn: 1 } }, { d: 4, set: { b: 'web' } }];
const ZA = TALL ? 1.3 : 1.15, CX = TALL ? 480 : 415;
const FORM = TALL ? { cx: 572, cy: 200, cz: 1.52 } : { cx: 600, cy: 230, cz: 1.4 }, ALL = TALL ? { cx: 560, cy: 235, cz: 1.3 } : { cx: 560, cy: 285, cz: 1.12 }; // the part with the fields and the button
const laptop = [...start,
  { step: 3, d: 2.8, set: { focus: 1, cx: 0, cy: 0, cz: TALL ? 1.6 : 1.15 }, tap: 'icon' }, { d: 2.8, set: { uac: 1, cx: CX, cy: 230, cz: ZA }, tap: 'yes' },
  { step: 4, d: 3.8, set: { uac: 0, app: 1, ...FORM }, type: 'name2' }, { d: 2.8, set: { name2: 99 }, type: 'pass2' },
  { step: 5, d: 2.8, set: { pass2: 99, ...ALL }, tap: 'joinnow' }, { d: 1.1, set: { vpn2: 1, at: 0 } }, { d: .7, set: { at: 1 } }, { d: .8, set: { at: 2 } }, { d: .8, set: { at: 3 } },
  { step: 6, d: 3.2, set: { vpn2: 2, cx: 480, cy: 280, cz: TALL ? 1 : 1.08 } }, { d: 4, set: { lweb: 1, cx: 480, cy: TALL ? 280 : 300, cz: 1 } }];
const TEXT = {
  phone: [
    [T('Start sharing', '开始分享'), T('On the phone with mobile data, open the app and tap <b>START SERVICE</b>.', '在有流量的手机上打开 App，点 <b>START SERVICE</b>。')],
    [T('Find the Wi-Fi name and password', '查看 Wi-Fi 名称和密码'), T('They appear on the same screen. <b>Your password will be different</b> from this one.', '就显示在同一个画面上。<b>你的密码和视频里的不一样</b>。')],
    [T('Join that Wi-Fi on phone 2', '第二部手机连上这个 Wi-Fi'), T('Scan the QR code of phone 1, or type the password. <b>“No internet access” is normal</b> here. Stay connected.', '扫描第一部手机上的二维码，或输入密码。此时显示<b>“无法访问互联网”是正常的</b>，请保持连接。')],
    [T('Tap START VPN on phone 2', '在第二部手机点 START VPN'), T('Open the same app, go to <b>Connect (Client)</b> and tap <b>START VPN</b>.', '打开同一个 App，进入 <b>Connect (Client)</b>，点 <b>START VPN</b>。')],
    [T('Tap OK', '点“确定”(OK)'), T('Android asks this only the first time.', 'Android 只在第一次询问。')],
    [T('Phone 2 is online', '第二部手机上网了'), T('Keep phone 1 sharing while you use it.', '使用时，第一部手机要一直保持分享。')],
  ],
  laptop: [null, null,
    [T('Open the laptop app', '打开电脑版程序'), T('Open <b>Hotspot Bypass VPN</b>. When Windows asks, click <b>Yes</b>.', '打开 <b>Hotspot Bypass VPN</b>，Windows 询问时点<b>“是”(Yes)</b>。')],
    [T('Type the Wi-Fi name and password', '输入 Wi-Fi 名称和密码'), T('Copy them from the phone. You only do this <b>the first time</b>.', '照着手机上显示的输入。<b>只有第一次</b>需要输入。')],
    [T('Click Connect', '点 Connect'), T('The app joins the phone’s Wi-Fi and starts the VPN <b>by itself</b>.', '程序会<b>自动</b>连上手机的 Wi-Fi 并打开 VPN。')],
    [T('The laptop is online', '电脑上网了'), T('Keep the phone sharing while you use it.', '使用时，手机要一直保持分享。')],
  ],
};
TEXT.laptop[0] = TEXT.phone[0]; TEXT.laptop[1] = TEXT.phone[1];

const beats = []; { let t = 0, s = {}, step = 0; for (const b of GUIDE === 'phone' ? phone : laptop) { const prev = s; s = { ...s, ...b.set }; step = b.step || step; beats.push({ ...b, t, prev, s, step }); t += b.d; } }
const total = beats.at(-1).t + beats.at(-1).d, texts = TEXT[GUIDE], STEPS = texts.length;
const ease = (p) => (p <= 0 ? 0 : p >= 1 ? 1 : p * p * (3 - 2 * p)), mix = (a, b, p) => a + (b - a) * p;

function devices(s, f) {
  const A = s.a === 'home' ? home('aapp') : host(s, s.on, s.hl);
  const tag = (a, b, x) => `<div class="tag" style="font-size:${x}px;top:${-x * 2}px">${a} <span>${b}</span></div>`;
  const place = (x, y, k, o, html, w, h) => `<div class="dev" style="transform:translate(${x}px,${y}px) scale(${k});opacity:${o};width:${w}px;height:${h}px">${html}</div>`;
  const pa = tag(T('PHONE 1', '手机 1'), s.on ? T('sharing', '正在分享') : T('has internet', '有流量'), 22) + `<div class="phone">${A}</div>`;
  if (GUIDE === 'phone') {
    const B = s.b === 'wifi' ? wifi(s.dlg, s.typed, s.joined) : s.b === 'web' ? online() : s.b === 'client' ? client(s.vpn, s.ask) : s.b === 'host' ? host(s, 0, 0, 'clienttab') : home('bapp');
    const pb = tag(T('PHONE 2', '手机 2'), T('needs internet', '需要上网'), 22) + `<div class="phone">${B}</div>`;
    if (TALL) return place(mix(190, -420, f), 262, .885, 1 - f, pa, 384, 764) + place(mix(740, 190, f), 262, .885, f, pb, 384, 764);
    const ka = mix(.83, .7, f), kb = mix(.7, .83, f);
    return place(452, 384 - 382 * ka, ka, mix(1, .5, f), pa, 384, 764) + place(1230 - 384 * kb, 384 - 382 * kb, kb, mix(.5, 1, f), pb, 384, 764);
  }
  const vw = TALL ? 620 : 960, vh = 600;
  const x = Math.min(0, Math.max(vw - 960 * s.cz, vw / 2 - s.cx * s.cz)), y = Math.min(0, Math.max(vh - 600 * s.cz, vh / 2 - s.cy * s.cz));
  const L = tag(T('LAPTOP', '电脑'), T('needs internet', '需要上网'), 26) + `<div class="lap" style="width:${vw + 24}px"><div class="lid"><div class="win"><div class="desk" style="transform:translate(${x}px,${y}px) scale(${s.cz})">${desk(s)}</div></div></div><div class="basee"></div></div>`;
  if (TALL) return place(mix(190, -420, f), 262, .885, 1 - f, pa, 384, 764) + place(mix(760, 42, f), 300, .985, f, L, vw + 24, 654);
  const kl = mix(.5, .78, f), kp = mix(.83, .28, f);
  return place(mix(748, 440, f), 372 - 327 * kl, kl, mix(.5, 1, f), L, vw + 24, 654) + place(mix(452, 48, f), mix(384 - 382 * .83, 428, f), kp, 1, pa, 384, 764);
}
const spot = (id) => { const all = [document, $('.real')?.shadowRoot].flatMap((d) => (d ? [...d.querySelectorAll(`[data-t="${id}"]`)] : [])), e = all[0]; if (all.length !== 1) throw new Error(`${all.length} targets called ${id}`); const r = e.getBoundingClientRect(); return [r.left + r.width * (e.className === 'btn' ? .82 : .5), r.top + r.height / 2]; }; // beside the words of a wide button
let shown = '';
window.draw = (time) => {
  const b = beats.findLast((x) => time >= x.t) || beats[0], lt = time - b.t, s = { ...b.s, t: time };
  for (const k of SLIDE) if (typeof b.s[k] === 'number') s[k] = mix(b.prev[k] ?? (k === 'focus' ? 0 : b.s[k]), b.s[k], ease(lt / .6));
  if (b.step === 1 && !b.prev.a) s.focus = 0;
  if (b.type) s[b.type === 1 ? 'typed' : b.type] = Math.min(b.type === 'name2' ? SSID.length : 8, Math.max(0, Math.floor((lt - (b.type === 1 ? .5 : .9)) / (b.type === 'name2' ? .12 : .19))));
  const [title, body] = texts[b.step - 1];
  $('#num').textContent = T(`Step ${b.step} of ${STEPS}`, `第 ${b.step} 步，共 ${STEPS} 步`); $('#title').innerHTML = title; $('#body').innerHTML = body;
  $('#dots').innerHTML = texts.map((_, n) => { const m = beats.filter((x) => x.step === n + 1), a = m[0].t, e = m.at(-1).t + m.at(-1).d; return `<i><u style="width:${Math.round(100 * Math.min(1, Math.max(0, (time - a) / (e - a))))}%"></u></i>`; }).join('');
  $('#devs').innerHTML = devices(s, s.focus);
  const real = $('.real'); if (real) real.attachShadow({ mode: 'open' }).innerHTML = app(s);
  // the finger: glides to the next target and presses it just before the beat ends
  const at = b.tap && spot(b.tap), ptr = $('#ptr'), rip = $('#rip'), left = b.d - lt; ptr.style.opacity = rip.style.opacity = 0;
  if (at) {
    const p = ease((lt - (b.type ? 2.1 : .7)) / .7), k = left < .35 ? .72 : 1;
    ptr.style.cssText = `opacity:${p};left:${at[0] + (1 - p) * 70}px;top:${at[1] + (1 - p) * 110}px;transform:scale(${k * (TALL ? 1.25 : 1)})`;
    if (left < .35) { const r = 30 + (.35 - left) * 170; rip.style.cssText = `opacity:${left / .35};left:${at[0] - r}px;top:${at[1] - r}px;width:${2 * r}px;height:${2 * r}px`; }
  }
};
// For each step, a moment that shows it best: just before the finger presses, or the result.
const STILL = GUIDE === 'phone' ? [1, 3, 5, 9, 10, 12] : [1, 3, 4, 7, 8, 13];
window.info = { total, taps: beats.filter((b) => b.tap).map((b) => [b.t + b.d - .2, b.tap, b.step]), stills: STILL.map((n) => beats[n].t + beats[n].d - (beats[n].tap ? .5 : .4)), steps: texts.map(([a, b]) => [a, b.replace(/<[^>]+>/g, '')]) };
draw(+Q.get('t') || 0);
if (Q.get('play')) { const t0 = performance.now(); const f = () => { draw(((performance.now() - t0) / 1000) % total); requestAnimationFrame(f); }; f(); }
