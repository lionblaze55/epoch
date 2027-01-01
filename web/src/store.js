/*
 * Epoch browser storage: reads and writes the Syncthing folder directly with the
 * File System Access API (Chrome, Edge, Brave, Opera, Vivaldi). No server, no network.
 *
 *  - The folder handle is remembered in IndexedDB; after a browser restart Chrome asks
 *    for permission again with one click ("Reconnect").
 *  - Reads are cached by (lastModified, size), so polling only re-reads changed files.
 *  - Every write goes through a Web Lock, so two tabs can never interleave appends to this
 *    device's log. createWritable() writes to a swap file and swaps it in on close(), so
 *    Syncthing never sees a half-written file.
 *
 * This file is the only one that touches the folder. app.js calls the functions in the object at the
 * bottom (window.EpochStore, called `api` there); core.js does the thinking and never sees a file handle.
 * Its Android twin is data/SyncFolder.kt + data/BudgetRepository.kt + data/SettingsStore.kt.
 *
 * Contents, in order:
 *   IndexedDB key/value store   remembers the folder handle between visits
 *   state                       settings in localStorage, the device id, the file cache, scan and loaders
 *   year, export                loadYear, exportCsv
 *   writes                      appendEvent (this device's log only), devices, absorbDevice, writePlan
 *   polling                     notices when Syncthing changes the folder
 *   public API                  everything app.js may call: setup, loading, saving, add/edit/delete, undo,
 *                               backup and restore, fixed bills, people
 */
