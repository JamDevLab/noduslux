// Renders the feature overview (1280 px wide) to docs/features.png. Same approach as make-social.mjs:
// headless Chrome over the DevTools protocol, no npm packages. Usage: node tools/make-features.mjs
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const OUT = path.join(ROOT, 'docs', 'features.png');
const PROFILE = path.join(ROOT, '.tools', 'chrome-features');
const browser = [process.env.CHROME, '/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'].find((b) => b && fs.existsSync(b));
if (!browser) { console.error('No Chrome/Chromium found (set CHROME).'); process.exit(1); }

const GROUPS = [
  ['Network', ['Ping and traceroute with ASN', 'DNS lookup and benchmark', 'Speed test and iperf3', 'Port scan, whois, MTU, TLS', 'MQTT, SNMP, HTTP builder']],
  ['Wi-Fi', ['Channel graph 2.4, 5, 6 GHz', '802.11k/v/r', 'Mesh grouping', 'Roaming test']],
  ['Bluetooth LE', ['Scanner with radar', 'GATT explorer', 'iBeacon and Eddystone sender', 'Tracker search with sound']],
  ['Checks', ['VPN and IPv6', 'Captive portal', 'DNS leak', 'NTP offset']],
  ['Router', ['FRITZ!Box via TR-064', 'DSL, hosts, Wi-Fi, calls', 'Mesh overview', 'UPnP-IGD']],
  ['Devices', ['LAN scan per network', 'Names via mDNS, NetBIOS, SSDP', 'Notes and device icons', 'Wake-on-LAN']],
  ['ESP32 module', ['USB-C or Bluetooth LE', 'Channel survey and heatmap', 'pcap export with radiotap', 'BLE capture, probe, DHCP check', 'Firmware update and custom flash']],
];
const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;');
const icon = `data:image/svg+xml;base64,${fs.readFileSync(path.join(ROOT, 'docs/icon.svg')).toString('base64')}`;
const html = `<!doctype html><meta charset="utf-8"><style>
*{box-sizing:border-box;margin:0}body{width:1280px;background:#0f1514;color:#e6efec;font:16px/1.4 system-ui,sans-serif;padding:40px}
header{display:flex;align-items:center;gap:16px;margin-bottom:28px}header img{width:56px}h1{font-size:34px}header span{color:#8fa39d;font-size:18px;margin-left:8px}
.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:20px}
.card{background:#16201e;border:1px solid #34453f;border-top:4px solid #0F766E;border-radius:12px;padding:18px 20px}
.card.wide{grid-column:span 2}.card.wide ul{columns:2}
h2{font-size:19px;color:#5eead4;margin-bottom:10px}ul{list-style:none;padding:0}li{padding:3px 0 3px 16px;position:relative;color:#cfdcd8}
li::before{content:"";position:absolute;left:0;top:.65em;width:7px;height:7px;border-radius:50%;background:#0F766E}
</style><header><img src="${icon}"><h1>NodusLux<span>Network tools for Android</span></h1></header><div class="grid">
${GROUPS.map(([t, l], i) => `<div class="card${i === GROUPS.length - 1 ? ' wide' : ''}"><h2>${esc(t)}</h2><ul>${l.map((x) => `<li>${esc(x)}</li>`).join('')}</ul></div>`).join('')}
</div>`;

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
fs.mkdirSync(PROFILE, { recursive: true });
const port = 9300 + Math.floor(Math.random() * 500);
const chrome = spawn(browser, ['--headless=new', `--remote-debugging-port=${port}`, `--user-data-dir=${PROFILE}`, '--no-first-run', '--disable-gpu', '--hide-scrollbars', 'about:blank'], { stdio: 'ignore' });
process.on('exit', () => chrome.kill());
try {
  let targets;
  for (let i = 0; i < 50 && !targets; i++) { try { targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json(); } catch { await sleep(200); } }
  if (!targets) throw new Error('Chrome did not start');
  const ws = new WebSocket(targets.find((t) => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((r) => ws.addEventListener('open', r));
  let id = 0; const pending = new Map();
  ws.addEventListener('message', (m) => {
    const d = JSON.parse(m.data);
    if (d.id && pending.has(d.id)) { const [res, rej] = pending.get(d.id); pending.delete(d.id); d.error ? rej(new Error(d.error.message)) : res(d.result); }
  });
  const cdp = (method, params = {}) => new Promise((res, rej) => { const n = ++id; pending.set(n, [res, rej]); ws.send(JSON.stringify({ id: n, method, params })); });
  await cdp('Page.enable');
  await cdp('Emulation.setDeviceMetricsOverride', { width: 1280, height: 900, deviceScaleFactor: 1, mobile: false });
  const { frameTree } = await cdp('Page.getFrameTree');
  await cdp('Page.setDocumentContent', { frameId: frameTree.frame.id, html });
  await sleep(500);
  const { result } = await cdp('Runtime.evaluate', { expression: 'document.body.scrollHeight', returnByValue: true });
  const { data } = await cdp('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: 0, width: 1280, height: result.value, scale: 1 } });
  fs.writeFileSync(OUT, Buffer.from(data, 'base64'));
  console.log(`Wrote ${path.relative(ROOT, OUT)} (${Math.round(fs.statSync(OUT).size / 1024)} KB)`);
} catch (e) { console.error(e.message); process.exitCode = 1; }
process.exit();
