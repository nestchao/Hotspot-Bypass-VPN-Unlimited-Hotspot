// Draws the State that Go sends, and tells Go what the user wants.
const app = window.go.main.App;
const $ = (id) => document.getElementById(id);
const all = (what) => document.querySelectorAll(what);

const ICON = {
  net: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18"/>',
  phone: '<rect x="7" y="2.5" width="10" height="19" rx="2.2"/><path d="M11 18.5h2"/>',
  pc: '<rect x="4" y="4.5" width="16" height="11" rx="1.6"/><path d="M2 19h20"/>',
  pad: '<path d="M7.5 7h9a5 5 0 0 1 4.9 4l.9 4.6a2.6 2.6 0 0 1-4.6 2L16 15H8l-1.7 2.6a2.6 2.6 0 0 1-4.6-2l.9-4.6A5 5 0 0 1 7.5 7z"/><path d="M8 9.8v3M6.5 11.3h3M15.5 11.3h.01M17.7 10.3h.01"/>',
  play: '<circle cx="12" cy="12" r="9"/><path d="M10 8.5l5.5 3.5-5.5 3.5z"/>',
  eye: '<path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="3"/>',
  copy: '<rect x="8.5" y="8.5" width="12" height="12" rx="2"/><path d="M15.5 8.5v-3a2 2 0 0 0-2-2h-8a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h3"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  cross: '<path d="M7 7l10 10M17 7L7 17"/>',
  down: '<path d="M12 4v15M6 13l6 6 6-6"/>',
  wifi: '<path d="M2.5 9.5a14 14 0 0 1 19 0M5.8 13a9 9 0 0 1 12.4 0M9 16.4a4.3 4.3 0 0 1 6 0M12 19.8h.01"/>',
  cable: '<path d="M8 3v5M16 3v5"/><rect x="5" y="8" width="14" height="6" rx="1.5"/><path d="M12 14v7"/>',
};
const icon = (name) => `<svg data-icon="${name}" viewBox="0 0 24 24" aria-hidden="true">${ICON[name]}</svg>`;
for (const e of all('svg[data-icon]')) {
  e.setAttribute('viewBox', '0 0 24 24');
  e.setAttribute('aria-hidden', 'true');
  e.innerHTML = ICON[e.dataset.icon];
}

let state;
let page = 'connection'; // or share, settings, activity, guide
let before = 'connection'; // the page to go back to from the guide
let other = false; // the user wants another phone
let how = 'wifi';
let shown = '';
let later = ''; // the version that the user does not want now

// What to say when connecting failed: a title, a sentence, things to check and the button.
const phoneName = () => state.wifi || 'your phone';
const PROBLEM = {
  nowifi: () => ['Turn on this laptop’s Wi-Fi', 'It is off, or this laptop has none. The app needs it to reach your phone.', ['Turn off airplane mode.', 'Turn on Wi-Fi in your system’s settings.']],
  notfound: () => ['Your phone’s Wi-Fi isn’t there', `This laptop can’t find ${phoneName()}.`, ['On the phone, open the app and tap START SERVICE.', 'Keep the phone close to this laptop.', 'Check that the phone shows the same Wi-Fi name.']],
  phone: () => ['Your phone isn’t answering', 'This laptop is on its Wi-Fi, but the app there doesn’t answer.', ['On the phone, open the app and check that sharing is on.', 'Turn off Battery Saver on the phone, then start sharing again.', 'In Settings here, the phone address and port should be the ones that the phone shows.']],
  rights: () => state.system === 'windows'
    ? ['Windows needs your permission', 'The app changes this laptop’s network settings, so Windows asks first.', ['Click the button below.', 'In the question from Windows, click Yes.'], 'Ask again']
    : ['The VPN needs your permission', 'The app changes this laptop’s network settings, so your system asks for a password.', ['Click the button below.', 'Type the password of this laptop.'], 'Ask again'],
  vpn: () => ['The VPN didn’t start', 'Something on this laptop got in the way.', ['Turn off other VPN apps.', 'Restart this laptop and try again.']],
};

