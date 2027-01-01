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
    async removeEntry(name) { await window.__fsRemove(this.path + '/' + name); }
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
  await page.exposeFunction('__fsRemove', (p) => fs.unlinkSync(p));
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
  // ── unsupported browser ──
  { const { ctx, page } = await newPage(browser, { withPicker: false });
    await page.goto(page_url); await shot(page, '01-unsupported-browser'); await ctx.close(); }

  // persistent context so IndexedDB/localStorage survive the "browser restart" at the end
  const { ctx, page } = await newPage(browser);
  await page.goto(page_url);
  await shot(page, '02-setup');
  await page.click('#setupPick');
  await page.fill('#setupAuthor', 'Sam');
  await page.locator('#setupAuthor').dispatchEvent('input');
  await shot(page, '03-setup-folder-chosen');
  await page.click('#setupDone');
  await page.waitForSelector('#view-insights .hero');

  // ── Insights ──
  await shot(page, '10-insights');
  await shot(page, '11-insights-full', { height: 1900 });
  await page.click('.seg button:has-text("Rings")');
  await shot(page, '12-insights-rings');
  await page.click('.seg button:has-text("Side by side")');
  // Hovering (or tapping) a bar explains the line through it.
  await page.locator('.cat-card .bar.clickable').first().scrollIntoViewIfNeeded();
  await page.locator('.cat-card:has-text("Groceries") .bar.clickable').hover();
  await page.waitForSelector('.cat-card:has-text("Groceries") .bar-tip', { state: 'visible' });
  await shot(page, '12a-insights-bar-explained');
  // Sorting the category cards.
  await page.selectOption('#catSort', 'spent');
  await page.locator('#catSort').scrollIntoViewIfNeeded();
  await shot(page, '12b-insights-sorted-most-spent');
  await page.selectOption('#catSort', 'plan');
  await page.locator('#dailyCard').scrollIntoViewIfNeeded();
  await shot(page, '12c-insights-by-day-and-biggest');
  // Per-person insights: pick someone to see only their spending.
  await page.locator('#peopleCard').scrollIntoViewIfNeeded();
  await shot(page, '13-insights-who-spent-what');
  await page.click('#peopleCard .person-row:has-text("Wife")');
  await page.waitForSelector('#personHero');
  await shot(page, '14-insights-one-person', { height: 1500 });
  await page.click('#insightPeople .person:has-text("Everyone")');

  // ── Quick add ──
  await page.click('.month-label');
  await page.keyboard.type('45.20+12.80');
  await page.click('#jotSave');
  await shot(page, '20-quickadd-needs-category');
  await page.click('.jot-cat:has-text("Groceries")');
  await page.fill('#jotNote', 'Kroger, split receipt');
  await shot(page, '21-quickadd-ready');
  await page.click('#jotSave');
  await sleep(500);
  await shot(page, '22-quickadd-saved');
  await page.click('.month-label');
  await page.keyboard.type('-19.99');
  await page.click('.jot-cat:has-text("Household")');
  await shot(page, '23-quickadd-refund');
  await page.keyboard.press('Escape');
  await page.click('.jot-cat:has-text("Household")');
  // Bills are folded away until asked for.
  if (await page.locator('.jot-cat:has-text("Mortgage")').count()) throw new Error('Bills should be folded by default');
  await page.click('#jotBills');
  await page.waitForSelector('.jot-cat:has-text("Mortgage")');
  await shot(page, '24-quickadd-bills-shown');
  await page.click('#jotBills');
  // Log something for a partner who hasn't used Epoch yet.
  await page.click('#whoSwitch');
  await page.waitForSelector('#whoMenu');
  await shot(page, '25-quickadd-switch-person');
  await page.fill('#whoNew', 'Alex');
  await page.press('#whoNew', 'Enter');
  await page.waitForSelector('#whoSwitch.other');
  await page.click('.month-label');
  await page.keyboard.type('18.50');
  await page.click('.jot-cat:has-text("Dining Out")');
  await page.fill('#jotNote', 'Lunch');
  await shot(page, '26-quickadd-for-partner');
  await page.click('#jotSave');
  await sleep(500);
  {
    const line = fs.readFileSync(path.join(FOLDER, fs.readdirSync(FOLDER).find((n) => /^tx-(?!android|linux-3fa1).*2026-12\.jsonl$/.test(n))), 'utf8').trim().split('\n').pop();
    const ev = JSON.parse(line);
    if (ev.author !== 'Alex' || ev.logged_by !== 'Sam') throw new Error('Expected author Alex logged_by Sam, got ' + line);
  }
  await page.click('#whoSwitch');
  await page.click('#whoMenu .who-item:has-text("Sam (you)")');

  // ── Plan ──
  await page.click('.nav-item[data-view="plan"]');
  await page.waitForSelector('#view-plan .cat-row');
  await shot(page, '30-plan');
  await page.locator('#planDonut .donut-seg[data-id="cat_groceries"]').dispatchEvent('mouseenter');
  await shot(page, '31-plan-hover-slice');
  await page.locator('#planDonut .donut-seg[data-id="cat_groceries"]').dispatchEvent('mouseleave');
  await shot(page, '32-plan-full-list', { height: 1650 });
  await page.click('button:has-text("Add category")');
  await page.keyboard.type('Pets');
  await page.locator('.cat-row').last().locator('.cat-amt input').fill('75');
  await sleep(1100);
  await page.locator('.cat-row').last().locator('button.chip-ic').click();
  await shot(page, '33-plan-icon-colour-picker');
  await page.locator('#lookColors button').nth(4).click();
  await page.locator('#lookIcons button[title="heart"]').click();
  await shot(page, '34-plan-icon-picked');
  await page.click('#lookDone');
  await sleep(1100);
  const savedPlan = JSON.parse(fs.readFileSync(path.join(FOLDER, 'plan-2026-12.json'), 'utf8'));
  if (savedPlan.categories.at(-1).icon !== 'heart') throw new Error('icon not saved: ' + JSON.stringify(savedPlan.categories.at(-1)));
  await page.locator('.cat-row').last().locator('button[title="Remove category"]').click();
  await shot(page, '35-plan-remove-confirm');
  await page.click('#confirmOk');
  await page.locator('.cat-row[data-id="cat_utilities"] .stamp-btn').click();
  await sleep(600);
  await shot(page, '36-plan-fixed-bill-logged');
  await page.fill('#incomeInput', '5000');
  await sleep(1300);
  await shot(page, '37-plan-over-allocated');
  await page.fill('#incomeInput', '6500');
  await sleep(1300);
  // A new month needs no setup: it runs on December's plan until something changes.
  await page.click('#nextMonth');
  await page.waitForSelector('#planNote');
  if (fs.existsSync(path.join(FOLDER, 'plan-2027-01.json'))) throw new Error('January should not have a plan file yet');
  await shot(page, '38-plan-new-month-carried-over');
  await page.fill('#incomeInput', '6800');
  await page.waitForSelector('#planNote', { state: 'detached', timeout: 8000 });
  if (!fs.existsSync(path.join(FOLDER, 'plan-2027-01.json'))) throw new Error('Editing January should create its plan file');
  await shot(page, '39-plan-own-version', { height: 1650 });
  {
    // Categories added to December later don't reach a January that has its own plan, so the Plan screen offers them.
    const decPlan = path.join(FOLDER, 'plan-2026-12.json'), janPlan = path.join(FOLDER, 'plan-2027-01.json');
    const decText = fs.readFileSync(decPlan, 'utf8');
    const jan = () => JSON.parse(fs.readFileSync(janPlan, 'utf8'));
    const addToDecember = (...cats) => {
      const p = JSON.parse(decText);
      cats.forEach(([id, name]) => p.categories.push({ id, name, color: '#F59E0B', icon: '', allocated: 80, rollover: true, fixed_recurring: false }));
      fs.writeFileSync(decPlan, JSON.stringify(p, null, 2));
    };
    addToDecember(['cat_pets', 'Pets'], ['cat_travel', 'Travel']);
    await page.waitForSelector('#planMissing:has-text("2 categories from December aren’t in January")', { timeout: 15000 });
    await page.evaluate(() => window.scrollTo(0, 0));
    await shot(page, '39a-plan-missing-categories');
    await page.click('#planMissing button:has-text("Add them")');
    await page.waitForSelector('#planMissing .missing', { state: 'detached' });
    await sleep(1300);
    const pets = jan().categories.find((c) => c.id === 'cat_pets');
    if (!pets || pets.allocated !== 80 || pets.rollover !== true) throw new Error('Pets should be back as it was: ' + JSON.stringify(pets));
    addToDecember(['cat_pets', 'Pets'], ['cat_travel', 'Travel'], ['cat_camp', 'Camp']);
    await page.waitForSelector('#planMissing:has-text("1 category from December isn’t in January")', { timeout: 15000 });
    await page.click('#planMissing button:has-text("Leave out")');
    await sleep(1300);
    if (await page.locator('#planMissing .missing').count() || jan().removed.join() !== 'cat_camp') throw new Error('Leave out should be remembered: ' + jan().removed);
    fs.writeFileSync(decPlan, decText);
  }
  await page.click('.nav-item[data-view="insights"]');
  await page.waitForSelector('text=Month-end forecast');
  await shot(page, '40-insights-upcoming-month');
  await page.click('#prevMonth');
  await page.waitForSelector('#view-insights .hero');

  // ── Activity ──
  await page.click('.nav-item[data-view="activity"]');
  await shot(page, '50-activity', { height: 1500 });
  await page.click('#view-activity .person:has-text("Wife")');
  await page.fill('#activitySearch', 'al');
  await shot(page, '51-activity-filtered');
  await page.fill('#activitySearch', '');
  await page.click('#view-activity .person:has-text("Everyone")');
  await page.locator('#view-activity .tx:has-text("Pho night")').hover();
  await page.locator('#view-activity .tx:has-text("Pho night") button[title="Edit"]').click();
  await page.fill('#editAmount', '62.40+10');
  await page.fill('#editNote', 'Pho night + tip');
  await page.click('#editWho .person:has-text("Wife")');
  await shot(page, '52-edit-transaction');
  await page.click('#editSave');
  await sleep(500);
  await page.locator('#view-activity .tx:has-text("Movie")').hover();
  await page.locator('#view-activity .tx:has-text("Movie") button[title="Delete"]').click();
  await shot(page, '53-delete-confirm');
  await page.click('#confirmOk');
  await sleep(500);
  // Delete is also in the edit dialog, behind the same warning. Cancel leaves everything as it was.
  await page.locator('#view-activity .tx:has-text("Pho night") button[title="Edit"]').click();
  await page.click('#editDelete');
  await page.waitForSelector('#confirmWarn:not([hidden])');
  await shot(page, '55-delete-from-edit');
  await page.click('#confirmCancel');
  await page.click('#editCancel');
  await page.waitForSelector('#view-activity .tx:has-text("Pho night")');

  // ── Live sync: a line arrives from the phone via Syncthing ──
  fs.appendFileSync(path.join(FOLDER, 'tx-android-a8f3-2026-12.jsonl'),
    '\n{"op":"add","id":"phone-1","ts":"2026-12-14T16:00:00.000Z","date":"2026-12-14","device":"android-a8f3","author":"Wife","cat_id":"cat_kids","amount":27.99,"note":"Synced from phone"}\n');
  await page.waitForSelector('text=Synced from phone', { timeout: 8000 });
  await shot(page, '54-live-sync-from-phone');

  // ── Privacy ──
  await page.click('#privacyBtn');
  await page.click('.nav-item[data-view="insights"]');
  await shot(page, '60-privacy-insights');
  await page.click('.nav-item[data-view="plan"]');
  await shot(page, '61-privacy-plan');
  await page.click('#privacyBtn');

  // ── Mid-sync plan file ──
  const planPath = path.join(FOLDER, 'plan-2026-12.json');
  const planText = fs.readFileSync(planPath, 'utf8');
  fs.writeFileSync(planPath, planText.slice(0, 200));
  await page.waitForSelector('text=Waiting for Syncthing', { timeout: 8000 });
  await shot(page, '62-plan-waiting-for-sync');
  fs.writeFileSync(planPath, planText);
  await page.waitForSelector('#view-plan .cat-row', { timeout: 8000 });

  // ── Settings ──
  await page.click('.nav-item[data-view="settings"]');
  await shot(page, '70-settings');
  await page.click('button:has-text("Change folder…")');
  await page.waitForSelector('#confirmDialog[open]');
  await shot(page, '71-change-folder-confirm');
  await page.click('#confirmCancel');

  // ── Smaller windows ──
  await page.click('.nav-item[data-view="insights"]');
  await shot(page, '72-laptop-1280', { width: 1280, height: 800 });
  await shot(page, '73-small-1024', { width: 1024, height: 800 });

  // ── A normal day: no conflict copy, no half-synced line ──
  for (const f of fs.readdirSync(FOLDER)) {
    if (f.includes('.sync-conflict-')) fs.unlinkSync(path.join(FOLDER, f));
    else if (f.endsWith('.jsonl')) {
      const t = fs.readFileSync(path.join(FOLDER, f), 'utf8');
      fs.writeFileSync(path.join(FOLDER, f), t.split('\n').filter((l) => { try { JSON.parse(l); return true; } catch { return false; } }).join('\n') + '\n');
    }
  }
  await sleep(3500);
  await page.click('.nav-item[data-view="insights"]');
  await shot(page, '90-clean-insights', { width: 1440, height: 900 });
  await shot(page, '91-clean-insights-1920', { width: 1920, height: 1080 });
  await page.click('.nav-item[data-view="plan"]');
  await shot(page, '92-clean-plan-1920', { width: 1920, height: 1080 });
  await page.click('.nav-item[data-view="activity"]');
  await shot(page, '93-clean-activity-1920', { width: 1920, height: 1080 });
  await page.click('.nav-item[data-view="insights"]');

  // ── Year view: the rest of the year arrives from a tablet ──
  for (const f of fs.readdirSync(path.join(here, 'year-history'))) fs.copyFileSync(path.join(here, 'year-history', f), path.join(FOLDER, f));
  await sleep(3500);
  await page.click('#modeYear');
  await page.waitForSelector('#yearHero');
  await shot(page, '16-insights-year');
  await shot(page, '16a-insights-year-full', { height: 1750 });
  await page.hover('g.ym[data-month="2026-11"]');
  await page.waitForSelector('#yearTip:has-text("November 2026")');
  await shot(page, '16b-insights-year-month-tip');
  await page.selectOption('#yearSort', 'rise');
  await page.evaluate(() => document.querySelector('#yearCategories').scrollIntoView());
  await shot(page, '16c-insights-year-sorted-by-rise');
  const firstRow = await page.textContent('#yearCategories .yc-row b');
  if (firstRow !== 'Dining Out') throw new Error('rise sort: expected Dining Out first, got ' + firstRow);
  await page.click('#yearPrev');
  await page.waitForSelector('text=Nothing in 2025 yet');
  await shot(page, '16d-insights-year-empty');
  await page.click('#yearNext');
  await page.waitForSelector('#yearHero');
  // Clicking a month opens it.
  await page.click('g.ym[data-month="2026-08"]');
  await page.waitForSelector('#monthLabel:text-is("August 2026")');
  await page.waitForSelector('#modeMonth.active');
  await page.click('#thisMonth');
  await page.waitForSelector('#monthLabel:text-is("December 2026")');

  // ── CSV export ──
  async function download(sel) {
    const [dl] = await Promise.all([page.waitForEvent('download'), page.click(sel)]);
    const text = fs.readFileSync(await dl.path(), 'utf8');
    return { name: dl.suggestedFilename(), text: text };
  }
  await page.click('#modeYear');
  await page.waitForSelector('#yearHero');
  const sum = await download('#exportYear');
  if (sum.name !== 'epoch-2026-summary.csv' || !sum.text.startsWith('\uFEFFCategory,Jan 2026,')) throw new Error('summary export: ' + sum.name + ' ' + sum.text.slice(0, 40));
  if (!/\r\nDining Out,[\d.]+,/.test(sum.text)) throw new Error('summary export has no Dining Out row');
  await page.click('#modeMonth');
  await page.click('.nav-item[data-view="settings"]');
  await page.evaluate(() => document.querySelector('#exportAll').scrollIntoView({ block: 'center' }));
  await shot(page, '74-settings-export');
  const month = await download('#exportMonth');
  const all = await download('#exportAll');
  const monthRows = month.text.trim().split('\r\n').length - 1;
  const allRows = all.text.trim().split('\r\n').length - 1;
  if (month.name !== 'epoch-transactions-2026-12.csv' || !month.text.startsWith('\uFEFFDate,Category,Amount,Note,Person,Logged by,ID,Income\r\n')) throw new Error('month export header');
  if (!(allRows > monthRows && monthRows > 5)) throw new Error('export rows: month ' + monthRows + ', all ' + allRows);
  if (!/\r\n2026-01-\d\d,/.test(all.text)) throw new Error('all export misses January');
  await page.waitForSelector('#toast:has-text("epoch-transactions-all.csv")');
  console.log('exports: summary ok, month', monthRows, 'rows, all', allRows, 'rows');
  await page.click('.nav-item[data-view="insights"]');

  // ── Undo: add, delete and edit can each be taken back ──
  const repoMod = (await import('./node-repo.js')).default;
  const coreMod = (await import('../src/core.js')).default;
  const dec = (m) => { const v = repoMod.loadMonthView(FOLDER, m || '2026-12', TODAY); return v.totals.spent + '/' + v.transactions.length; };
  const t0 = dec();
  await page.click('.nav-item[data-view="activity"]');
  await page.click('.month-label');
  await page.keyboard.type('9.99');
  await page.click('.jot-cat:has-text("Groceries")');
  await page.click('#jotSave');
  await page.waitForSelector('#jotUndo');
  if (dec() === t0) throw new Error('add did not land');
  await shot(page, '22-quickadd-undo');
  await page.click('#jotUndo');
  await page.waitForSelector('#toast:has-text("Undone")');
  if (dec() !== t0) throw new Error('undo add: ' + t0 + ' → ' + dec());
  await page.locator('#view-activity .tx:has-text("Pho night")').hover();
  await page.locator('#view-activity .tx:has-text("Pho night") button[title="Delete"]').click();
  await page.click('#confirmOk');
  await page.waitForSelector('#toastUndo');
  await page.waitForSelector('#view-activity .tx:has-text("Pho night")', { state: 'detached' });
  await shot(page, '54-delete-undo');
  await page.click('#toastUndo');
  await page.waitForSelector('#view-activity .tx:has-text("Pho night")');
  if (dec() !== t0) throw new Error('undo delete: ' + t0 + ' → ' + dec());
  await page.locator('#view-activity .tx:has-text("Pho night")').hover();
  await page.locator('#view-activity .tx:has-text("Pho night") button[title="Edit"]').click();
  await page.fill('#editAmount', '1');
  await page.fill('#editNote', 'changed by mistake');
  await page.click('#editSave');
  await page.waitForSelector('#view-activity .tx:has-text("changed by mistake")');
  await page.click('#toastUndo');
  await page.waitForSelector('#view-activity .tx:has-text("Pho night")');
  if (dec() !== t0) throw new Error('undo edit: ' + t0 + ' → ' + dec());
  console.log('undo: add, delete, edit all restored', t0);

  // ── Extra income: no category, never counted as spending, shown in Insights and Activity ──
  const extra = (m) => repoMod.loadMonthView(FOLDER, m || '2026-12', TODAY).totals.extraIncome;
  await page.click('.nav-item[data-view="insights"]');
  if (await page.locator('#incomeRow').count()) throw new Error('No income yet, so no line');
  await page.click('.jot-cat:has-text("Income")');
  await page.click('.month-label');
  await page.keyboard.type('-5');
  await page.click('#jotSave');
  await page.waitForSelector('#jotFlash:has-text("more than zero")');
  await page.keyboard.press('Escape');
  await page.keyboard.type('150');
  await page.fill('#jotNote', 'Gift from Grandma');
  await shot(page, '27-quickadd-income');
  await page.click('#jotSave');
  await page.waitForSelector('#jotFlash:has-text("Added $150.00 income")');
  if (await page.locator('.jot-cat.sel').count()) throw new Error('Income should not stay picked');
  await page.waitForSelector('#incomeRow:has-text("$150.00")');
  // A second one with no note at all, and undo.
  await page.click('.jot-cat:has-text("Income")');
  await page.click('.month-label');
  await page.keyboard.type('40');
  await page.click('#jotSave');
  await page.waitForSelector('#incomeRow:has-text("$190.00")');
  if (extra() !== 19000 || dec() !== t0) throw new Error('income: ' + extra() + ', spending ' + t0 + ' → ' + dec());
  await page.evaluate(() => window.scrollTo(0, 0));
  await shot(page, '12d-insights-extra-income', { height: 1300 });
  await page.click('#jotUndo');
  await page.waitForSelector('#incomeRow:has-text("$150.00")');
  if (extra() !== 15000) throw new Error('undo income: ' + extra());
  // Activity: beside spending, and on its own from the line on Insights.
  await page.click('#incomeRow');
  await page.waitForSelector('#view-activity .tx');
  if (await page.locator('#view-activity .tx').count() !== 1) throw new Error('The line should open only income');
  await shot(page, '53a-activity-income-only');
  await page.selectOption('#view-activity .filters select', '');
  await page.waitForSelector('#view-activity .tx >> nth=1');
  await shot(page, '53b-activity-with-income');
  // Editing: no category, and moving it to another month and back keeps it income.
  await page.locator('#view-activity .tx:has-text("Gift from Grandma")').hover();
  await page.locator('#view-activity .tx:has-text("Gift from Grandma") button[title="Edit"]').click();
  await page.waitForSelector('#editDialog[open]');
  if (await page.locator('#editCatField').isVisible()) throw new Error('Income has no category to edit');
  await shot(page, '53c-edit-income');
  await page.fill('#editDate', '2026-11-28');
  await page.click('#editSave');
  await page.waitForSelector('#toastUndo');
  if (extra() !== 0 || extra('2026-11') !== 15000) throw new Error('move income: ' + extra() + ', ' + extra('2026-11'));
  await page.click('#toastUndo');
  await page.waitForSelector('#view-activity .tx:has-text("Gift from Grandma")');
  if (extra() !== 15000 || extra('2026-11') !== 0 || dec() !== t0) throw new Error('undo move income');
  await page.locator('#view-activity .tx:has-text("Gift from Grandma")').hover();
  await page.locator('#view-activity .tx:has-text("Gift from Grandma") button[title="Delete"]').click();
  await page.waitForSelector('#confirmDialog[open]:has-text("Delete this income?")');
  await page.click('#confirmOk');
  await page.waitForSelector('#toast:has-text("Income deleted")');
  await page.click('#toastUndo');
  await page.waitForSelector('#view-activity .tx:has-text("Gift from Grandma")');
  await page.click('.nav-item[data-view="insights"]');
  await page.click('#modeYear');
  await page.waitForSelector('#yearHero:has-text("planned plus extra")');
  await shot(page, '16e-insights-year-extra-income');
  await page.click('#modeMonth');
  console.log('income: added, undone, moved, deleted and restored; spending unchanged', dec());

  // ── Backup and restore ──
  await page.click('.nav-item[data-view="settings"]');
  await page.evaluate(() => document.querySelector('#backupNow').scrollIntoView({ block: 'center' }));
  await shot(page, '76-settings-backup');
  const [bdl] = await Promise.all([page.waitForEvent('download'), page.click('#backupNow')]);
  const zipPath = path.join(FOLDER, '..', bdl.suggestedFilename());
  await bdl.saveAs(zipPath);
  const inZip = await coreMod.unzipFiles(new Uint8Array(fs.readFileSync(zipPath)));
  const budgetFiles = fs.readdirSync(FOLDER).filter((n) => coreMod.isBackupFile(n));
  if (inZip.length !== budgetFiles.length + 1 || !inZip.some((f) => f.name === 'README.txt')) throw new Error('backup has ' + inZip.length + ' files, folder ' + budgetFiles.length);
  for (const f of inZip) if (f.name !== 'README.txt' && fs.readFileSync(path.join(FOLDER, f.name), 'utf8') !== f.text) throw new Error('backup differs: ' + f.name);
  // A log and a plan get lost (say, a bad delete that Syncthing copied everywhere)…
  const marBefore = dec('2026-03'), janBefore = dec('2026-01');
  const janPlan = fs.readFileSync(path.join(FOLDER, 'plan-2026-01.json'), 'utf8');
  fs.unlinkSync(path.join(FOLDER, 'tx-tablet-c2d1-2026-03.jsonl'));
  fs.unlinkSync(path.join(FOLDER, 'plan-2026-01.json'));
  if (dec('2026-03') === marBefore) throw new Error('March should have lost its entries');
  await sleep(3500);
  // …and come back from the backup.
  await page.setInputFiles('#restoreFile', zipPath);
  await page.waitForSelector('#confirmDialog[open]');
  await shot(page, '76a-settings-restore-confirm');
  await page.click('#confirmOk');
  await page.waitForSelector('#toast:has-text("Restored")');
  if (dec('2026-03') !== marBefore || dec('2026-01') !== janBefore) throw new Error('restore: March ' + marBefore + ' → ' + dec('2026-03') + ', January ' + janBefore + ' → ' + dec('2026-01'));
  if (fs.readFileSync(path.join(FOLDER, 'plan-2026-01.json'), 'utf8') !== janPlan) throw new Error('plan not restored exactly');
  if (fs.existsSync(path.join(FOLDER, 'tx-tablet-c2d1-2026-03.jsonl'))) throw new Error('restore must not write another device’s log');
  if (dec() !== t0) throw new Error('restore changed December');
  await page.setInputFiles('#restoreFile', zipPath);
  await page.waitForSelector('#toast:has-text("Nothing to restore")');
  fs.unlinkSync(zipPath);
  console.log('backup: ' + inZip.length + ' files; restore brought March and the January plan back; second restore did nothing');
  await page.click('.nav-item[data-view="insights"]');

  // ── Devices: tidy up logs left behind by reinstalls ──
  const old = (id, ts, date, cat, amount, author) => JSON.stringify({ op: 'add', id, ts, date, device: 'x', author, cat_id: cat, amount, note: 'old phone' });
  fs.writeFileSync(path.join(FOLDER, 'tx-android-020f-2026-10.jsonl'), old('od1', '2026-10-03T12:00:00.000Z', '2026-10-03', 'cat_groceries', 84.5, 'Wife') + '\n' + old('od2', '2026-10-09T12:00:00.000Z', '2026-10-09', 'cat_dining', 31, 'Sam') + '\n');
  fs.writeFileSync(path.join(FOLDER, 'tx-android-2614-2026-10.jsonl'), old('od3', '2026-10-20T12:00:00.000Z', '2026-10-20', 'cat_kids', 60, 'Wife') + '\n');
  const totals = () => ['2026-10', '2026-11', '2026-12'].map((m) => { const v = repoMod.loadMonthView(FOLDER, m, new Date(2026, 11, 16)); return m + ':' + v.totals.spent + '/' + v.transactions.length; }).join(' ');
  const beforeTotals = totals();
  await page.click('.nav-item[data-view="settings"]');
  await page.waitForSelector('.device[data-device="android-020f"]');
  await page.evaluate(() => document.querySelector('#devicesBox').scrollIntoView({ block: 'start' }));
  await shot(page, '75-settings-devices', { height: 1300 });
  await page.click('#tidyOld');
  await page.waitForSelector('#confirmDialog[open]');
  await shot(page, '75a-settings-devices-tidy-confirm');
  await page.click('#confirmOk');
  await page.waitForSelector('#toast:has-text("Moved 3 entries")');
  await page.waitForSelector('.device[data-device="android-020f"]', { state: 'detached' });
  await page.evaluate(() => document.querySelector('#devicesBox').scrollIntoView({ block: 'start' }));
  await shot(page, '75b-settings-devices-tidied', { height: 1300 });
  if (fs.readdirSync(FOLDER).some((f) => f.includes('020f') || f.includes('2614'))) throw new Error('old device files still there');
  const afterTotals = totals();
  if (afterTotals !== beforeTotals) throw new Error('totals changed: ' + beforeTotals + ' → ' + afterTotals);
  console.log('devices: moved, totals unchanged', afterTotals);
  await page.click('.nav-item[data-view="insights"]');

  // ── Browser restart: folder remembered, one click to re-grant ──
  const page2 = await ctx.newPage();
  await page.close();
  await page2.goto(page_url);
  await page2.waitForSelector('#reconnect:not([hidden])');
  await shot(page2, '80-reconnect-after-restart');

  // ── checks on what the page wrote ──
  const own = fs.readdirSync(FOLDER).find((f) => /^tx-linux-[0-9a-f]{4}-2026-12\.jsonl$/.test(f) && f !== 'tx-linux-3fa1-2026-12.jsonl');
  const text = fs.readFileSync(path.join(FOLDER, own), 'utf8');
  const lines = text.trim().split('\n').map((l) => JSON.parse(l));
  const ops = lines.map((l) => l.op).join(',');
  console.log('device log', own, '→', ops);
  if (!lines.some((l) => l.op === 'add' && l.amount === 58)) throw new Error('jot add missing');
  if (!lines.some((l) => l.op === 'edit' && l.amount === 72.4)) throw new Error('edit missing');
  if (!lines.some((l) => l.op === 'delete')) throw new Error('delete missing');
  if (!lines.some((l) => l.id === 'fixed-cat_utilities-2026-12')) throw new Error('fixed stamp missing');
  if (!fs.existsSync(path.join(FOLDER, 'plan-2027-01.json'))) throw new Error('clone missing');
  if (fs.readdirSync(FOLDER).some((f) => f.endsWith('.swp'))) throw new Error('temp file left behind');
  console.log('screens:', n, '| console errors:', errors.length ? errors : 'none');
  console.log('FOLDER=' + FOLDER);
  if (errors.length) process.exitCode = 1;
} finally {
  await browser.close();
}
