#!/usr/bin/env node
// Capture viewport and full-page screenshots of the running site with headless Chrome,
// using only Node's built-in WebSocket (Node 22+) and the Chrome DevTools Protocol.
// No npm dependencies. Also reports console errors and verifies that AnalyticsPing
// sends /api/track on the initial load and on a client-side route change.
//
//   CHROME_PATH=/path/to/chrome-headless-shell node scripts/capture-screenshots.mjs [outDir]
//
// Env: CHROME_PATH (required unless a Playwright headless shell is in ~/.cache/ms-playwright),
//      BASE_URL (default http://localhost:8088), ONLY (a regex over "name-WxH"). Output defaults to .baseline/screenshots
// (gitignored). Intended for the local stack only: page loads POST /api/track rows.
//
// MEMORYCARD_PREVIEW=1 (with BASE_URL=http://localhost:5173, the Vite dev server) instead captures
// the Memorycard views on the synthetic development preview, in both themes and at tablet width
// too. A production build ignores ?preview, so this mode needs the dev server.
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const BASE_URL = (process.env.BASE_URL ?? 'http://localhost:8088').replace(/\/$/, '');
const OUT = process.argv[2] ?? '.baseline/screenshots';
const PREVIEW = process.env.MEMORYCARD_PREVIEW === '1';
// [name, path, theme?]; the Memorycard pages show their empty states while pwDEV has no game data.
const PAGES = PREVIEW ? [
  ['mc-overview', '/memorycard?preview=1'],
  ['mc-overview-night', '/memorycard?preview=1', 'night'],
  ['mc-overview-tie', '/memorycard?preview=1&date=2026-11-20'],
  ['mc-leaderboards', '/memorycard/leaderboards?preview=1&game=maptap&range=30d'],
  ['mc-leaderboards-tradle', '/memorycard/leaderboards?preview=1&game=tradle&range=all'],
  ['mc-players', '/memorycard/players?preview=1'],
  ['mc-player', '/memorycard/players/falcon?preview=1&game=maptap'],
  ['mc-player-night', '/memorycard/players/otter?preview=1&game=geohistory', 'night'],
  ['mc-analysis-maptap', '/memorycard/analysis?preview=1&game=maptap&range=30d'],
  ['mc-analysis-geohistory', '/memorycard/analysis?preview=1&game=geohistory&range=all'],
  ['mc-analysis-tradle', '/memorycard/analysis?preview=1&game=tradle&range=all'],
  ['mc-empty', '/memorycard?preview=empty'],
  ['mc-error', '/memorycard/leaderboards?preview=error'],
] : [['home', '/'], ['stats', '/stats'], ['status', '/status'],
  ['memorycard', '/memorycard'], ['mc-leaderboards', '/memorycard/leaderboards'],
  ['mc-players', '/memorycard/players'], ['mc-analysis', '/memorycard/analysis']];
// ONLY=<regex> limits the run to matching page names and sizes (e.g. ONLY='overview.*1440').
const ONLY = process.env.ONLY ? new RegExp(process.env.ONLY) : null;
const SIZES = PREVIEW ? [[1920, 1080], [1440, 900], [768, 1024], [390, 844], [320, 568]] : [[1440, 900], [390, 844], [320, 568]];
const SETTLE_MS = 3000; // motion fades run 1.8–2.0 s

if (!/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(BASE_URL)) {
  console.error(`Refusing to run against ${BASE_URL}: page loads write analytics rows. Local stack only.`);
  process.exit(2);
}

