// Opens the window with test data and tries every screen and button in it.
//   node dev/check.mjs [folder for pictures] [--real]
// With --real it only looks at the first screen with this computer's real state, without
// administrator rights, so that it cannot change anything.
import { execFileSync, spawn } from 'node:child_process';
import { chmod, copyFile, cp, mkdir, mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { join } from 'node:path';

const project = fileURLToPath(new URL('..', import.meta.url));
const port = process.argv.includes('--real') ? 9378 : 9377;
const real = process.argv.includes('--real');
const pictures = process.argv.slice(2).find((a) => a !== '--real');
if (pictures) await mkdir(pictures, { recursive: true });

// The window library has no way to let a program look inside, so this builds the window with a
// copy of the library in which one line is changed. The profile is a new one, so that nothing from earlier runs counts,
// and it stays offline: the browser part would download its extras again for every new profile.
const temp = await mkdtemp(join(tmpdir(), 'hbv-window-'));
const go = (...args) => execFileSync('go', args, { cwd: project, encoding: 'utf8' }).trim();
await cp(go('list', '-m', '-f', '{{.Dir}}', 'github.com/wailsapp/wails/v2'), join(temp, 'wails'), { recursive: true });
const source = join(temp, 'wails/internal/frontend/desktop/windows/frontend.go');
await chmod(source, 0o666);
const line = 'chromium.DataPath = opts.WebviewUserDataPath';
const code = await readFile(source, 'utf8');
if (!code.includes(line)) throw Error('the window library changed: adapt this check');
await writeFile(source, code.replace(line, `chromium.DataPath = ${JSON.stringify(join(temp, 'profile'))}
		chromium.AdditionalBrowserArgs = append(chromium.AdditionalBrowserArgs, "--remote-debugging-port=${port}", "--disable-background-networking", "--disable-component-update", "--host-resolver-rules=MAP * ~NOTFOUND")`));
for (const file of ['go.mod', 'go.sum']) await copyFile(join(project, file), join(temp, file));
go('mod', 'edit', `-replace=github.com/wailsapp/wails/v2=${join(temp, 'wails')}`, join(temp, 'go.mod'));
const exe = join(temp, 'window-check.exe');
go('build', '-modfile', join(temp, 'go.mod'), '-tags', 'desktop,production', '-ldflags', '-H windowsgui', '-o', exe, '.');
// With --wait the app does not ask for administrator rights.
const program = spawn(exe, [real ? '--wait=1' : '--test']);
const sleep = (ms) => new Promise((done) => setTimeout(done, ms));
let failed = 0;
const ok = (good, what) => { console.log((good ? 'ok    ' : 'WRONG ') + what); if (!good) failed++; };

try {
  let target;
  for (let i = 0; i < 60 && !target; i++) {
    await sleep(250);
    target = await fetch(`http://127.0.0.1:${port}/json`).then((r) => r.json()).then((l) => l.find((t) => t.type === 'page')).catch(() => null);
  }
  if (!target) throw Error('the window did not open');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((done) => { ws.onopen = done; });
  let id = 0;
  const waiting = new Map();
  ws.onmessage = ({ data }) => {
    const m = JSON.parse(data);
    if (m.id) { waiting.get(m.id)(m); waiting.delete(m.id); }
    if (m.method === 'Runtime.exceptionThrown') ok(false, 'error in the page: ' + (m.params.exceptionDetails.exception?.description ?? m.params.exceptionDetails.text));
  };
  const call = (method, params = {}) => new Promise((done) => { waiting.set(++id, done); ws.send(JSON.stringify({ id, method, params })); });
  const js = async (expression) => {
    const { result } = await call('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true, userGesture: true });
    if (result.exceptionDetails) throw Error(expression + ': ' + (result.exceptionDetails.exception?.description ?? result.exceptionDetails.text));
    return result.result.value;
  };
  await call('Runtime.enable');
  const until = async (expression, what, ms = 8000) => {
    for (const end = Date.now() + ms; Date.now() < end; await sleep(50)) if (await js(expression)) return ok(true, what);
    ok(false, what);
  };
  const click = async (selector) => {
    if (!await js(`(() => { const e = [...document.querySelectorAll(${JSON.stringify(selector)})].find((e) => e.checkVisibility()); if (!e || e.disabled) return false; e.click(); return true; })()`)) ok(false, 'no button to click: ' + selector);
  };
  const at = (name) => until(`document.querySelector('#${name}')?.checkVisibility()`, 'shows ' + name);
  // Nothing may stick out or be cut off, and every control needs a name and a size.
  const LOOK = `(() => { const bad = [];
    const m = document.querySelector('main'), w = innerWidth;
    if (m.checkVisibility() && m.scrollWidth > m.clientWidth) bad.push('main is too wide');
    for (const e of document.querySelectorAll('button, select, input, b, small, h1, p, label, strong')) { if (!e.checkVisibility() || e.closest('.unseen')) continue;
      const r = e.getBoundingClientRect(); const n = (e.id || e.textContent.trim().slice(0, 30));
      if (r.left < 0 || r.right > w + 1) bad.push('sticks out: ' + n);
      if (e.matches('button, select') && !e.closest('#test') && (r.height < 44 || r.width < 40)) bad.push('small: ' + n);
      if (e.matches('button') && !(e.textContent.trim() || e.ariaLabel || e.getAttribute('aria-labelledby'))) bad.push('no name: ' + e.outerHTML.slice(0, 60));
      if (e.scrollWidth > e.clientWidth + 1 && getComputedStyle(e).display !== 'inline' && !e.matches('input')) bad.push('cut off: ' + n); }
    return bad.join('; '); })()`;
  const look = async (name) => {
    const bad = await js(LOOK);
    ok(!bad, 'layout of ' + name + (bad ? ': ' + bad : ''));
    if (!pictures) return;
    await sleep(350);
    const { result } = await call('Page.captureScreenshot', { format: 'png' });
    await writeFile(join(pictures, name + '.png'), Buffer.from(result.data, 'base64'));
  };
  const state = () => js('window.go.main.App.State()');

  await until('document.body?.hidden === false', 'the page starts');
  console.log('      window', await js('innerWidth + " x " + innerHeight + ", scale " + devicePixelRatio'));
  if (real) {
    await sleep(6000);
    const s = await state();
    console.log('      ' + JSON.stringify({ ...s, log: s.log.length }));
    ok(!s.test && s.stage === 'idle' && !(await js(`document.querySelector('#test').checkVisibility()`)), 'shows the real state');
    ok(s.wifi && s.nearby && s.saved, 'finds the phone and its saved password');
    await at('ready'); await look('real-ready');
    await click('#ready [data-do=connect]'); await at('failed');
    ok((await state()).problem === 'rights', 'says that it needs administrator rights'); await look('real-rights');
    await click('nav [data-go=settings]'); await at('settings'); ok(await js(`document.querySelector('[data-setting=startup]').disabled`), 'starts with Windows only when installed'); await look('real-settings');
    throw null;
  }
  await at('form'); await look('1-first');
  await click('#joinnow'); await until(`document.querySelector('#wrong').textContent.includes('password that')`, 'asks for the password');
  await js(`document.querySelector('#password').value = 'short'`);
  await click('#joinnow'); await until(`document.querySelector('#wrong').textContent.includes('at least 8')`, 'refuses a short password');
  await click('#eye'); ok(await js(`document.querySelector('#password').type`) === 'text', 'shows the password');
  await click('#eye');
  await js(`document.querySelector('#password').value = 'k7mp4x9t'`);
  await click('#joinnow'); await at('connecting'); await sleep(1900); await look('2-connecting');
  await at('connected');
  ok(await js(`document.activeElement.textContent`) === 'You’re connected', 'the keyboard focus follows');
  await click('[data-show=connected]'); await until(`document.querySelector('#time').textContent.startsWith('1:12')`, 'shows the time'); await look('3-connected');
  await click('[data-show=offline]'); await until(`document.querySelector('#connectedtitle').textContent.includes('no internet')`, 'says when the phone is offline'); await look('3-offline');
  await click('[data-show=offline]');
  await click('nav [data-go=share]'); await at('share'); await look('4-share');
  await click('[value=cable]'); await until(`document.querySelector('#cable').checkVisibility()`, 'offers the network adapters');
  await click('[value=wifi]');
  await click('#startshare'); await at('sharing'); await until(`document.querySelector('#line').textContent.includes('1 device joined')`, 'the console joins'); await look('5-sharing');
  await click('[data-show=away]'); await at('noanswer'); await look('6-noanswer');
  await click('#noanswer [data-do=connect]'); await at('connecting'); await at('noanswer');
  ok((await state()).share.stage === 'on', 'sharing waits for the phone');
  await click('[data-show=back]'); await at('connected');
  await click('nav [data-go=share]'); await click('#stopshare'); await at('share');
  await click('nav [data-go=settings]'); await at('settings');
  ok(await js(`document.querySelector('#address').disabled`), 'the address is locked while connected'); await look('7-settings');
  await click('nav [data-go=connection]'); await click('#connected [data-do=disconnect]'); await at('ready'); await look('8-ready');
  for (const problem of ['notfound', 'password', 'phone', 'nowifi', 'rights', 'vpn']) {
    await click('[data-show=failed]'); await at(problem === 'password' ? 'form' : 'failed');
    ok((await state()).problem === problem, 'problem ' + problem); await look('9-problem-' + problem);
    if (problem === 'password') ok(await js(`document.querySelector('#wrong').textContent.includes('not accept')`), 'says that the password is wrong');
  }
  await click('#change'); await at('form'); await click('#back'); await at('failed');
  await click('#again'); await at('connecting'); await at('connected'); await click('#connected [data-do=disconnect]'); await at('ready');
  await click('nav [data-go=share]'); ok(await js(`document.querySelector('#startshare').disabled`), 'no sharing without the phone'); await look('9-share-off');
  await click('nav [data-go=settings]');
  const type = (what, text) => js(`(() => { const e = document.querySelector('#${what}'); e.value = '${text}'; e.dispatchEvent(new Event('change')); })()`);
  await type('address', '192.168.49.999'); ok((await state()).settings.address === '192.168.49.1' && await js(`document.querySelector('#wrongsetting').textContent !== ''`), 'refuses a wrong address');
  await type('address', '192.168.49.7'); await type('dns', '1.1.1'); ok(await js(`document.querySelector('#wrongsetting').textContent.includes('DNS')`), 'refuses a wrong DNS server');
  await type('port', '8081'); await type('dns', '1.1.1.1'); await sleep(100);
  { const s = (await state()).settings; ok(s.address === '192.168.49.7' && s.port === 8081 && s.dns === '1.1.1.1', 'keeps a new address, port and DNS server'); }
  for (const what of ['startup', 'auto']) { await click(`#settings [data-setting=${what}]`); await until(`document.querySelector('#settings [data-setting=${what}]').ariaChecked === 'true'`, 'switches ' + what); }
  await click('#settings [data-go=activity]'); await at('activity'); await look('10-activity');
  const lines = (await state()).log.length;
  ok(await js(`document.querySelectorAll('#log li').length`) === lines, `lists ${lines} entries`);
  await click('[data-go=guide]'); await at('guide'); await look('11-guide');
  await js(`document.querySelector('video').play()`); await until(`document.querySelector('video').currentTime > .3`, 'the video plays');
  await js(`document.querySelector('video').currentTime = 20`); await until(`!document.querySelector('video').seeking && document.querySelector('video').currentTime >= 19`, 'the video can jump');
  await click('#gotit'); await at('activity');
  await click('#clearlog'); await until(`!document.querySelector('#log li')`, 'clears the log');
  await click('nav [data-go=settings]');
  await type('theme', 'dark'); await until(`document.documentElement.dataset.theme === 'dark'`, 'dark colours'); await look('12-settings-dark');
  for (const [scene, name] of [['first', 'form'], ['ready', 'ready'], ['connected', 'connected'], ['away', 'noanswer'], ['failed', 'failed']]) { await click(`[data-show=${scene}]`); await at(name); await look('13-dark-' + name); }
  await click('[data-show=ready]'); await at('ready'); await click('#other'); await at('form'); await click('#back'); await at('ready');
  // a newer version
  ok(!await js(`document.querySelector('#update').checkVisibility()`), 'no message without an update');
  await click('nav [data-go=settings]'); await at('settings'); ok(await js(`document.querySelector('#version').textContent`) === 'Version 6.2.0' && !await js(`document.querySelector('#getnewer').checkVisibility()`), 'names its own version');
  await click('[data-show=connected]'); await click('[data-show=update]'); await until(`document.querySelector('#update').checkVisibility() && document.querySelector('#updatetext').textContent.includes('6.3.0')`, 'tells about a newer version'); await look('15-update-dark');
  await click('#update [data-do=download]'); ok((await state()).stage === 'connected', 'the download leaves the connection alone');
  await type('theme', 'light'); await sleep(100); await look('15-update');
  await call('Emulation.setDeviceMetricsOverride', { width: 844, height: 561, deviceScaleFactor: 1, mobile: false }); await look('15-update-small'); await call('Emulation.clearDeviceMetricsOverride');
  await click('#later'); await until(`!document.querySelector('#update').checkVisibility()`, 'the message closes');
  await click('nav [data-go=settings]'); await at('settings'); ok(await js(`document.querySelector('#getnewer').checkVisibility()`), 'the settings still offer it'); await look('15-update-settings');
  await click('nav [data-go=connection]');
  // the smallest window
  await call('Emulation.setDeviceMetricsOverride', { width: 844, height: 561, deviceScaleFactor: 1, mobile: false });
  await type('theme', 'light');
  for (const [scene, name] of [['first', 'form'], ['connected', 'connected'], ['away', 'noanswer'], ['failed', 'failed']]) { await click(`[data-show=${scene}]`); await at(name); await look('14-small-' + name); }
  await click('nav [data-go=settings]'); await at('settings'); await look('14-small-settings');
  await click('nav [data-go=share]'); await look('14-small-share');
  await click('[data-go=guide]'); await look('14-small-guide');
  ws.close();
} catch (e) { if (e) ok(false, e.message); } finally {
  program.kill();
  await sleep(700);
  await rm(temp, { recursive: true, force: true, maxRetries: 5, retryDelay: 300 }).catch(() => {});
}
console.log(failed ? failed + ' wrong' : 'all right');
process.exit(failed ? 1 : 0);