// Which section to show.
function screen() {
  if (page === 'connection' && state.stage === 'idle' && state.problem) return state.problem === 'password' || other ? 'form' : 'failed';
  if (page === 'connection') return state.stage !== 'idle' ? state.stage : state.saved && !other ? 'ready' : 'form';
  if (page === 'share' && ['on', 'stopping'].includes(state.share.stage)) return 'sharing';
  return page;
}

const setText = (e, text) => { if (e.textContent !== text) e.textContent = text; };
const setHTML = (e, html) => { if (e.shown !== html) e.innerHTML = e.shown = html; };

function drawLine() {
  const { stage, step, share, saved, nearby } = state;
  const on = stage === 'connected';
  const lost = stage === 'noanswer';
  const joining = stage === 'connecting';
  const answers = joining && step > 1;
  const sharing = ['on', 'stopping'].includes(share.stage);
  // name, icon, words, look of the circle, look of the line above it
  const nodes = [
    ['Internet', 'net', on && state.offline ? 'The phone is offline' : on ? 'Online' : lost ? 'Unknown' : joining ? 'Not checked yet' : 'Waiting', on ? (state.offline ? 'bad' : 'ok') : ''],
    ['Your phone', 'phone', on ? 'Connected' : lost ? 'Not answering' : answers ? 'Answering' : joining ? 'Connecting' : saved && nearby ? 'Found nearby' : 'Looking for it',
      lost ? 'bad' : on || answers || (!joining && saved && nearby) ? 'ok' : '', on && !state.offline ? 'ok' : ''],
    ['This laptop', 'pc', sharing && on ? 'Sharing' : on ? 'On the VPN' : lost ? 'Waiting for it' : 'On', 'ok', on || answers ? 'ok' : lost ? 'bad' : joining || (saved && nearby) ? 'busy' : ''],
  ];
  if (share.possible) {
    nodes.push(['Console', 'pad', !sharing ? 'Not sharing' : lost ? 'Waiting' : share.devices === 0 ? 'Waiting for it to join' : share.devices === 1 ? '1 device joined' : share.devices + ' devices joined',
      sharing && on && share.devices ? 'ok' : '', sharing && on ? (share.devices ? 'ok' : 'busy') : '']);
  }
  $('panel').className = on ? 'on' : lost ? 'bad' : '';
  setHTML($('line'), nodes.map(([name, pic, words, look, gap], i) => (i ? `<li class="gap ${gap}" aria-hidden="true"><i></i>${gap === 'bad' ? 'No answer' : ''}</li>` : '')
    + `<li class="node ${look}"><span>${icon(pic)}</span><div><b>${name}</b><small>${words}</small></div></li>`).join(''));
}

function drawSteps() {
  setHTML($('steps'), ['Joining ' + phoneName(), 'Finding the phone', 'Starting the VPN', 'Checking the internet'].map((now, i) => {
    const done = ['Joined ' + phoneName(), 'The phone is answering', 'The VPN is on'][i];
    const look = i < state.step ? 'done' : i === state.step ? 'now' : '';
    const words = document.createElement('span');
    words.textContent = i < state.step ? done : now;
    return `<li class="${look}"${look === 'now' ? ' aria-current="step"' : ''}><i>${look === 'done' ? icon('check') : ''}</i>${words.outerHTML}</li>`;
  }).join(''));
}

function drawTraffic() {
  const { delays, down, up, seconds } = state.traffic;
  const figure = (id, number, unit) => setHTML($(id), `${number} <small>${unit}</small>`);
  const middle = [...delays.slice(-10)].sort((a, b) => a - b)[Math.min(5, delays.length >> 1)];
  figure('delay', middle ?? '–', 'ms');
  figure('down', down < 10 ? down.toFixed(1) : Math.round(down), 'Mbps');
  figure('up', up < 10 ? up.toFixed(1) : Math.round(up), 'Mbps');
  if (seconds < 60) figure('time', seconds, 's');
  else if (seconds < 3600) figure('time', Math.floor(seconds / 60), 'min');
  else figure('time', Math.floor(seconds / 3600) + ':' + String(Math.floor(seconds / 60) % 60).padStart(2, '0'), 'h');

  const top = Math.max(130, ...delays) * 1.03;
  const y = (ms) => (111 - ms / top * 111).toFixed(1);
  const from = 300 - delays.length;
  const path = delays.map((ms, i) => (i ? 'L' : 'M') + (from + i) + ' ' + y(ms)).join('');
  const chart = $('chart');
  chart.querySelector('.delay').setAttribute('d', path);
  chart.querySelector('.area').setAttribute('d', path && `${path}L299 111L${from} 111Z`);
  chart.querySelector('.lines').setAttribute('d', `M0 ${y(50)}H299M0 ${y(100)}H299`);
  chart.setAttribute('aria-label', `Delay in the last 5 minutes: highest ${Math.max(0, ...delays)} milliseconds`);
}

