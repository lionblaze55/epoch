'use strict';
/**
 * Node filesystem twin of src/store.js, used by tests and the cross-platform parity check.
 */
const fs = require('fs');
const path = require('path');
const core = require('../src/core');

function listDir(dir) {
  try { return fs.readdirSync(dir); } catch (e) { return []; }
}

function checkFolder(dir) {
  try {
    const st = fs.statSync(dir);
    if (!st.isDirectory()) return 'Not a folder';
    fs.accessSync(dir, fs.constants.R_OK | fs.constants.W_OK);
    return null;
  } catch (e) {
    return e.code === 'ENOENT' ? 'Folder not found' : ('Folder not accessible (' + e.code + ')');
  }
}

function readPlan(dir, month) {
  const file = path.join(dir, core.planFileName(month));
  let text;
  try { text = fs.readFileSync(file, 'utf8'); } catch (e) {
    return { plan: null, error: e.code === 'ENOENT' ? null : ('Cannot read ' + path.basename(file)) };
  }
  if (!text.trim()) return { plan: null, error: null };
  try { return { plan: JSON.parse(text), error: null }; } catch (e) {
    return { plan: null, error: path.basename(file) + ' is incomplete or corrupt (sync in progress?)' };
  }
}

function readEvents(dir, month, names) {
  const out = { entries: [], malformed: 0, partialTail: false, files: [] };
  const list = names || listDir(dir);
  for (const name of list) {
    const info = core.parseTxFileName(name);
    if (!info || info.month !== month) continue;
    let text;
    try { text = fs.readFileSync(path.join(dir, name), 'utf8'); } catch (e) { continue; }
    const parsed = core.parseJsonl(text, name);
    out.entries.push(...parsed.entries);
    out.malformed += parsed.malformed;
    out.partialTail = out.partialTail || parsed.partialTail;
    out.files.push(name);
  }
  return out;
}

function planMonths(names) {
  const res = [];
  for (const n of names) { const p = core.parsePlanFileName(n); if (p) res.push(p.month); }
  return res;
}

function conflictFiles(names) {
  return names.filter((n) => core.isConflictFile(n) && (n.startsWith('plan-') || n.startsWith('tx-')));
}

function loaderFor(dir) {
  const names = listDir(dir);
  return {
    names: names,
    plan: (m) => readPlan(dir, m),
    events: (m) => readEvents(dir, m, names),
    planMonths: () => planMonths(names)
  };
}

function loadMonthView(dir, month, now) {
  const loader = loaderFor(dir);
  const names = loader.names;
  const view = core.computeMonthView(month, loader, now || new Date());
  view.conflictFiles = conflictFiles(names);
  return view;
}

/** Appends one event line to this device's own month file, healing a torn last line first. */
function appendEvent(dir, deviceId, month, ev) {
  const file = path.join(dir, core.txFileName(deviceId, month));
  let prefix = '';
  try {
    const st = fs.statSync(file);
    if (st.size > 0) {
      const fd = fs.openSync(file, 'r');
      const buf = Buffer.alloc(1);
      fs.readSync(fd, buf, 0, 1, st.size - 1);
      fs.closeSync(fd);
      if (buf[0] !== 0x0a) prefix = '\n';
    }
  } catch (e) { /* new file */ }
  const line = prefix + core.serializeEvent(ev) + '\n';
  const fd = fs.openSync(file, 'a');
  try {
    fs.writeSync(fd, line);
    try { fs.fsyncSync(fd); } catch (e) { /* not supported on some FS */ }
  } finally { fs.closeSync(fd); }
}

function sleepSync(ms) { Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms); }

/** Atomic whole-file plan write: temp file + rename (retries for Windows file locks). */
function writePlan(dir, plan) {
  const target = path.join(dir, core.planFileName(plan.month));
  const tmp = path.join(dir, '.plan-' + plan.month + '.' + process.pid + '.tmp');
  const text = core.serializePlan(plan);
  const fd = fs.openSync(tmp, 'w');
  try {
    fs.writeSync(fd, text);
    try { fs.fsyncSync(fd); } catch (e) { /* ignore */ }
  } finally { fs.closeSync(fd); }
  for (let attempt = 0; attempt < 5; attempt++) {
    try { fs.renameSync(tmp, target); return; } catch (e) {
      if (attempt === 4) {
        fs.writeFileSync(target, text);
        try { fs.unlinkSync(tmp); } catch (e2) { /* ignore */ }
        return;
      }
      sleepSync(60);
    }
  }
}

module.exports = { loaderFor, checkFolder, listDir, readPlan, readEvents, loadMonthView, appendEvent, writePlan };
