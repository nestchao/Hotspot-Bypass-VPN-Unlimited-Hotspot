// Films the 3D story of the website: the moving picture for the README, the same as a video, and the
// preview picture that other sites show next to a link. The website has to run: cd website && npm run dev
//   node story.mjs [address of the home page]
import { spawn } from 'node:child_process'; import { mkdirSync, mkdtempSync, rmSync, writeFileSync, existsSync } from 'node:fs'; import { tmpdir } from 'node:os'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url)), images = path.join(here, '../website/public/images'), out = path.join(here, 'out'); mkdirSync(out, { recursive: true });
const url = process.argv[2] ?? 'http://localhost:4321/Hotspot-Bypass-VPN-Unlimited-Hotspot/', FPS = 25;
const browser = [process.env.BROWSER_EXE, 'C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', '/usr/bin/google-chrome', '/usr/bin/chromium'].find((p) => p && existsSync(p));
const profile = mkdtempSync(path.join(tmpdir(), 'hbv-story-'));
const chrome = spawn(browser, ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', '--disable-background-networking', '--disable-component-update', '--disable-extensions', '--disable-sync', '--no-pings', '--host-resolver-rules=MAP * ~NOTFOUND , EXCLUDE localhost , EXCLUDE 127.0.0.1 , EXCLUDE fonts.googleapis.com , EXCLUDE fonts.gstatic.com', 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
const address = await new Promise((ok, no) => { let s = ''; chrome.stderr.on('data', (d) => { s += d; const m = s.match(/ws:\/\/\S+/); if (m) ok(m[0]); }); chrome.on('exit', () => no(new Error('browser ended: ' + s))); });
const tab = (await (await fetch(`http://127.0.0.1:${new URL(address).port}/json`)).json()).find((t) => t.type === 'page');
const sock = new WebSocket(tab.webSocketDebuggerUrl); await new Promise((r) => { sock.onopen = r; }); let id = 0; const wait = new Map();
sock.onmessage = (m) => { const d = JSON.parse(m.data); if (d.id) { wait.get(d.id)(d); wait.delete(d.id); } };
const cdp = (method, params = {}) => new Promise((ok, no) => { wait.set(++id, (d) => (d.error ? no(new Error(d.error.message)) : ok(d.result))); sock.send(JSON.stringify({ id, method, params })); });
const run = async (expression) => { const r = await cdp('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }); if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description); return r.result.value; };
const size = (width, height, sharp = 1) => cdp('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: sharp, mobile: false });
const shot = async (format) => Buffer.from((await cdp('Page.captureScreenshot', format === 'png' ? { format } : { format, quality: 95 })).data, 'base64');
const ffmpeg = (...args) => { const p = spawn('ffmpeg', ['-y', '-loglevel', 'error', ...args], { stdio: ['pipe', 'inherit', 'inherit'] }); return [p.stdin, new Promise((ok, no) => p.on('exit', (c) => (c ? no(new Error('ffmpeg ' + c)) : ok())))]; };
const film = path.join(out, 'story.mp4');
try {
  await cdp('Page.enable'); await size(1280, 720, 1.25); // 1600 x 900
  await cdp('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] });
  await cdp('Page.navigate', { url }); await new Promise((r) => setTimeout(r, 3000));
  // Only the story, over the whole picture, without what is there for a visitor to press.
  await run(`document.head.insertAdjacentHTML('beforeend', '<style>.top,astro-dev-toolbar,.stops,.quiet,main > :not(.story),footer{display:none!important}.story{height:100vh!important;min-height:0!important}.story .says{bottom:0!important}</style>'); document.fonts.ready.then(() => 1)`);
  // Time stands still between two pictures, so that every picture is exact.
  const step = `document.getAnimations().forEach((a) => { a.pause(); const end = a.effect.getComputedTiming().endTime, t = Number(a.currentTime ?? 0) + ${1000 / FPS}; if (t >= end) a.finish(); else a.currentTime = t; }); new Promise((r) => requestAnimationFrame(() => r(1)))`;
  const [pipe, filmed] = ffmpeg('-f', 'image2pipe', '-framerate', String(FPS), '-c:v', 'mjpeg', '-i', '-', '-c:v', 'libx264', '-preset', 'slow', '-crf', '14', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', film);
  const seconds = [1.4, 2.8, 3.6, 3.2, 3.6, 3.4];
  for (let scene = 0; scene < seconds.length; scene++) {
    if (scene) await run(`document.querySelector('.say:not([inert]) [data-next]').click()`);
    for (let n = 0; n < seconds[scene] * FPS; n++) { await run(step); if (!pipe.write(await shot('jpeg'))) await new Promise((r) => pipe.once('drain', r)); }
  }
  pipe.end(); await filmed;
  await size(1200, 630); for (let n = 0; n < 30; n++) await run(step);
  writeFileSync(path.join(images, 'share.jpg'), await shot('jpeg'));
  await ffmpeg('-i', film, '-vf', 'fps=15,scale=1280:-1:flags=lanczos', '-c:v', 'libwebp_anim', '-quality', '80', '-compression_level', '3', '-loop', '0', path.join(images, 'story.webp'))[1];
  console.log('done');
} finally { sock.close(); chrome.kill(); await new Promise((r) => setTimeout(r, 400)); try { rmSync(profile, { recursive: true, force: true, maxRetries: 5 }); } catch {} }
