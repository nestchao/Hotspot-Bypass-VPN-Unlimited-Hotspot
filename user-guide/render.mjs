// Makes the guide videos and step pictures from stage.html, with Chrome (or Edge) and ffmpeg.
//   node render.mjs [phone|laptop] [en|zh] [wide|tall] [stills|taps]     ("stills" makes only the step pictures, "taps" also one for each tap)
import { spawn } from 'node:child_process'; import { mkdirSync, mkdtempSync, writeFileSync, rmSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os'; import path from 'node:path'; import { fileURLToPath, pathToFileURL } from 'node:url'; import { createHash } from 'node:crypto';
const here = path.dirname(fileURLToPath(import.meta.url)), [guide = 'phone', lang = 'en', layout = 'wide', only] = process.argv.slice(2);
const [W, H] = layout === 'tall' ? [720, 1000] : [1280, 720], FPS = 25, out = path.join(here, 'out'), name = `${guide}-${lang}-${layout}`; mkdirSync(out, { recursive: true });
const browser = [process.env.BROWSER_EXE, 'C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', '/usr/bin/google-chrome', '/usr/bin/chromium'].find((p) => p && existsSync(p));
const profile = mkdtempSync(path.join(tmpdir(), 'hbv-guide-'));
// A new profile makes Chrome download 80 MB and more of extensions and models each time. The page needs no internet.
const OFFLINE = ['--disable-background-networking', '--disable-component-update', '--disable-extensions', '--disable-sync', '--no-pings', '--host-resolver-rules=MAP * ~NOTFOUND'];
const chrome = spawn(browser, ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', '--allow-file-access-from-files', ...OFFLINE, `--window-size=${W},${H}`, 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
const ws = await new Promise((ok, no) => { let s = ''; chrome.stderr.on('data', (d) => { s += d; const m = s.match(/ws:\/\/\S+/); if (m) ok(m[0]); }); chrome.on('exit', () => no(new Error('browser ended: ' + s))); });
const port = new URL(ws).port, tab = (await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find((t) => t.type === 'page');
const sock = new WebSocket(tab.webSocketDebuggerUrl); await new Promise((r) => { sock.onopen = r; }); let id = 0; const wait = new Map();
sock.onmessage = (m) => { const d = JSON.parse(m.data); if (d.id) { wait.get(d.id)(d); wait.delete(d.id); } };
const cdp = (method, params = {}) => new Promise((ok, no) => { wait.set(++id, (d) => (d.error ? no(new Error(d.error.message)) : ok(d.result))); sock.send(JSON.stringify({ id, method, params })); });
const run = async (expression) => { const r = await cdp('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }); if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text); return r.result.value; };
const shot = async (format = 'jpeg') => Buffer.from((await cdp('Page.captureScreenshot', format === 'png' ? { format } : { format, quality: 95 })).data, 'base64');
try {
  await cdp('Page.enable'); await cdp('Emulation.setDeviceMetricsOverride', { width: W, height: H, deviceScaleFactor: 1, mobile: false });
  await cdp('Page.navigate', { url: `${pathToFileURL(path.join(here, 'stage.html'))}?guide=${guide}&lang=${lang}&layout=${layout}` });
  for (let n = 0; n < 100 && !(await run('!!window.info && document.images.length>0 && [...document.images].every(i=>i.complete)')); n++) await new Promise((r) => setTimeout(r, 50));
  const info = await run('window.info');
  for (const [n, t] of info.stills.entries()) { await run(`draw(${t}); Promise.all([...document.images].map(i=>i.decode()))`); writeFileSync(path.join(out, `${name}-${n + 1}.png`), await shot('png')); }
  writeFileSync(path.join(out, `${name}.json`), JSON.stringify(info));
  if (only === 'taps') for (const [n, [t]] of info.taps.entries()) { await run(`draw(${t}); Promise.all([...document.images].map(i=>i.decode()))`); writeFileSync(path.join(out, `tap-${name}-${String(n + 1).padStart(2, '0')}.png`), await shot('png')); }
  if (!only) {
    const ff = spawn('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', FPS, '-c:v', 'mjpeg', '-i', '-', '-c:v', 'libx264', '-preset', 'medium', '-crf', '24', '-threads', '3', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', path.join(out, `${name}.mp4`)], { stdio: ['pipe', 'inherit', 'inherit'] });
    const done = new Promise((ok, no) => ff.on('exit', (c) => (c ? no(new Error('ffmpeg ' + c)) : ok()))); let last = '', img;
    for (let f = 0; f < info.total * FPS; f++) { const h = createHash('md5').update(await run(`draw(${f / FPS}); document.querySelector('#stage').innerHTML`)).digest('hex'); if (h !== last) { img = await shot(); last = h; } if (!ff.stdin.write(img)) await new Promise((r) => ff.stdin.once('drain', r)); }
    ff.stdin.end(); await done;
  }
  console.log(name, info.total.toFixed(1) + ' s');
} finally { sock.close(); chrome.kill(); await new Promise((r) => setTimeout(r, 400)); try { rmSync(profile, { recursive: true, force: true, maxRetries: 5 }); } catch {} }