function drawShare() {
  const { stage, cables, mode, name, password } = state.share;
  const free = stage === 'off';
  const connected = state.stage === 'connected';
  if (!free) how = mode;
  for (const e of all('[name=how]')) { e.checked = e.value === how; e.disabled = !free; }
  $('hotspotnote').hidden = how !== 'wifi';
  $('cablenote').hidden = how !== 'cable';
  const options = cables.length ? cables : [{ id: '', name: 'No network adapter found' }];
  if ($('cable').shown !== JSON.stringify(options)) {
    const old = $('cable').value;
    $('cable').replaceChildren(...options.map((c) => new Option(c.name, c.id)));
    if (cables.some((c) => c.id === old)) $('cable').value = old;
    $('cable').shown = JSON.stringify(options);
  }
  $('cable').disabled = !free || !cables.length;
  setText($('startshare'), free ? 'Start sharing' : 'Starting…');
  $('startshare').disabled = !free || !connected || (how === 'cable' && !cables.length);
  $('sharefirst').hidden = connected;

  $('hotspot').hidden = mode !== 'wifi';
  setText($('sharename'), name);
  setText($('sharepassword'), password);
  setText($('sharetext'), mode === 'wifi' ? 'On the console, open its network settings and join this Wi-Fi.' : 'Plug the cable into the console and choose a wired connection. It needs no other settings.');
  setText($('stopshare'), stage === 'stopping' ? 'Stopping…' : 'Stop sharing');
  $('stopshare').disabled = stage === 'stopping';
  for (const e of all('.shareproblem')) setText(e, state.share.problem);
}

const FIELDS = ['address', 'port', 'dns'];
function drawSettings() {
  const s = state.settings;
  for (const e of all('[data-setting]')) e.setAttribute('aria-checked', s[e.dataset.setting]);
  const windows = state.system === 'windows';
  setText($('startuptext'), windows ? 'Start with Windows' : 'Start when I sign in');
  setText($('startupnote'), state.canStart ? 'Opens minimised' : 'Only when the app is installed on this laptop');
  document.querySelector('[data-setting=startup]').disabled = !state.canStart;
  $('theme').value = s.theme;
  const locked = state.stage !== 'idle';
  setText($('advancednote'), locked ? 'Most people never change these. Disconnect first to edit them.' : 'Most people never change these.');
  for (const id of FIELDS) {
    $(id).disabled = locked;
    if (document.activeElement !== $(id) && !$(id).wrong) $(id).value = s[id];
  }
}

function drawUpdate() {
  const { version, newer } = state;
  const show = newer && newer !== later;
  if (show && $('update').hidden) setText($('news'), 'Update available');
  $('update').hidden = !show;
  setText($('updatetext'), `Version ${newer} is here. You have ${version}.`);
  setText($('version'), version ? 'Version ' + version : 'Test build');
  setText($('versionnote'), newer ? `Version ${newer} is here` : 'The app tells you when there is a new one. It asks GitHub once a day.');
  $('getnewer').hidden = !newer;
}

const dark = matchMedia('(prefers-color-scheme: dark)');
function drawTheme() {
  const theme = state.settings.theme;
  document.documentElement.dataset.theme = theme === 'system' ? (dark.matches ? 'dark' : 'light') : theme;
}

function drawProblem() {
  const [title, text, checks, button = 'Try again'] = (PROBLEM[state.problem] ?? PROBLEM.vpn)();
  setText($('failedtitle'), title);
  setText($('failedtext'), text);
  if ($('failedchecks').shown !== checks.join()) {
    $('failedchecks').shown = checks.join();
    $('failedchecks').replaceChildren(...checks.map((c) => { const e = document.createElement('li'); e.textContent = c; return e; }));
  }
  setText($('faileddetails'), state.details.charAt(0).toUpperCase() + state.details.slice(1));
  setText($('again'), button);
}