(function (root) {
  'use strict';
  const C = root.BudgetCore;
  const POLL_MS = 3000;
  const LS = { author: 'epoch.author', device: 'epoch.deviceId', privacy: 'epoch.privacy', people: 'epoch.people' };

  // ───────────── tiny IndexedDB key/value store for the folder handle ─────────────
  function idb(mode, fn) {
    return new Promise((resolve, reject) => {
      const open = indexedDB.open('epoch', 1);
      open.onupgradeneeded = () => open.result.createObjectStore('kv');
      open.onerror = () => reject(open.error);
      open.onsuccess = () => {
        const db = open.result;
        const tx = db.transaction('kv', mode);
        const req = fn(tx.objectStore('kv'));
        tx.oncomplete = () => { db.close(); resolve(req && req.result); };
        tx.onerror = () => { db.close(); reject(tx.error); };
      };
    });
  }
  const idbGet = (k) => idb('readonly', (s) => s.get(k)).catch(() => null);
  const idbSet = (k, v) => idb('readwrite', (s) => s.put(v, k)).catch(() => null);

  /** Reads (one argument) or writes (two) a localStorage value, quietly doing nothing where storage is blocked. */
  function ls(k, v) {
    try {
      if (v === undefined) return localStorage.getItem(k);
      localStorage.setItem(k, v);
    } catch (e) { /* storage disabled */ }
    return null;
  }

  /** "windows", "macos", "linux"... for the start of a new device id. */
  function platformSlug() {
    const p = ((navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || '').toLowerCase();
    if (p.indexOf('win') !== -1) return 'windows';
    if (p.indexOf('mac') !== -1) return 'mac';
    if (p.indexOf('linux') !== -1 || p.indexOf('x11') !== -1) return 'linux';
    if (p.indexOf('cros') !== -1 || p.indexOf('chrome os') !== -1) return 'chromeos';
    return 'web';
  }

  /** This browser's device id, made up once and kept in localStorage. It names the log files this browser writes. */
  function deviceId() {
    let id = ls(LS.device);
    if (!id) {
      const hex = Array.from(crypto.getRandomValues(new Uint8Array(2))).map((b) => b.toString(16).padStart(2, '0')).join('');
      id = C.sanitizeDeviceId(platformSlug() + '-' + hex);
      ls(LS.device, id);
    }
    return id;
  }

  // ───────────── state ─────────────
  let dir = null;            // active FileSystemDirectoryHandle
  let pending = null;        // picked during setup, not yet committed
  const cache = new Map();   // name -> { lastModified, size, text }
  let lastSignature = '';
  const listeners = new Set();
  let pollTimer = null;

  const supported = () => typeof root.showDirectoryPicker === 'function';

  /** The settings the page needs: your name, the device id, the folder's name and the app version. */
  function config() {
    return {
      author: ls(LS.author) || '',
      deviceId: deviceId(),
      folderName: dir ? dir.name : '',
      privacy: ls(LS.privacy) === '1',
      version: '1.7.0'
    };
  }

  /** Runs fn while holding the "epoch-write" Web Lock, so two tabs of the page never write at the same time. */
  async function withLock(fn) {
    if (navigator.locks && navigator.locks.request) return navigator.locks.request('epoch-write', fn);
    return fn();
  }

  /** The connected folder handle, or an error if no folder is connected yet. */
  function requireDir() {
    if (!dir) throw new Error('No budget folder connected');
    return dir;
  }

  const isBudgetName = (n) => n.startsWith('plan-') || n.startsWith('tx-');

  /** Lists budget files and refreshes the text cache for anything that changed. */
  async function scan() {
    const d = requireDir();
    const names = [];
    const sigParts = [];
    for await (const [name, handle] of d.entries()) {
      if (handle.kind !== 'file' || !isBudgetName(name)) continue;
      names.push(name);
      if (C.isConflictFile(name)) { sigParts.push(name); continue; }
      const file = await handle.getFile();
      sigParts.push(name + ':' + file.lastModified + ':' + file.size);
      const c = cache.get(name);
      if (!c || c.lastModified !== file.lastModified || c.size !== file.size) {
        cache.set(name, { lastModified: file.lastModified, size: file.size, text: await file.text() });
      }
    }
    for (const k of Array.from(cache.keys())) if (names.indexOf(k) === -1) cache.delete(k);
    sigParts.sort();
    lastSignature = sigParts.join('|');
    return names;
  }

  /** A cheap fingerprint of the folder (names, sizes, modified times) without reading any file. Polling compares it with the last scan to notice changes. */
  async function signature() {
    const d = requireDir();
    const parts = [];
    for await (const [name, handle] of d.entries()) {
      if (handle.kind !== 'file' || !isBudgetName(name)) continue;
      if (C.isConflictFile(name)) { parts.push(name); continue; }
      const f = await handle.getFile();
      parts.push(name + ':' + f.lastModified + ':' + f.size);
    }
    return parts.sort().join('|');
  }

  /** The cached text of a file, or null if it isn't there. */
  function textOf(name) { const c = cache.get(name); return c ? c.text : null; }

  /** A month's plan from the cache: { plan, error }. Both null means there is no plan file. */
  function readPlanSync(month) {
    const text = textOf(C.planFileName(month));
    if (text === null || !text.trim()) return { plan: null, error: null };
    try { return { plan: JSON.parse(text), error: null }; } catch (e) {
      return { plan: null, error: C.planFileName(month) + ' is incomplete or corrupt (sync in progress?)' };
    }
  }

  /** Scans the folder and returns a loader the core can use (see computeMonthView in core.js), backed by the cache. */
  async function makeLoader() {
    const names = await scan();
    const loader = {
      plan: readPlanSync,
      events(m) {
        const out = { entries: [], malformed: 0, partialTail: false, files: [] };
        names.slice().sort().forEach((n) => {
          const info = C.parseTxFileName(n);
          if (!info || info.month !== m) return;
          const parsed = C.parseJsonl(textOf(n) || '', n);
          out.entries.push.apply(out.entries, parsed.entries);
          out.malformed += parsed.malformed;
          out.partialTail = out.partialTail || parsed.partialTail;
          out.files.push(n);
        });
        return out;
      },
      planMonths: () => names.map((n) => C.parsePlanFileName(n)).filter(Boolean).map((p) => p.month)
    };
    return { names: names, loader: loader };
  }

  /** Everything for one month, fresh from the folder. This is what the screens are drawn from. */
  async function loadView(month) {
    const { names, loader } = await makeLoader();
    const view = C.computeMonthView(month, loader, new Date());
    view.conflictFiles = names.filter((n) => C.isConflictFile(n)).sort();
    return view;
  }

  /** The year view, fresh from the folder. */
  async function loadYear(year) {
    const { loader } = await makeLoader();
    return C.computeYearView(year, loader, new Date());
  }

  /** Every month from the first one with a budget file to now (or the last one, if later). */
  function monthsWithData(names) {
    const ms = [];
    names.forEach((n) => {
      if (C.isConflictFile(n)) return;
      const t = C.parseTxFileName(n); const p = C.parsePlanFileName(n);
      if (t) ms.push(t.month); else if (p) ms.push(p.month);
    });
    if (!ms.length) return [];
    ms.sort();
    const out = [];
    const last = ms[ms.length - 1] > C.localMonth() ? ms[ms.length - 1] : C.localMonth();
    for (let m = ms[0]; m <= last; m = C.nextMonth(m)) out.push(m);
    return out;
  }

  /**
   * Builds a CSV export. kind: 'month' (that month's transactions), 'year' (the year's transactions),
   * 'summary' (the year by category and month) or 'all' (every transaction). Returns { fileName, text, rows }.
   */
  async function exportCsv(kind, month) {
    const { names, loader } = await makeLoader();
    const now = new Date();
    const year = Number(month.slice(0, 4));
    if (kind === 'summary') {
      const y = C.computeYearView(year, loader, now);
      return { fileName: 'epoch-' + year + '-summary.csv', text: C.yearCsv(y), rows: y.categories.length };
    }
    let months;
    if (kind === 'month') months = [month];
    else if (kind === 'year') months = monthsWithData(names).filter((m) => m.slice(0, 4) === String(year));
    else months = monthsWithData(names);
    const txs = C.transactionsForMonths(months, loader, now);
    const label = kind === 'month' ? month : (kind === 'year' ? String(year) : 'all');
    return { fileName: 'epoch-transactions-' + label + '.csv', text: C.transactionsCsv(txs), rows: txs.length };
  }

  // ───────────── writes ─────────────
  /** Appends text (one or more whole lines) to a log. Call with the write lock held. */
  async function appendLinesUnlocked(name, text) {
    const fh = await requireDir().getFileHandle(name, { create: true });
    const file = await fh.getFile();
    let prefix = '';
    if (file.size > 0) {
      const last = new Uint8Array(await file.slice(file.size - 1).arrayBuffer())[0];
      if (last !== 0x0a) prefix = '\n'; // heal a torn last line
    }
    const w = await fh.createWritable({ keepExistingData: true });
    await w.seek(file.size);
    await w.write(prefix + text + '\n');
    await w.close();
  }

  /** Adds one event to THIS browser's log for a month. The only way spending is ever written. */
  async function appendEvent(month, ev) {
    const name = C.txFileName(deviceId(), month);
    await withLock(() => appendLinesUnlocked(name, C.serializeEvent(ev)));
  }

  /** Every device that has written logs here, this one first (see summarizeDevices in core.js). */
  async function devices() {
    const names = await scan();
    const logs = names.filter((n) => n.startsWith('tx-')).map((n) => ({ name: n, text: textOf(n) || '', mtime: (cache.get(n) || {}).lastModified || 0 }));
    return C.summarizeDevices(logs, deviceId());
  }

  /**
   * Moves another device's entries into this device's logs, month by month, then deletes its files. Lines
   * are copied exactly, checked, and only then are the old files removed, so nothing can be lost; repeating
   * it, or moving a device that's still in use, only repeats ids, which the merge ignores.
   */
  async function absorbDevice(other) {
    const me = deviceId();
    if (other === me) throw new Error('That’s this device');
    return withLock(async () => {
      const names = await scan();
      const plan = names.map((n) => ({ name: n, info: C.parseTxFileName(n) })).filter((x) => x.info && x.info.device === other)
        .map((x) => ({ name: x.name, own: C.txFileName(me, x.info.month), lines: C.moveLines(textOf(x.name) || '') }));
      let moved = 0;
      for (const p of plan) if (p.lines.length) { await appendLinesUnlocked(p.own, p.lines.join('\n')); moved += p.lines.length; }
      const d = requireDir();
      for (const p of plan) {
        if (!p.lines.length) continue;
        const text = await (await (await d.getFileHandle(p.own)).getFile()).text();
        if (p.lines.some((l) => text.indexOf(l) === -1)) throw new Error(p.own + ' is missing moved entries, so nothing was deleted');
      }
      for (const p of plan) { await d.removeEntry(p.name); cache.delete(p.name); }
      return { moved: moved, files: plan.length };
    });
  }

  /** Replaces a month's plan file. The browser writes to a temporary file and swaps it in, so Syncthing never sees half a plan. */
  async function writePlan(plan) {
    await withLock(async () => {
      const fh = await requireDir().getFileHandle(C.planFileName(plan.month), { create: true });
      const w = await fh.createWritable(); // starts empty; swapped in atomically on close
      await w.write(C.serializePlan(plan));
      await w.close();
    });
  }

  /** Throws unless d is a real YYYY-MM-DD date. */
  function assertDate(d) { if (!C.isValidDate(d)) throw new Error('Invalid date'); }
  /** Throws unless c is a whole, non-zero, sane number of cents. */
  function assertCents(c) { if (!Number.isInteger(c) || c === 0 || Math.abs(c) > 1e11) throw new Error('Invalid amount'); }

  // ───────────── polling (hot reload when Syncthing changes files) ─────────────
  function notify() { listeners.forEach((cb) => { try { cb(); } catch (e) { /* ignore */ } }); }

  /** Checks the folder's signature every few seconds while the page is visible, and notifies when Syncthing has changed something. */
  function startPolling() {
    stopPolling();
    pollTimer = setInterval(async () => {
      if (!dir || document.visibilityState !== 'visible') return;
      try {
        const sig = await signature();
        if (sig !== lastSignature) notify();
      } catch (e) { notify(); }
    }, POLL_MS);
  }
  /** Stops the polling timer. */
  function stopPolling() { if (pollTimer) clearInterval(pollTimer); pollTimer = null; }
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && dir) notify(); });

  /** How many plan and log files a folder holds, shown when choosing a folder. */
  async function countFiles(d) {
    let planFiles = 0, txFiles = 0;
    for await (const [name, h] of d.entries()) {
      if (h.kind !== 'file') continue;
      if (C.parsePlanFileName(name)) planFiles++;
      else if (C.parseTxFileName(name)) txFiles++;
    }
    return { planFiles, txFiles };
  }

  // ───────────── public API (same shape the app used under Electron) ─────────────
  root.EpochStore = {
    supported,

    /** Returns 'unsupported' | 'setup' | 'reconnect' | 'ready'. */
    async init() {
      if (!supported()) return 'unsupported';
      const saved = await idbGet('folder');
      if (!saved || !ls(LS.author)) { pending = saved || null; return 'setup'; }
      let perm = 'prompt';
      try { perm = await saved.queryPermission({ mode: 'readwrite' }); } catch (e) { perm = 'denied'; }
      if (perm === 'granted') { dir = saved; startPolling(); return 'ready'; }
      pending = saved;
      return 'reconnect';
    },

    savedFolderName: () => (pending ? pending.name : ''),

    /** Must be called from a click: re-grants access to the remembered folder. */
    async reconnect() {
      if (!pending) throw new Error('No remembered folder');
      const perm = await pending.requestPermission({ mode: 'readwrite' });
      if (perm !== 'granted') throw new Error('Permission was not granted');
      dir = pending; pending = null;
      cache.clear();
      startPolling();
      return config();
    },

    getConfig: async () => config(),

    async chooseFolder() {
      let h;
      try { h = await root.showDirectoryPicker({ id: 'epoch', mode: 'readwrite' }); } catch (e) {
        if (e && e.name === 'AbortError') return null;
        throw e;
      }
      if (h.requestPermission) {
        const perm = await h.requestPermission({ mode: 'readwrite' });
        if (perm !== 'granted') return { dir: h.name, error: 'Write access was not granted' };
      }
      pending = h;
      return Object.assign({ dir: h.name, error: null }, await countFiles(h));
    },

    async completeSetup(_ignored, author) {
      const name = String(author || '').trim().slice(0, 24);
      if (!name) throw new Error('Please enter a name');
      if (!pending) throw new Error('Choose your Syncthing folder first');
      dir = pending; pending = null;
      cache.clear();
      await idbSet('folder', dir);
      ls(LS.author, name);
      deviceId();
      startPolling();
      return config();
    },

    async setAuthor(author) {
      const name = String(author || '').trim().slice(0, 24);
      if (!name) throw new Error('Please enter a name');
      ls(LS.author, name);
      return config();
    },

    setPrivacy(on) { ls(LS.privacy, on ? '1' : '0'); },

    // People added on this device before they have any spending. Once something is logged under a
    // name it travels in the logs, so every device sees it without a shared people file to conflict.
    getPeople() {
      try { return JSON.parse(ls(LS.people) || '[]').filter((n) => typeof n === 'string' && n); } catch (e) { return []; }
    },
    addPerson(name) {
      const n = String(name || '').trim().slice(0, 24);
      if (!n) throw new Error('Please enter a name');
      const list = this.getPeople();
      if (!list.some((x) => x.toLowerCase() === n.toLowerCase())) { list.push(n); ls(LS.people, JSON.stringify(list)); }
      return n;
    },
    removePerson(name) { ls(LS.people, JSON.stringify(this.getPeople().filter((x) => x !== name))); },

    loadView: (month) => loadView(month),
    loadYear: (year) => loadYear(year),
    devices: () => devices(),
    absorbDevice: (id) => absorbDevice(id),
    exportCsv: (kind, month) => exportCsv(kind, month),

    async savePlan(plan) {
      if (!C.isValidMonth(plan.month)) throw new Error('Invalid month');
      const raw = {
        month: plan.month,
        income: (Number(plan.incomeCents) || 0) / 100,
        categories: (plan.categories || []).map((c) => ({
          id: c.id, name: c.name, color: c.color, icon: c.icon || '', allocated: (Number(c.allocatedCents) || 0) / 100,
          rollover: !!c.rollover, fixed_recurring: !!c.fixed_recurring
        })),
        removed: plan.removed || []
      };
      const normalized = C.normalizePlan(raw, plan.month);
      normalized.updated_at = C.nowTs();
      // Never overwrite a plan file that exists but can't be read yet (Syncthing may be mid-copy).
      // A month running on an earlier month's plan has no file, so its first save creates one.
      const names = await scan();
      if (names.indexOf(C.planFileName(plan.month)) !== -1 && readPlanSync(plan.month).error) {
        throw new Error(C.planFileName(plan.month) + ' is still arriving from another device. Try again in a moment.');
      }
      await writePlan(normalized);
      return loadView(plan.month);
    },

    async createPlan(month, mode) {
      const names = await scan();
      if (names.indexOf(C.planFileName(month)) !== -1) {
        throw new Error(C.planFileName(month) + ' already exists (it may still be syncing), so it won\'t be overwritten');
      }
      // Only for the very first plan: later months run on the latest plan automatically.
      const plan = mode === 'starter' ? C.newPlan(month, C.starterCategories(), 0) : C.newPlan(month, [], 0);
      await writePlan(plan);
      return loadView(month);
    },

    /** author: whose spending it is (defaults to this device's user, who is recorded as logged_by otherwise). */
    async addTx({ date, cat_id, amountCents, note, author }) {
      assertDate(date); assertCents(amountCents);
      const cfg = config();
      const who = String(author || cfg.author).trim().slice(0, 24) || cfg.author;
      const ev = C.makeAddEvent({ date, device: cfg.deviceId, author: who, logged_by: cfg.author, cat_id, amountCents, note: String(note || '').slice(0, 200) });
      await appendEvent(C.monthOfDate(date), ev);
      return { id: ev.id, month: C.monthOfDate(date), undo: { kind: 'add', items: [{ id: ev.id, month: C.monthOfDate(date) }] } };
    },

    /** Extra income (a gift, a side job): like addTx, but with no category. author: who received it. */
    async addIncome({ date, amountCents, note, author }) {
      assertDate(date); assertCents(amountCents);
      if (amountCents < 0) throw new Error('Income has to be more than zero');
      const cfg = config();
      const who = String(author || cfg.author).trim().slice(0, 24) || cfg.author;
      const month = C.monthOfDate(date);
      const ev = C.makeIncomeEvent({ date, device: cfg.deviceId, author: who, logged_by: cfg.author, amountCents, note: String(note || '').slice(0, 200) });
      await appendEvent(month, ev);
      return { id: ev.id, month: month, undo: { kind: 'add', items: [{ id: ev.id, month: month }] } };
    },

    /** before: the entry as it was (from the month view), so the edit can be undone. income: true for extra income, which has no category. */
    async editTx({ target_id, original_date, original_author, date, cat_id, amountCents, note, author, before, income }) {
      assertDate(original_date); assertDate(date); assertCents(amountCents);
      const dev = deviceId();
      const oldMonth = C.monthOfDate(original_date);
      const newMonth = C.monthOfDate(date);
      const cleanNote = String(note || '').slice(0, 200);
      const who = String(author || original_author || config().author).trim().slice(0, 24);
      if (oldMonth === newMonth) {
        const patch = { target_id, device: dev, date, cat_id: income ? undefined : cat_id, amountCents, note: cleanNote };
        if (who && who !== original_author) patch.author = who;
        await appendEvent(oldMonth, C.makeEditEvent(patch));
        return { undo: before ? { kind: 'edit', before: before } : null };
      } else {
        // Cross-month move: tombstone in the old month, re-add in the new one.
        await appendEvent(oldMonth, C.makeDeleteEvent({ target_id, device: dev }));
        const moved = income ? C.makeIncomeEvent({ date, device: dev, author: who, amountCents, note: cleanNote })
          : C.makeAddEvent({ date, device: dev, author: who, cat_id, amountCents, note: cleanNote });
        await appendEvent(newMonth, moved);
        return { undo: before ? { kind: 'move', newId: moved.id, newMonth: newMonth, before: before } : null };
      }
    },

    /** before: the transaction being deleted (from the month view), so it can be put back. */
    async deleteTx(target_id, date, before) {
      assertDate(date);
      await appendEvent(C.monthOfDate(date), C.makeDeleteEvent({ target_id, device: deviceId() }));
      return { undo: before ? { kind: 'delete', before: before } : null };
    },

    /** Takes back an add, edit, move or delete (the `undo` a write returned). See undoEvents in core.js. */
    async undo(action) {
      let allIds = new Set();
      if (action.before && String(action.before.id).indexOf('fixed-') === 0) allIds = new Set((await loadView(C.monthOfDate(action.before.date))).allIds);
      for (const x of C.undoEvents(action, deviceId(), allIds)) await appendEvent(x.month, x.ev);
      return true;
    },

    /** The whole budget folder as one zip: { fileName, bytes, files }. */
    async backup() {
      const names = (await scan()).filter((n) => C.isBackupFile(n)).sort();
      const files = names.map((n) => ({ name: n, text: textOf(n) || '' }));
      const day = C.localDateISO();
      const readme = 'Epoch budget backup, made ' + day + '.\r\n\r\nThese are the plain files from the budget folder: plan-YYYY-MM.json is a month\'s plan,\r\ntx-<device>-YYYY-MM.jsonl is one device\'s spending log for a month.\r\nTo restore, open Epoch, go to Settings, Backup, and choose this file.\r\n';
      return { fileName: 'epoch-backup-' + day + '.zip', bytes: C.zipFiles([{ name: 'README.txt', text: readme }].concat(files)), files: files.length };
    },

    /** What restoring this zip would add (see planRestore in core.js). Pass the result to applyRestore. */
    async previewRestore(bytes) {
      const inZip = (await C.unzipFiles(bytes)).filter((f) => C.isBackupFile(f.name));
      if (!inZip.length) throw new Error('That zip has no Epoch budget files in it');
      const names = (await scan()).filter((n) => C.isBackupFile(n));
      const plan = C.planRestore(inZip, names.map((n) => ({ name: n, text: textOf(n) || '' })), deviceId());
      plan.filesInBackup = inZip.length;
      return plan;
    },

    async applyRestore(plan) {
      await withLock(async () => {
        for (const a of plan.appends) await appendLinesUnlocked(a.name, a.lines.join('\n'));
        const d = requireDir();
        for (const p of plan.plans) {
          const w = await (await d.getFileHandle(p.name, { create: true })).createWritable();
          await w.write(p.text);
          await w.close();
        }
      });
      return true;
    },

    async stampFixed(month, cat_id) {
      const v = await loadView(month);
      const cat = v.categories.find((c) => c.id === cat_id);
      if (!cat) throw new Error('Category not in this month\'s plan');
      if (cat.fixedStamped) throw new Error(cat.name + ' is already stamped for ' + v.monthLabel);
      if (cat.allocated <= 0) throw new Error('Set an allocation for ' + cat.name + ' first');
      const cfg = config();
      const id = C.nextFixedStampId(cat_id, month, new Set(v.allIds));
      const date = v.isCurrentMonth ? v.today : month + '-01';
      await appendEvent(month, C.makeAddEvent({ id, date, device: cfg.deviceId, author: cfg.author, cat_id, amountCents: cat.allocated, note: 'Fixed: ' + cat.name }));
      const after = await loadView(month);
      after.stamped = { id: id, month: month };
      return after;
    },

    onFolderChanged(cb) { listeners.add(cb); return () => listeners.delete(cb); }
  };
})(typeof self !== 'undefined' ? self : this);