function findChrome() {
  if (process.env.CHROME_PATH) return process.env.CHROME_PATH;
  const root = join(homedir(), '.cache/ms-playwright');
  const dir = existsSync(root) && readdirSync(root).filter((d) => d.startsWith('chromium_headless_shell-')).sort().pop();
  const candidate = dir && join(root, dir, 'chrome-linux', 'chrome-headless-shell');
  const alt = dir && join(root, dir, 'chrome-headless-shell-linux64', 'chrome-headless-shell');
  return [candidate, alt].find((p) => p && existsSync(p));
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const chromePath = findChrome();
if (!chromePath) { console.error('No Chrome found; set CHROME_PATH.'); process.exit(2); }
mkdirSync(OUT, { recursive: true });

const chrome = spawn(chromePath, ['--headless', '--no-sandbox', '--disable-gpu', '--hide-scrollbars',
  '--remote-debugging-port=0', 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
const wsUrl = await new Promise((resolve, reject) => {
  let buf = '';
  chrome.stderr.on('data', (d) => { buf += d; const m = buf.match(/DevTools listening on (ws:\/\/\S+)/); if (m) resolve(m[1]); });
  chrome.on('exit', (c) => reject(new Error(`Chrome exited (${c})`)));
  setTimeout(() => reject(new Error('Chrome did not start')), 15000);
});

const ws = new WebSocket(wsUrl);
await new Promise((r, j) => { ws.onopen = r; ws.onerror = j; });
let nextId = 1;
const pending = new Map();
const listeners = [];
ws.onmessage = (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.id && pending.has(msg.id)) {
    const { resolve, reject } = pending.get(msg.id); pending.delete(msg.id);
    msg.error ? reject(new Error(msg.error.message)) : resolve(msg.result);
  } else if (msg.method) listeners.forEach((fn) => fn(msg));
};
const send = (method, params = {}, sessionId) => new Promise((resolve, reject) => {
  const id = nextId++; pending.set(id, { resolve, reject });
  ws.send(JSON.stringify({ id, method, params, ...(sessionId && { sessionId }) }));
});

async function openPage(width, height, theme) {
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
  const s = (m, p) => send(m, p, sessionId);
  // Each target starts with fresh storage; set the Memorycard theme before any page script runs,
  // and mark the tab as having seen the boot splash (D90), so captures show the dashboard.
  await s('Page.addScriptToEvaluateOnNewDocument', { source: `try { localStorage.setItem('theme', ${JSON.stringify(theme ?? 'paper')}); sessionStorage.setItem('mc-splash-seen', '1'); } catch {}` });
  const mobile = width < 768;
  await s('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile });
  if (mobile) await s('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await Promise.all([s('Page.enable'), s('Runtime.enable'), s('Network.enable')]);
  return { s, sessionId, targetId };
}

function collect(sessionId) {
  const errors = []; const tracks = [];
  const fn = (msg) => {
    if (msg.sessionId !== sessionId) return;
    if (msg.method === 'Runtime.exceptionThrown') errors.push(msg.params.exceptionDetails.exception?.description ?? msg.params.exceptionDetails.text);
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') errors.push(msg.params.args.map((a) => a.value ?? a.description).join(' '));
    if (msg.method === 'Network.requestWillBeSent' && msg.params.request.url.includes('/api/track')) tracks.push(decodeURIComponent(new URL(msg.params.request.url).searchParams.get('path') ?? ''));
  };
  listeners.push(fn);
  return { errors, tracks };
}

async function load(s, url) {
  await s('Page.navigate', { url });
  await sleep(1500);
  // Scroll through the page so whileInView animations fire, then return to the top.
  await s('Runtime.evaluate', { awaitPromise: true, expression: `(async () => {
    for (let y = 0; y < document.documentElement.scrollHeight; y += innerHeight / 2) { scrollTo(0, y); await new Promise(r => setTimeout(r, 250)); }
    scrollTo(0, 0); })()` });
  await sleep(SETTLE_MS);
}

async function shot(s, file, full, width, height) {
  let params = { format: 'png' };
  const mobile = width < 768;
  if (full) {
    // Grow the viewport to the whole page and let it settle before capturing: capturing beyond
    // the viewport resizes the page mid-capture, and responsive charts can be caught re-measuring.
    const { cssContentSize: c } = await s('Page.getLayoutMetrics');
    const fullHeight = Math.min(Math.ceil(c.height), 12000);
    await s('Emulation.setDeviceMetricsOverride', { width, height: fullHeight, deviceScaleFactor: 1, mobile });
    await sleep(2000); // longer than Recharts' 1.5 s line animation after a resize
    const { cssContentSize: settled } = await s('Page.getLayoutMetrics');
    // The viewport now covers the page, so no captureBeyondViewport (it re-lays out the page
    // during the capture, which Recharts catches at the wrong width).
    params = { ...params, clip: { x: 0, y: 0, width: settled.width, height: Math.min(Math.ceil(settled.height), 12000), scale: 1 } };
  }
  const { data } = await s('Page.captureScreenshot', params);
  writeFileSync(file, Buffer.from(data, 'base64'));
  if (full) await s('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile });
}

let problems = 0;
let knownWarnings = 0;
for (const [w, h] of SIZES) {
  for (const [name, path, theme] of PAGES) {
    if (ONLY && !ONLY.test(`${name}-${w}x${h}`)) continue;
    const { s, sessionId, targetId } = await openPage(w, h, theme);
    const { errors, tracks } = collect(sessionId);
    await load(s, BASE_URL + path);
    await shot(s, join(OUT, `${name}-${w}x${h}.png`), false, w, h);
    await shot(s, join(OUT, `${name}-${w}x${h}-full.png`), true, w, h);
    const pathname = new URL(path, BASE_URL).pathname;
    const trackOk = tracks.some((t) => new URL(t, BASE_URL).pathname === pathname);
    // ?preview=error deliberately fails its requests. In dev mode React also warns about the
    // pre-existing boolean `shadow-xl` attribute in NavSocials on every page (production builds
    // don't log it); that one is reported separately rather than counted.
    const known = errors.filter((e) => PREVIEW && /non-boolean attribute/.test(e) && /shadow-xl/.test(e));
    const realErrors = path.includes('preview=error') ? [] : errors.filter((e) => !known.includes(e));
    if (known.length) knownWarnings++;
    if (!trackOk || realErrors.length) problems++;
    console.log(`${name.padEnd(6)} ${w}x${h}  track:${trackOk ? 'ok' : 'MISSING'}  console errors: ${realErrors.length}${realErrors.length ? '\n    ' + realErrors.join('\n    ') : ''}`);
    await send('Target.closeTarget', { targetId });
  }
}

// Client-side navigation: AnalyticsPing must fire on route changes, not only full loads.
if (!PREVIEW) {
  const { s, sessionId, targetId } = await openPage(1440, 900);
  const { tracks } = collect(sessionId);
  await load(s, BASE_URL + '/');
  const { result } = await s('Runtime.evaluate', { expression: `(() => { const a = document.querySelector('a[href="/stats"]'); if (!a) return false; a.click(); return true; })()` });
  await sleep(1500);
  const ok = result.value === true && tracks.includes('/stats');
  if (!ok) problems++;
  console.log(`client-side nav / -> /stats  track:${ok ? 'ok' : 'MISSING'}  (track paths seen: ${tracks.join(', ')})`);
  await send('Target.closeTarget', { targetId });
}

ws.close();
chrome.kill();
if (knownWarnings) console.log(`Known pre-existing dev warning (NavSocials shadow-xl attribute) seen on ${knownWarnings} page load(s).`);
console.log(problems ? `${problems} problem(s).` : 'All page checks passed.');
process.exit(problems ? 1 : 0);