function drawLog() {
  const list = $('log');
  const key = JSON.stringify(state.log);
  if (list.shown === key) return;
  list.shown = key;
  const atEnd = list.scrollHeight - list.scrollTop - list.clientHeight < 40;
  list.replaceChildren(...state.log.map((e) => {
    const [row, time, text] = ['li', 'time', 'span'].map((tag) => document.createElement(tag));
    time.textContent = e.time;
    text.textContent = e.text;
    row.className = e.bad ? 'bad' : '';
    row.append(time, text);
    return row;
  }));
  $('copylog').disabled = $('clearlog').disabled = !state.log.length;
  if (atEnd) list.scrollTop = list.scrollHeight;
}

function draw() {
  if (page === 'share' && !state.share.possible) page = 'connection';
  if (state.stage !== 'idle') other = false;
  const now = screen();
  $('guide').hidden = now !== 'guide';
  $('panel').hidden = document.querySelector('main').hidden = now === 'guide';
  for (const e of all('main > section')) e.hidden = e.id !== now;
  for (const e of all('nav button')) {
    const here = e.dataset.go === page || (page === 'activity' && e.dataset.go === 'settings');
    here ? e.setAttribute('aria-current', 'page') : e.removeAttribute('aria-current');
  }
  document.querySelector('nav [data-go=share]').hidden = !state.share.possible;
  document.querySelector('[data-share]').hidden = !state.share.possible;
  setText(document.querySelector('[data-text=wifi]'), state.wifi || 'Your phone’s Wi-Fi');
  setText($('connectedtitle'), state.offline ? 'Your phone has no internet' : 'You’re connected');
  setText($('connectedtext'), state.offline ? 'This laptop reaches the phone, but the phone itself is offline. Turn on its mobile data.' : 'Every app on this laptop now uses your phone’s internet.');
  setText($('awaytext'), state.problem === 'elsewhere' ? 'This laptop is on another Wi-Fi now. Click Try now to go back to the phone’s.' : state.problem === 'nowifi' ? 'This laptop’s Wi-Fi is off. Turn it on, and the app reconnects by itself.' : 'The app keeps trying and reconnects by itself.');
  for (const e of all('[data-do=disconnect]')) { if (e.closest('#connecting')) continue; e.disabled = state.leaving; setText(e, state.leaving ? 'Disconnecting…' : 'Disconnect'); }
  if (state.problem) drawProblem();
  setText($('readytext'), state.nearby ? 'Your phone is sharing, and this laptop knows its Wi-Fi.' : 'Start sharing on the phone, then click Connect.');
  $('coach').hidden = !state.firstTime;
  $('joinnow').parentElement.classList.toggle('coached', state.firstTime);
  $('back').hidden = !state.saved;
  $('test').hidden = !state.test;
  drawTheme();
  drawLine();
  drawSteps();
  drawTraffic();
  drawShare();
  drawSettings();
  drawUpdate();
  if (now !== shown) {
    const first = !shown;
    shown = now;
    document.querySelector('main').scrollTop = 0;
    if (now === 'form') { $('name').value = state.wifi; $('password').value = ''; setText($('wrong'), state.problem === 'password' ? 'The phone did not accept this password. Copy it again from the phone.' : ''); }
    if (now !== 'guide') document.querySelector('video').pause();
    const title = document.querySelector(`#${now} h1`);
    if (!first) { title.focus({ preventScroll: true }); setText($('news'), title.textContent); }
  }
  if (now === 'activity') drawLog(); // after the section is there, so that it can scroll
}

function go(to) {
  if (to === 'guide' && page !== 'guide') before = page;
  page = to;
  draw();
}

