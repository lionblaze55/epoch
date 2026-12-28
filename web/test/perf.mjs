// End-to-end walkthrough of dist/Epoch.html in Chromium, writing a screenshot of every screen.
// The native folder picker can't be automated, so window.showDirectoryPicker is replaced with
// a handle that reads/writes a REAL folder on disk through Node; the page's own store.js runs
// unchanged against it.  Usage: node test/e2e.mjs   (CHROME_PATH=/path/to/chrome optional)
import { chromium } from 'playwright-core';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const page_url = 'file://' + path.resolve(here, '../dist/Epoch.html');
const OUT = path.resolve(here, '../shots');
const FOLDER = path.resolve(here, '../.e2e-folder/Budget');
fs.rmSync(OUT, { recursive: true, force: true });
fs.mkdirSync(OUT, { recursive: true });
fs.rmSync(path.dirname(FOLDER), { recursive: true, force: true });
fs.mkdirSync(FOLDER, { recursive: true });
for (const f of fs.readdirSync(path.join(here, 'fixture'))) fs.copyFileSync(path.join(here, 'fixture', f), path.join(FOLDER, f));

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const errors = [];
let n = 0;
const W = 1440, H = 900;

const shim = `(() => {
  const root = ${JSON.stringify(FOLDER)};
  const b64ToBytes = (b) => Uint8Array.from(atob(b), (c) => c.charCodeAt(0));
  const bytesToB64 = (u) => { let s = ''; for (let i = 0; i < u.length; i += 0x8000) s += String.fromCharCode.apply(null, u.subarray(i, i + 0x8000)); return btoa(s); };
  class TestFile {
    constructor(dir, name) { this.kind = 'file'; this.name = name; this.path = dir + '/' + name; }
    async getFile() { const r = await window.__fsRead(this.path); return new File([b64ToBytes(r.b64)], this.name, { lastModified: r.mtime }); }
    async createWritable(opts) {
      let buf = new Uint8Array(0); let pos = 0; const self = this;
      if (opts && opts.keepExistingData) buf = b64ToBytes((await window.__fsRead(this.path)).b64);
      return {
        async seek(p) { pos = p; },
        async write(d) {
          const bytes = typeof d === 'string' ? new TextEncoder().encode(d) : new Uint8Array(d);
          if (pos + bytes.length > buf.length) { const nb = new Uint8Array(pos + bytes.length); nb.set(buf); buf = nb; }
          buf.set(bytes, pos); pos += bytes.length;
        },
        async truncate(len) { buf = buf.slice(0, len); },
        async close() { await window.__fsWrite(self.path, bytesToB64(buf)); } // swap-in, like Chrome
      };
    }
  }
  class TestDir {
    constructor(p) { this.kind = 'directory'; this.path = p; this.name = p.split('/').pop(); }
    async *entries() { for (const e of await window.__fsList(this.path)) if (e.isFile) yield [e.name, new TestFile(this.path, e.name)]; }
    async getFileHandle(name, opts) {
      if (!(await window.__fsExists(this.path + '/' + name))) {
        if (!(opts && opts.create)) throw new DOMException('not found', 'NotFoundError');
        await window.__fsWrite(this.path + '/' + name, '');
      }
      return new TestFile(this.path, name);
    }
    async queryPermission() { return 'granted'; }
    async requestPermission() { return 'granted'; }
  }
  window.showDirectoryPicker = async () => new TestDir(root);
})();`;

const TODAY = new Date(2026, 11, 16, 12, 0, 0);

async function newPage(browser, { withPicker = true } = {}) {
  const ctx = await browser.newContext({ viewport: { width: W, height: H }, deviceScaleFactor: 1 });
  const page = await ctx.newPage();
  // Pin the page's clock so the walkthrough doesn't depend on the day it runs. The fixture folders hold
  // November and December 2026, so "today" is 16 December 2026; time still runs forward from there.
  await ctx.clock.install({ time: TODAY });
  await page.exposeFunction('__fsList', (p) => fs.readdirSync(p, { withFileTypes: true }).map((d) => ({ name: d.name, isFile: d.isFile() })));
  await page.exposeFunction('__fsExists', (p) => fs.existsSync(p));
  await page.exposeFunction('__fsRead', (p) => ({ b64: fs.readFileSync(p).toString('base64'), mtime: Math.floor(fs.statSync(p).mtimeMs) }));
  await page.exposeFunction('__fsWrite', (p, b64) => { const tmp = p + '.swp'; fs.writeFileSync(tmp, Buffer.from(b64, 'base64')); fs.renameSync(tmp, p); });
  await page.addInitScript(withPicker ? shim : 'delete window.showDirectoryPicker; window.showDirectoryPicker = undefined;');
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  page.on('pageerror', (e) => errors.push('PAGEERROR ' + e.message));
  return { ctx, page };
}

async function shot(page, name, opts = {}) {
  n++;
  await sleep(opts.wait ?? 250);
  const file = path.join(OUT, `${name}.png`);
  if (opts.height) { await page.setViewportSize({ width: opts.width || W, height: opts.height }); await sleep(200); }
  else if (opts.width) { await page.setViewportSize({ width: opts.width, height: H }); await sleep(200); }
  await page.screenshot({ path: file });
  if (opts.height || opts.width) await page.setViewportSize({ width: W, height: H });
}


const browser = await chromium.launch({ executablePath: process.env.CHROME_PATH || undefined });
try {
  const { ctx, page } = await newPage(browser);
  await page.goto(page_url);
  await page.click('#setupPick');
  await page.fill('#setupAuthor', 'Sam');
  await page.locator('#setupAuthor').dispatchEvent('input');
  await page.click('#setupDone');
  await page.waitForSelector('#view-insights .hero');
  await page.evaluate(() => {
    window.__long = [];
    new PerformanceObserver((l) => l.getEntries().forEach((e) => window.__long.push(Math.round(e.duration)))).observe({ type: 'longtask', buffered: false });
  });
  const res = {};
  for (const v of ['plan', 'activity', 'settings', 'insights', 'plan', 'insights']) {
    const ms = await page.evaluate(async (v) => {
      const t0 = performance.now();
      document.querySelector('.nav-item[data-view="' + v + '"]').click();
      await new Promise((r) => requestAnimationFrame(() => setTimeout(r, 0)));
      return performance.now() - t0;
    }, v);
    (res['switch→' + v] ||= []).push(Math.round(ms));
  }
  await page.click('.nav-item[data-view="plan"]');
  await page.waitForSelector('input.range');
  res['slider input (avg of 60, incl. frame)'] = await page.evaluate(async () => {
    const r = document.querySelector('input.range');
    const t0 = performance.now();
    for (let i = 0; i < 60; i++) {
      r.value = String(10 + (i % 20));
      r.dispatchEvent(new Event('input', { bubbles: true }));
      await new Promise((ok) => requestAnimationFrame(() => ok()));
    }
    return Math.round((performance.now() - t0) / 60 * 10) / 10;
  });
  res['folder reload (no changes)'] = await page.evaluate(async () => {
    const S = window.EpochStore; const m = document.querySelector('.month-label') ? null : null;
    const t0 = performance.now(); await S.loadView(new Date().toISOString().slice(0, 7)); return Math.round(performance.now() - t0);
  });
  res['long tasks >50ms'] = await page.evaluate(() => window.__long);
  console.log(JSON.stringify(res, null, 1));
  await ctx.close();
} finally { await browser.close(); }