async function copy(button, text) {
  const old = button.innerHTML;
  const label = button.getAttribute('aria-label');
  if (button.waiting) return;
  button.waiting = true;
  const ok = await app.Copy(text);
  if (label) button.innerHTML = icon(ok ? 'check' : 'cross');
  else button.textContent = ok ? 'Copied' : 'Couldn’t copy';
  setText($('news'), ok ? 'Copied' : 'Couldn’t copy');
  setTimeout(() => { button.innerHTML = old; button.waiting = false; setText($('news'), ''); }, 1500);
}

const setting = (change) => app.SetSettings({ ...state.settings, ...change });

const DO = { connect: () => app.Connect(state.wifi, ''), disconnect: () => app.Disconnect(), download: () => app.Download() };
for (const e of all('[data-go]')) e.addEventListener('click', () => go(e.dataset.go));
for (const e of all('[data-do]')) e.addEventListener('click', DO[e.dataset.do]);
for (const e of all('[data-show]')) e.addEventListener('click', () => { page = 'connection'; other = false; shown = 'test'; app.Show(e.dataset.show); });
for (const e of all('[data-copy]')) e.addEventListener('click', () => copy(e, $(e.dataset.copy).textContent));
for (const e of all('[data-setting]')) e.addEventListener('click', () => setting({ [e.dataset.setting]: !state.settings[e.dataset.setting] }));
for (const e of all('[name=how]')) e.addEventListener('change', () => { how = e.value; draw(); });

$('gotit').addEventListener('click', () => go(before));
$('other').addEventListener('click', () => { other = true; draw(); });
$('change').addEventListener('click', () => { other = true; draw(); });
$('again').addEventListener('click', async () => {
  if (state.problem === 'rights' && state.system === 'windows' && !state.test) await app.AskForRights();
  else if (state.saved) app.Connect(state.wifi, '');
  else { other = true; draw(); } // the password is not known yet
});
$('back').addEventListener('click', () => { other = false; draw(); });
$('later').addEventListener('click', () => { later = state.newer; draw(); });
$('closecoach').addEventListener('click', () => app.CloseGuide());
$('eye').addEventListener('click', () => {
  const show = $('password').type === 'password';
  $('password').type = show ? 'text' : 'password';
  $('eye').setAttribute('aria-pressed', show);
});
$('join').addEventListener('submit', (e) => {
  e.preventDefault();
  const name = $('name').value.trim();
  const password = $('password').value.trim();
  const wrong = !name ? ['name', 'Type the Wi-Fi name that the phone shows.']
    : password.length < 8 ? ['password', password ? 'The password has at least 8 characters.' : 'Type the password that the phone shows.'] : null;
  setText($('wrong'), wrong ? wrong[1] : '');
  if (wrong) $(wrong[0]).focus();
  else app.Connect(name, password);
});
$('startshare').addEventListener('click', () => app.StartSharing(how, $('cable').value));
$('stopshare').addEventListener('click', () => app.StopSharing());
$('theme').addEventListener('change', (e) => setting({ theme: e.target.value }));
$('copylog').addEventListener('click', () => copy($('copylog'), state.log.map((e) => `${e.time}  ${e.text}`).join('\n')));
$('clearlog').addEventListener('click', () => app.ClearLog());

const validAddress = (text) => /^\d{1,3}(\.\d{1,3}){3}$/.test(text) && text.split('.').every((n) => +n < 256);
const validPort = (text) => /^\d{1,5}$/.test(text) && +text > 0 && +text < 65536;
for (const id of FIELDS) {
  const address = id === 'address' || id === 'dns';
  $(id).addEventListener('change', () => {
    const text = $(id).value.trim();
    $(id).wrong = address ? !validAddress(text) : !validPort(text);
    $(id).setAttribute('aria-invalid', $(id).wrong);
    setText($('wrongsetting'), $('address').wrong ? 'The address looks like 192.168.49.1.' : $('dns').wrong ? 'The DNS server looks like 8.8.8.8.' : $('port').wrong ? 'A port is a number from 1 to 65535.' : '');
    if (!$(id).wrong) setting({ [id]: address ? text : +text });
  });
}
dark.addEventListener('change', () => state && drawTheme());

// The window could not close, because sharing is still on.
window.runtime.EventsOn('stuck', () => go('share'));
window.runtime.EventsOn('state', (s) => { state = s; draw(); });
state = await app.State();
draw();
document.body.hidden = false;
