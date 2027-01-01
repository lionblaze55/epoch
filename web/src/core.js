/*
 * Epoch's shared budget logic, browser copy. Its twin is
 * android/app/src/main/java/app/epoch/budget/core/Ledger.kt.
 *
 * THE TWO FILES MUST GIVE IDENTICAL RESULTS. Phones and browsers read and write the same files, so if
 * the two copies disagree, two people looking at the same budget see different numbers. Every function
 * here has a twin with the same name in Ledger.kt, in the same order. When you change one, change the
 * other the same way, then run the parity check (test/parity.js explains it), which compares both
 * against test/golden/.
 *
 * This file has no dependencies and never touches storage or the page. It only turns file contents into
 * results, which is what makes it easy to test. It is loaded two ways: as a plain <script> in the page
 * (it becomes window.BudgetCore, called C in store.js and app.js) and with require() in Node for the
 * tests. All money is whole cents; nothing here does arithmetic on fractions of a cent.
 *
 * Contents, in order (search for the "// ─────" banners):
 *   constants         limits, icon names and the rules for guessing an icon from a name
 *   file names        plan-YYYY-MM.json, tx-<device>-YYYY-MM.jsonl, Syncthing conflict copies
 *   dates             months, days, timestamps
 *   money             cents <-> text
 *   keypad            the calculator behind Quick add (45.20+12.80, 3×4.99)
 *   plans             reading, tidying and writing plan files
 *   events            reading log lines, the merge rules, building add / edit / delete events
 *   month view        computeMonthView: everything the screens show for one month
 *   devices           who has written to the folder, and moving an old device's lines
 *   undo              the events that take back the last change
 *   backup & restore  what a restore would add, and reading/writing zip files
 *   year view         computeYearView: the year at a glance, averages and trends
 *   CSV export        the two spreadsheet exports
 *   the return {...} at the bottom lists everything other files may use
 *
 * Further reading: docs/wiki/How-Sync-Works.md (merge rules), Budget-Maths.md (the sums),
 * File-Format.md (the files), Changing-and-Extending.md (how to add to this safely).
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.BudgetCore = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';

  // ───────────────────────── constants ─────────────────────────
  const TX_FILE_RE = /^tx-([A-Za-z0-9][A-Za-z0-9_-]*)-(\d{4}-\d{2})\.jsonl$/;
  const PLAN_FILE_RE = /^plan-(\d{4}-\d{2})\.json$/;
  const MONTH_RE = /^(\d{4})-(0[1-9]|1[0-2])$/;
  const DATE_RE = /^(\d{4})-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/;
  const HEX_RE = /^#[0-9A-Fa-f]{6}$/;
  const ROLLOVER_MAX_DEPTH = 24;
  /** People who logged anything this month or in the two before it are offered when adding. */
  const PEOPLE_LOOKBACK_MONTHS = 2;
  const PACE_TOLERANCE = 0.10;
  /** A month with no plan file of its own uses the newest plan before it, up to this far back. */
  const INHERIT_LOOKBACK_MONTHS = 24;
  /** For the month-end forecast: over the first week, lean on the plan rather than a few days' spending. */
  const FORECAST_RAMP_DAYS = 7;
  const PALETTE = [
    '#5B8DEF', '#34C38F', '#F5A524', '#EF5DA8', '#9B7BF4', '#22B8CF', '#F2C94C', '#C08B5C',
    '#7C8DA6', '#F06A6A', '#6C7CF0', '#8BD450', '#FF8A4C', '#2EC4B6', '#C3D94E', '#E879F9'
  ];
  /** Category icon keys (must match tools/gen-icons.mjs CATEGORY and Ledger.ICON_KEYS). */
  const ICON_KEYS = ['home', 'cart', 'bolt', 'water', 'flame', 'wifi', 'phone', 'car', 'fuel', 'bus', 'bike', 'plane',
    'utensils', 'coffee', 'wine', 'apple', 'baby', 'school', 'book', 'paw', 'health', 'doctor', 'pill', 'fitness',
    'shield', 'umbrella', 'shirt', 'scissors', 'bag', 'gift', 'tv', 'film', 'music', 'game', 'ticket', 'sparkles',
    'sofa', 'wrench', 'tools', 'sprout', 'trees', 'palette', 'piggy', 'card', 'bank', 'receipt', 'work',
    'laptop', 'charity', 'heart', 'package', 'tag'];
  /** Ordered name → icon rules: "=word" matches a whole word, other single words match word prefixes, phrases match substrings. */
  const ICON_RULES = [
    ['sofa', ['household', 'furniture', 'home goods']],
    ['home', ['mortgage', 'rent', 'housing', 'home', 'house', '=hoa']],
    ['bolt', ['utilit', 'electric', 'power', 'energy']],
    ['water', ['water', 'sewer']],
    ['flame', ['heating', 'propane', 'natural gas']],
    ['wifi', ['internet', 'wifi', 'broadband']],
    ['phone', ['phone', 'mobile', 'cell']],
    ['utensils', ['dining', 'restaurant', 'eating out', 'takeout', 'lunch']],
    ['coffee', ['coffee', 'cafe']],
    ['cart', ['grocer', 'food', 'supermarket']],
    ['gift', ['gift', 'birthday', 'christmas']],
    ['plane', ['travel', 'vacation', 'holiday', 'flight', 'trip']],
    ['school', ['student', 'school', 'tuition', 'education', 'college', 'university', '=uni', 'textbook', 'course', '=class', '=classes']],
    ['card', ['debt', 'loan', 'credit']],
    ['fuel', ['gas', 'fuel', 'petrol']],
    ['bus', ['transit', '=bus', 'train', 'metro', 'commute']],
    ['car', ['=car', '=cars', 'auto', 'vehicle', 'transport', 'parking', 'toll']],
    ['baby', ['baby', 'daycare', 'childcare', 'kid', 'child']],
    ['paw', ['=pet', '=pets', 'dog', '=cat', '=cats', '=vet']],
    ['pill', ['pharmacy', 'medicine', 'prescription']],
    ['health', ['health', 'medical', 'doctor', 'dental', 'hospital']],
    ['fitness', ['=gym', 'fitness', 'sport']],
    ['shield', ['insurance']],
    ['shirt', ['cloth', 'apparel', 'shoes']],
    ['scissors', ['hair', 'beauty', 'personal care', 'salon']],
    ['tv', ['stream', 'netflix', '=tv', 'subscription']],
    ['game', ['game', 'gaming']],
    ['sparkles', ['fun', 'entertainment', 'hobby', 'hobbies', 'treat']],
    ['wrench', ['repair', 'maintenance']],
    ['piggy', ['saving', 'emergency', 'invest']],
    ['bank', ['=tax', '=taxes', 'bank', '=fee', '=fees']],
    ['charity', ['charity', 'donation', 'giving', 'church', 'tithe']],
    ['work', ['business', 'work', 'office']],
    ['receipt', ['bill', 'misc']]
  ];
  /** Picks an icon for a category from words in its name ("Car insurance" → shield). Used when a plan doesn't say which icon; falls back to "tag". */
  function guessIcon(name) {
    const lower = String(name || '').toLowerCase();
    const words = lower.split(/[^a-z0-9]+/).filter(Boolean);
    for (let r = 0; r < ICON_RULES.length; r++) {
      const kws = ICON_RULES[r][1];
      for (let k = 0; k < kws.length; k++) {
        const kw = kws[k];
        const hit = kw.charAt(0) === '=' ? words.indexOf(kw.slice(1)) !== -1
          : kw.indexOf(' ') !== -1 ? lower.indexOf(kw) !== -1 : words.some((w) => w.indexOf(kw) === 0);
        if (hit) return ICON_RULES[r][0];
      }
    }
    return 'tag';
  }
  /** The category's own icon if it names a known one, otherwise a guess from its name. */
  function resolveIcon(cat) { return cat.icon && ICON_KEYS.indexOf(cat.icon) !== -1 ? cat.icon : guessIcon(cat.name); }
  const UNCATEGORIZED_ID = '__uncategorized__';
  const UNCATEGORIZED_COLOR = '#6B7280';
  const UNALLOCATED_COLOR = '#2B3140';
  const OVER_COLOR = '#EF4444';
  // Extra income (gifts, side jobs) has no category. Screens show it with these instead; they are never written to a file.
  const INCOME_ID = '__income__';
  const INCOME_COLOR = '#34D399';
  const INCOME_ICON = 'piggy';

  // ───────────────────────── file names ─────────────────────────
  function isConflictFile(name) { return name.indexOf('.sync-conflict-') !== -1; }

  /** "tx-<device>-<YYYY-MM>.jsonl" → its device and month, or null if the name isn't a log (conflict copies aren't). */
  function parseTxFileName(name) {
    if (isConflictFile(name)) return null;
    const m = TX_FILE_RE.exec(name);
    if (!m || !MONTH_RE.test(m[2])) return null;
    return { device: m[1], month: m[2] };
  }

  /** "plan-<YYYY-MM>.json" → its month, or null if the name isn't a plan file (conflict copies aren't). */
  function parsePlanFileName(name) {
    if (isConflictFile(name)) return null;
    const m = PLAN_FILE_RE.exec(name);
    if (!m || !MONTH_RE.test(m[1])) return null;
    return { month: m[1] };
  }

  /** The plan file's name for a month. */
  function planFileName(month) { return 'plan-' + month + '.json'; }
  /** A device's log file name for a month. */
  function txFileName(deviceId, month) { return 'tx-' + deviceId + '-' + month + '.jsonl'; }

  /** Makes a string safe to use in a file name as a device id: lowercase letters, digits and dashes, at most 40 characters. */
  function sanitizeDeviceId(raw) {
    const s = String(raw || '').toLowerCase().replace(/[^a-z0-9-]+/g, '-').replace(/^-+|-+$/g, '');
    return s.length ? s.slice(0, 40) : 'device';
  }

  // ───────────────────────── dates & months ─────────────────────────
  function pad(n, w) { let s = String(n); while (s.length < w) s = '0' + s; return s; }
  /** True for a "YYYY-MM" string with a real month. */
  function isValidMonth(m) { return typeof m === 'string' && MONTH_RE.test(m); }
  /** How many days the month has (28 to 31). */
  function daysInMonth(month) {
    const y = Number(month.slice(0, 4)); const mo = Number(month.slice(5, 7));
    return new Date(Date.UTC(y, mo, 0)).getUTCDate();
  }
  /** True for a "YYYY-MM-DD" string that is a real calendar date. */
  function isValidDate(d) {
    if (typeof d !== 'string') return false;
    const m = DATE_RE.exec(d);
    if (!m) return false;
    return Number(m[3]) <= daysInMonth(m[1] + '-' + m[2]);
  }
  /** The month `delta` months after (or, if negative, before) the given one. */
  function shiftMonth(month, delta) {
    const idx = Number(month.slice(0, 4)) * 12 + (Number(month.slice(5, 7)) - 1) + delta;
    const y = Math.floor(idx / 12);
    return pad(y, 4) + '-' + pad(idx - y * 12 + 1, 2);
  }
  /** The month before. */
  function prevMonth(month) { return shiftMonth(month, -1); }
  /** The month after. */
  function nextMonth(month) { return shiftMonth(month, 1); }
  /** "2026-12-05" → "2026-12". */
  function monthOfDate(date) { return date.slice(0, 7); }
  /** Today (or the given moment) as "YYYY-MM-DD" in the device's own time zone. */
  function localDateISO(now) {
    const d = now || new Date();
    return pad(d.getFullYear(), 4) + '-' + pad(d.getMonth() + 1, 2) + '-' + pad(d.getDate(), 2);
  }
  /** The current month as "YYYY-MM" in the device's own time zone. */
  function localMonth(now) { return localDateISO(now).slice(0, 7); }
  /** The current moment as an ISO timestamp in UTC, as written into every event. */
  function nowTs(now) { return (now || new Date()).toISOString(); }
  const TS_RE = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?(Z|[+-]\d{2}:\d{2})$/;
  /**
   * Strict ISO-8601 → epoch ms. Anything else is 0, so ordering is identical on every
   * platform (Date.parse would read zone-less strings as local time).
   */
  // Sorting compares the same timestamp strings many times; parse each one once.
  const tsCache = new Map();
  /** An event timestamp as milliseconds since 1970, or 0 if it isn't a strict ISO timestamp. Cached, because sorting calls it a lot. */
  function tsMillis(ts) {
    if (typeof ts !== 'string') return 0;
    let v = tsCache.get(ts);
    if (v === undefined) {
      if (tsCache.size > 50000) tsCache.clear();
      v = tsMillisRaw(ts);
      tsCache.set(ts, v);
    }
    return v;
  }

  /** The uncached parser behind tsMillis. */
  function tsMillisRaw(ts) {
    if (typeof ts !== 'string') return 0;
    const m = TS_RE.exec(ts);
    if (!m) return 0;
    const ms = m[7] ? Number((m[7] + '00').slice(0, 3)) : 0;
    let v = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6]), ms);
    if (m[8] !== 'Z') {
      const sign = m[8][0] === '-' ? -1 : 1;
      v -= sign * (Number(m[8].slice(1, 3)) * 60 + Number(m[8].slice(4, 6))) * 60000;
    }
    return Number.isFinite(v) ? v : 0;
  }
  const MONTH_NAMES = ['January', 'February', 'March', 'April', 'May', 'June', 'July',
    'August', 'September', 'October', 'November', 'December'];
  /** "2026-12" → "December 2026". */
  function monthLabel(month) { return MONTH_NAMES[Number(month.slice(5, 7)) - 1] + ' ' + month.slice(0, 4); }

  /** Fraction of the month elapsed for pacing: past = 1, future = 0, current = day/days. */
  function monthElapsed(month, now) {
    const cur = localMonth(now);
    if (month < cur) return 1;
    if (month > cur) return 0;
    const d = now || new Date();
    return d.getDate() / daysInMonth(month);
  }

  // ───────────────────────── money ─────────────────────────
  function toCents(n) { const v = Number(n); return Number.isFinite(v) ? Math.round(v * 100) : 0; }
  /** Cents → a plain number of dollars (only for writing JSON; all sums are done in cents). */
  function centsToNumber(c) { return c / 100; }
  /** Plain decimal string for files: 8450 → "84.5", 90000 → "900", 8455 → "84.55". */
  function centsToJson(c) {
    const neg = c < 0; const a = Math.abs(c);
    const whole = Math.floor(a / 100); const frac = a % 100;
    let s;
    if (frac === 0) s = String(whole);
    else if (frac % 10 === 0) s = whole + '.' + (frac / 10);
    else s = whole + '.' + pad(frac, 2);
    return (neg ? '-' : '') + s;
  }
  /** Cents → "$1,234.56" (or "-$5.00"), the way amounts are shown everywhere. */
  function formatMoney(cents) {
    const neg = cents < 0; const a = Math.abs(cents);
    const whole = Math.floor(a / 100).toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',');
    return (neg ? '-$' : '$') + whole + '.' + pad(a % 100, 2);
  }

  // ───────────────────────── keypad math ─────────────────────────
  /**
   * Evaluates "45.20 + 12.80", "3 × 4.99", "(20+5)/2". Supports + − × ÷ * / and parentheses,
   * unary minus. Returns a finite number or null.
   */
  function evalExpression(input) {
    if (typeof input !== 'string') return null;
    const src = input.replace(/×/g, '*').replace(/÷/g, '/').replace(/−/g, '-').replace(/,/g, '').replace(/\s+/g, '');
    if (!src.length) return null;
    let i = 0;
    function peek() { return src[i]; }
    function number() {
      const start = i; let dots = 0;
      while (i < src.length && (/[0-9]/.test(src[i]) || src[i] === '.')) { if (src[i] === '.') dots++; i++; }
      if (i === start || dots > 1) throw new Error('num');
      const text = src.slice(start, i);
      if (text === '.') throw new Error('num');
      return parseFloat(text);
    }
    function factor() {
      const c = peek();
      if (c === '-') { i++; return -factor(); }
      if (c === '+') { i++; return factor(); }
      if (c === '(') {
        i++; const v = expr();
        if (peek() === ')') i++; // tolerate a missing trailing ')'
        else if (i < src.length) throw new Error('paren');
        return v;
      }
      return number();
    }
    function term() {
      let v = factor();
      while (peek() === '*' || peek() === '/') {
        const op = src[i++];
        if (i >= src.length) return v; // tolerate trailing operator while typing
        const r = factor();
        v = op === '*' ? v * r : v / r;
      }
      return v;
    }
    function expr() {
      let v = term();
      while (peek() === '+' || peek() === '-') {
        const op = src[i++];
        if (i >= src.length) return v;
        const r = term();
        v = op === '+' ? v + r : v - r;
      }
      return v;
    }
    try {
      const v = expr();
      if (i !== src.length) return null;
      return Number.isFinite(v) ? Math.round(v * 100) / 100 : null;
    } catch (e) { return null; }
  }

  // ───────────────────────── plans ─────────────────────────
  function str(v, d) { return typeof v === 'string' ? v : d; }

  /** Normalises untrusted plan JSON. Amounts become integer cents (allocatedCents/incomeCents). */
  function normalizePlan(raw, month) {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
    const cats = [];
    const seen = {};
    const list = Array.isArray(raw.categories) ? raw.categories : [];
    for (let k = 0; k < list.length; k++) {
      const c = list[k];
      if (!c || typeof c !== 'object') continue;
      const id = str(c.id, '').trim();
      if (!id || seen[id]) continue;
      seen[id] = true;
      cats.push({
        id: id,
        name: str(c.name, id).slice(0, 60),
        color: HEX_RE.test(str(c.color, '')) ? c.color.toUpperCase() : PALETTE[cats.length % PALETTE.length],
        icon: ICON_KEYS.indexOf(str(c.icon, '')) !== -1 ? c.icon : '',
        allocatedCents: Math.max(0, toCents(c.allocated)),
        rollover: c.rollover === true,
        fixed_recurring: c.fixed_recurring === true
      });
    }
    // Categories taken out of this month on purpose, so they aren't offered back (see missingCategories).
    const removed = (Array.isArray(raw.removed) ? raw.removed : []).filter(function (id, k, all) {
      return typeof id === 'string' && id && !seen[id] && all.indexOf(id) === k;
    });
    return {
      month: isValidMonth(raw.month) ? raw.month : month,
      incomeCents: Math.max(0, toCents(raw.income)),
      updated_at: str(raw.updated_at, ''),
      categories: cats,
      removed: removed
    };
  }

  /** A string as a JSON string literal, quotes included. */
  function jsonString(s) { return JSON.stringify(String(s)); }

  /** Deterministic plan serialisation (fixed key order, 2-space indent, trailing newline). */
  function serializePlan(plan) {
    const lines = [];
    lines.push('{');
    lines.push('  "month": ' + jsonString(plan.month) + ',');
    lines.push('  "income": ' + centsToJson(plan.incomeCents) + ',');
    lines.push('  "updated_at": ' + jsonString(plan.updated_at) + ',');
    if (!plan.categories.length) {
      lines.push('  "categories": []');
    } else {
      lines.push('  "categories": [');
      plan.categories.forEach(function (c, idx) {
        lines.push('    {');
        lines.push('      "id": ' + jsonString(c.id) + ',');
        lines.push('      "name": ' + jsonString(c.name) + ',');
        lines.push('      "color": ' + jsonString(c.color) + ',');
        if (c.icon) lines.push('      "icon": ' + jsonString(c.icon) + ',');
        lines.push('      "allocated": ' + centsToJson(c.allocatedCents) + ',');
        lines.push('      "rollover": ' + (c.rollover ? 'true' : 'false') + ',');
        lines.push('      "fixed_recurring": ' + (c.fixed_recurring ? 'true' : 'false'));
        lines.push('    }' + (idx < plan.categories.length - 1 ? ',' : ''));
      });
      lines.push('  ]');
    }
    if (plan.removed && plan.removed.length) {
      lines[lines.length - 1] += ',';
      lines.push('  "removed": [' + plan.removed.map(jsonString).join(', ') + ']');
    }
    lines.push('}');
    return lines.join('\n') + '\n';
  }

  /** A category name → a short id-safe word ("Dining Out" → "dining_out"). */
  function slug(name) {
    return String(name || '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 24) || 'category';
  }
  /** n random hex digits (for new category and device ids). */
  function randomHex(n) {
    let s = '';
    for (let k = 0; k < n; k++) s += Math.floor(Math.random() * 16).toString(16);
    return s;
  }
  /** New ids carry a random suffix so two devices adding "Pets" offline don't collide. */
  function newCategoryId(name, existingIds) {
    let id;
    do { id = 'cat_' + slug(name) + '_' + randomHex(4); } while (existingIds && existingIds.indexOf(id) !== -1);
    return id;
  }

  /** The categories a brand-new plan starts with. */
  function starterCategories() {
    const defs = [
      ['cat_housing', 'Housing', '#6C7CF0', 'home', false, true],
      ['cat_utilities', 'Utilities', '#22B8CF', 'bolt', false, true],
      ['cat_groceries', 'Groceries', '#34C38F', 'cart', true, false],
      ['cat_transport', 'Transport', '#F5A524', 'car', false, false],
      ['cat_dining', 'Dining Out', '#EF5DA8', 'utensils', true, false],
      ['cat_household', 'Household', '#C08B5C', 'sofa', false, false],
      ['cat_fun', 'Fun Money', '#9B7BF4', 'sparkles', false, false],
      ['cat_savings', 'Savings', '#2EC4B6', 'piggy', true, false]
    ];
    return defs.map(function (d) {
      return { id: d[0], name: d[1], color: d[2], icon: d[3], allocatedCents: 0, rollover: d[4], fixed_recurring: d[5] };
    });
  }

  /** An empty plan for a month, stamped with the current time. */
  function newPlan(month, categories, incomeCents, now) {
    return { month: month, incomeCents: incomeCents || 0, updated_at: nowTs(now), categories: categories || [], removed: [] };
  }

  // ───────────────────────── events ─────────────────────────
  function uuidv4() {
    if (typeof crypto !== 'undefined' && crypto.randomUUID) return crypto.randomUUID();
    const h = randomHex(32).split('');
    h[12] = '4'; h[16] = '89ab'[Math.floor(Math.random() * 4)];
    const s = h.join('');
    return s.slice(0, 8) + '-' + s.slice(8, 12) + '-' + s.slice(12, 16) + '-' + s.slice(16, 20) + '-' + s.slice(20);
  }

  /**
   * Parses a JSONL file's text. Returns { entries:[{ev,file,line}], malformed, partialTail }.
   * A final line without a trailing newline that fails to parse is treated as an in-flight
   * Syncthing write (partialTail), not as corruption.
   */
  function parseJsonl(text, fileName) {
    const out = { entries: [], malformed: 0, partialTail: false };
    if (typeof text !== 'string' || !text.length) return out;
    const parts = text.split('\n');
    const endsWithNewline = text.charCodeAt(text.length - 1) === 10;
    for (let k = 0; k < parts.length; k++) {
      const line = parts[k].replace(/\r$/, '').trim();
      if (!line) continue;
      const isTail = k === parts.length - 1 && !endsWithNewline;
      let ev = null;
      try { ev = JSON.parse(line); } catch (e) { ev = null; }
      if (!ev || typeof ev !== 'object' || Array.isArray(ev) || typeof ev.op !== 'string') {
        if (isTail) out.partialTail = true; else out.malformed++;
        continue;
      }
      out.entries.push({ ev: ev, file: fileName, line: k });
    }
    return out;
  }

  /** The one order every device applies events in: by timestamp, then file name, then line number. This is what makes merging give the same result everywhere. */
  function compareEntries(a, b) {
    const ta = tsMillis(a.ev.ts); const tb = tsMillis(b.ev.ts);
    if (ta !== tb) return ta < tb ? -1 : 1;
    if (a.file !== b.file) return a.file < b.file ? -1 : 1;
    return a.line - b.line;
  }

  /** True if an "add" line has everything a transaction needs. Invalid lines are ignored, never fatal. */
  function validAdd(ev) {
    return typeof ev.id === 'string' && ev.id.length > 0 && isValidDate(ev.date) &&
      typeof ev.cat_id === 'string' && ev.cat_id.length > 0 &&
      typeof ev.amount === 'number' && Number.isFinite(ev.amount);
  }
  /** True if an "income" line has everything it needs. Like validAdd, but there is no category. */
  function validIncome(ev) {
    return typeof ev.id === 'string' && ev.id.length > 0 && isValidDate(ev.date) &&
      typeof ev.amount === 'number' && Number.isFinite(ev.amount);
  }
  /** True if an "edit" or "delete" line says which entry it's about. */
  function validTarget(ev) { return typeof ev.target_id === 'string' && ev.target_id.length > 0; }

  /**
   * Replays every device's events in one agreed order (see compareEntries) and returns the entries that
   * are left. The rules: the first "add" (or "income") for an id wins, edits apply in order, and a delete
   * always wins, whatever order it arrives in.
   * Spending and extra income come back as separate lists, so nothing that adds up spending can count
   * income by accident.
   * Returns { transactions, income, allIds:Set (every id ever added, deleted or not), invalid }.
   */
  function mergeEvents(entries) {
    const sorted = entries.slice().sort(compareEntries);
    const adds = new Map();
    const deleted = new Set();
    const edits = new Map();
    let invalid = 0;
    for (let k = 0; k < sorted.length; k++) {
      const e = sorted[k]; const ev = e.ev;
      if (ev.op === 'add' || ev.op === 'income') {
        const isIncome = ev.op === 'income';
        if (!(isIncome ? validIncome(ev) : validAdd(ev))) { invalid++; continue; }
        if (adds.has(ev.id)) continue; // first by (ts,file,line) wins
        const fileDevice = parseTxFileName(e.file);
        adds.set(ev.id, {
          id: ev.id,
          ts: typeof ev.ts === 'string' ? ev.ts : '',
          date: ev.date,
          device: typeof ev.device === 'string' ? ev.device : (fileDevice ? fileDevice.device : ''),
          author: typeof ev.author === 'string' ? ev.author : '',
          logged_by: typeof ev.logged_by === 'string' ? ev.logged_by : '',
          income: isIncome,
          cat_id: isIncome ? INCOME_ID : ev.cat_id,
          amountCents: toCents(ev.amount),
          note: typeof ev.note === 'string' ? ev.note : '',
          edited: false,
          updated_ts: typeof ev.ts === 'string' ? ev.ts : ''
        });
      } else if (ev.op === 'delete') {
        if (!validTarget(ev)) { invalid++; continue; }
        deleted.add(ev.target_id);
      } else if (ev.op === 'edit') {
        if (!validTarget(ev)) { invalid++; continue; }
        if (!edits.has(ev.target_id)) edits.set(ev.target_id, []);
        edits.get(ev.target_id).push(ev); // already in key order
      } else {
        invalid++;
      }
    }
    const left = [];
    adds.forEach(function (tx, id) {
      if (deleted.has(id)) return;
      const list = edits.get(id);
      if (list) {
        const month = monthOfDate(tx.date);
        for (let k = 0; k < list.length; k++) {
          const p = list[k];
          if (!tx.income && typeof p.cat_id === 'string' && p.cat_id.length) tx.cat_id = p.cat_id;
          if (typeof p.amount === 'number' && Number.isFinite(p.amount)) tx.amountCents = toCents(p.amount);
          if (typeof p.note === 'string') tx.note = p.note;
          if (typeof p.author === 'string' && p.author.length) tx.author = p.author;
          if (isValidDate(p.date) && monthOfDate(p.date) === month) tx.date = p.date;
          tx.edited = true;
          if (typeof p.ts === 'string') tx.updated_ts = p.ts;
        }
      }
      left.push(tx);
    });
    left.sort(function (a, b) {
      if (a.date !== b.date) return a.date < b.date ? 1 : -1;
      const ta = tsMillis(a.ts); const tb = tsMillis(b.ts);
      if (ta !== tb) return ta < tb ? 1 : -1;
      return a.id < b.id ? -1 : (a.id > b.id ? 1 : 0);
    });
    return {
      transactions: left.filter(function (t) { return !t.income; }),
      income: left.filter(function (t) { return t.income; }),
      allIds: new Set(adds.keys()), invalid: invalid
    };
  }

  /** Builds an "add" event (a new expense or refund). `logged_by` is kept only when someone else entered it. */
  function makeAddEvent(o) {
    const ev = {
      op: 'add', id: o.id || uuidv4(), ts: o.ts || nowTs(), date: o.date, device: o.device,
      author: o.author || '', cat_id: o.cat_id, amountCents: o.amountCents, note: o.note || ''
    };
    // Who typed it in, when that's someone other than the person the spending belongs to.
    if (o.logged_by && o.logged_by !== ev.author) ev.logged_by = o.logged_by;
    return ev;
  }
  /** Builds an "income" event: extra money coming in, such as a gift. Like "add", but with no category. `author` is who received it. */
  function makeIncomeEvent(o) {
    const ev = {
      op: 'income', id: o.id || uuidv4(), ts: o.ts || nowTs(), date: o.date, device: o.device,
      author: o.author || '', amountCents: o.amountCents, note: o.note || ''
    };
    if (o.logged_by && o.logged_by !== ev.author) ev.logged_by = o.logged_by;
    return ev;
  }
  /** Builds an "edit" event. Only the fields that are given are changed; the rest of the entry is left alone. */
  function makeEditEvent(o) {
    const ev = { op: 'edit', id: uuidv4(), target_id: o.target_id, ts: o.ts || nowTs(), device: o.device };
    if (o.date !== undefined) ev.date = o.date;
    if (o.cat_id !== undefined) ev.cat_id = o.cat_id;
    if (o.amountCents !== undefined) ev.amountCents = o.amountCents;
    if (o.note !== undefined) ev.note = o.note;
    if (o.author !== undefined) ev.author = o.author;
    return ev;
  }
  /** Builds a "delete" event for an entry. */
  function makeDeleteEvent(o) {
    return { op: 'delete', id: uuidv4(), target_id: o.target_id, ts: o.ts || nowTs(), device: o.device };
  }

  /** One JSON line, fixed key order, no trailing newline. */
  function serializeEvent(ev) {
    const parts = ['"op":' + jsonString(ev.op)];
    function s(k) { if (ev[k] !== undefined) parts.push(jsonString(k) + ':' + jsonString(ev[k])); }
    if (ev.op === 'add' || ev.op === 'income') {
      s('id'); s('ts'); s('date'); s('device'); s('author'); s('logged_by'); s('cat_id');
      parts.push('"amount":' + centsToJson(ev.amountCents));
      s('note');
    } else {
      s('id'); s('target_id'); s('ts'); s('device');
      if (ev.op === 'edit') {
        s('date'); s('cat_id');
        if (ev.amountCents !== undefined) parts.push('"amount":' + centsToJson(ev.amountCents));
        s('note'); s('author');
      }
    }
    return '{' + parts.join(',') + '}';
  }

  /** The id a one-tap fixed bill gets: "fixed-<category>-<month>". */
  function fixedStampBase(catId, month) { return 'fixed-' + catId + '-' + month; }
  /** Deterministic id so two devices stamping offline collapse into one transaction. */
  function nextFixedStampId(catId, month, allIds) {
    const base = fixedStampBase(catId, month);
    if (!allIds.has(base)) return base;
    for (let k = 2; ; k++) { const id = base + '-r' + k; if (!allIds.has(id)) return id; }
  }

  // ───────────────────────── month view ─────────────────────────
  /** A copy of a plan, used as-is for a later month that has no plan of its own. */
  function inheritPlan(src, month) {
    return {
      month: month, incomeCents: src.incomeCents, updatedAt: src.updatedAt,
      categories: src.categories.map(function (c) { return Object.assign({}, c); }), removed: []
    };
  }

  /**
   * Categories in `earlier` (a list, normally last month's) that `plan` doesn't have. A month with its own
   * plan doesn't pick up categories added to the month before it, so the Plan screen offers them. Leaves
   * out any removed on purpose, and any whose name is already in the plan (added again by hand).
   */
  function missingCategories(plan, earlier) {
    const key = function (c) { return c.name.trim().toLowerCase(); };
    const ids = new Set(plan.categories.map(function (c) { return c.id; }).concat(plan.removed || []));
    const names = new Set(plan.categories.map(key));
    return earlier.filter(function (c) { return !ids.has(c.id) && !names.has(key(c)); });
  }

  /**
   * loader: {
   *   plan(month)   -> { plan: rawJson|null, error: string|null }
   *   events(month) -> { entries, malformed, partialTail, files:[names] }
   *   planMonths()  -> array of months that have a plan file
   * }
   * All money in the result is integer cents.
   */
  /** Everything the screens need for one month, worked out from the raw files: the plan (or the one it inherits), each category with its carry-over, spending and status, the merged transactions, per-person totals, the forecast and any warnings. The loader supplies file contents; nothing here touches storage. */
  function computeMonthView(month, loader, now) {
    const dataMemo = new Map();
    const envMemo = new Map();
    const ownMemo = new Map();
    const planMonths = (loader.planMonths() || []).filter(isValidMonth).sort();

    /** The month's own plan file, if it has one and it can be read. */
    function ownPlan(m) {
      if (!ownMemo.has(m)) {
        const p = loader.plan(m);
        ownMemo.set(m, { plan: p.plan ? normalizePlan(p.plan, m) : null, error: p.error || null });
      }
      return ownMemo.get(m);
    }

    /** The plan a month runs on: its own, or else the newest readable plan before it (plans carry forward). */
    function resolvePlan(m) {
      const own = ownPlan(m);
      if (own.plan) return { plan: own.plan, source: m };
      const oldest = shiftMonth(m, -INHERIT_LOOKBACK_MONTHS);
      for (let k = planMonths.length - 1; k >= 0; k--) {
        const pm = planMonths[k];
        if (pm >= m) continue;
        if (pm < oldest) break;
        const src = ownPlan(pm).plan;
        if (src) return { plan: inheritPlan(src, m), source: pm };
      }
      return null;
    }

    function monthData(m) {
      if (!dataMemo.has(m)) {
        const resolved = resolvePlan(m);
        const ev = loader.events(m);
        const merged = mergeEvents(ev.entries);
        dataMemo.set(m, {
          plan: resolved ? resolved.plan : null, planSource: resolved ? resolved.source : null,
          planError: ownPlan(m).error, merged: merged,
          malformed: (ev.malformed || 0) + merged.invalid, partialTail: !!ev.partialTail,
          files: ev.files || []
        });
      }
      return dataMemo.get(m);
    }

    function spentByCat(txs) {
      const map = new Map();
      for (let k = 0; k < txs.length; k++) {
        const t = txs[k];
        map.set(t.cat_id, (map.get(t.cat_id) || 0) + t.amountCents);
      }
      return map;
    }

    function envelopes(m, depth) {
      if (envMemo.has(m)) return envMemo.get(m);
      const d = monthData(m);
      if (!d.plan) { envMemo.set(m, null); return null; }
      const spent = spentByCat(d.merged.transactions);
      const needsPrev = d.plan.categories.some(function (c) { return c.rollover; });
      const prev = needsPrev && depth < ROLLOVER_MAX_DEPTH ? envelopes(prevMonth(m), depth + 1) : null;
      const map = new Map();
      d.plan.categories.forEach(function (c) {
        let carry = 0;
        if (c.rollover && prev && prev.has(c.id)) { const p = prev.get(c.id); carry = p.effective - p.spent; }
        map.set(c.id, { allocated: c.allocatedCents, carry: carry, effective: c.allocatedCents + carry, spent: spent.get(c.id) || 0 });
      });
      envMemo.set(m, map);
      return map;
    }

    const cur = monthData(month);
    const env = envelopes(month, 0);
    const elapsed = monthElapsed(month, now);

    // Categories for jotting: the plan in effect this month (its own or carried forward), else the newest
    // readable plan at all (months before the first plan). A plan file that is mid-sync and unparseable
    // is skipped, so jotting keeps working.
    let jotSource = cur.plan ? month : null;
    if (!jotSource) {
      for (let k = planMonths.length - 1; k >= 0; k--) { if (ownPlan(planMonths[k]).plan) { jotSource = planMonths[k]; break; } }
    }
    const jotPlan = jotSource ? (jotSource === month ? cur.plan : ownPlan(jotSource).plan) : null;
    const jotCategories = jotPlan ? jotPlan.categories.map(function (c) { return { id: c.id, name: c.name, color: c.color, icon: resolveIcon(c) }; }) : [];

    const nameLookup = new Map();
    jotCategories.forEach(function (c) { nameLookup.set(c.id, c); });
    if (cur.plan) cur.plan.categories.forEach(function (c) { nameLookup.set(c.id, c); });

    const txs = cur.merged.transactions;
    const liveIds = new Set(txs.map(function (t) { return t.id; }));
    const planIds = new Set(cur.plan ? cur.plan.categories.map(function (c) { return c.id; }) : []);

    const categories = [];
    let allocatedTotal = 0, effectiveTotal = 0, spentTotal = 0;
    if (cur.plan) {
      cur.plan.categories.forEach(function (c) {
        const e = env.get(c.id);
        const pct = e.effective > 0 ? e.spent / e.effective : (e.spent > 0 ? Infinity : 0);
        let status = 'ok';
        if (e.effective <= 0) status = e.spent > 0 ? 'over' : 'ok';
        else if (pct > 1) status = 'over';
        else if (!c.fixed_recurring && pct > elapsed + PACE_TOLERANCE) status = 'ahead'; // bills are paid up front
        const base = fixedStampBase(c.id, month);
        let stamped = false;
        liveIds.forEach(function (id) { if (id === base || id.indexOf(base + '-r') === 0) stamped = true; });
        categories.push({
          id: c.id, name: c.name, color: c.color, icon: resolveIcon(c), rollover: c.rollover, fixed_recurring: c.fixed_recurring,
          allocated: e.allocated, carry: e.carry, effective: e.effective, spent: e.spent,
          remaining: e.effective - e.spent, pct: pct, status: status, fixedStamped: stamped, projected: 0, prevSpent: 0
        });
        allocatedTotal += e.allocated; effectiveTotal += e.effective; spentTotal += e.spent;
      });
    }
    let uncategorizedSpent = 0;
    txs.forEach(function (t) { if (!planIds.has(t.cat_id)) uncategorizedSpent += t.amountCents; });
    if (!cur.plan) spentTotal = 0;
    spentTotal += uncategorizedSpent;

    const authors = [];
    function sawAuthor(t) { if (t.author && authors.indexOf(t.author) === -1) authors.push(t.author); }
    const transactions = txs.map(function (t) {
      const c = nameLookup.get(t.cat_id);
      sawAuthor(t);
      return {
        id: t.id, ts: t.ts, date: t.date, device: t.device, author: t.author, loggedBy: t.logged_by, cat_id: t.cat_id,
        amountCents: t.amountCents, note: t.note, edited: t.edited,
        catName: c ? c.name : 'Uncategorized', catColor: c ? c.color : UNCATEGORIZED_COLOR, catIcon: c ? resolveIcon(c) : 'tag',
        inPlan: planIds.has(t.cat_id), income: false
      };
    });

    // Extra income: listed and totalled on its own. It never touches spending, budgets or the forecast.
    let extraIncome = 0;
    const income = cur.merged.income.map(function (t) {
      sawAuthor(t);
      extraIncome += t.amountCents;
      return {
        id: t.id, ts: t.ts, date: t.date, device: t.device, author: t.author, loggedBy: t.logged_by, cat_id: INCOME_ID,
        amountCents: t.amountCents, note: t.note, edited: t.edited,
        catName: 'Income', catColor: INCOME_COLOR, catIcon: INCOME_ICON, inPlan: false, income: true
      };
    });

    // Spending per person: totals and their categories, biggest first. Names compare by code unit so
    // both platforms order ties the same way.
    // One-tap fixed bills (ids starting "fixed-") belong to the household, not to whoever tapped the button.
    const personMap = new Map();
    let sharedBills = 0;
    transactions.forEach(function (t) {
      if (t.id.indexOf('fixed-') === 0) { sharedBills += t.amountCents; return; }
      const name = t.author || '';
      if (!personMap.has(name)) personMap.set(name, { name: name, spent: 0, count: 0, cats: new Map() });
      const p = personMap.get(name);
      p.spent += t.amountCents; p.count++;
      const key = t.inPlan ? t.cat_id : '';
      if (!p.cats.has(key)) p.cats.set(key, { id: key, name: t.catName, color: t.catColor, icon: t.catIcon, spent: 0, count: 0 });
      const pc = p.cats.get(key);
      pc.spent += t.amountCents; pc.count++;
    });
    function cmpStr(a, b) { return a < b ? -1 : (a > b ? 1 : 0); }
    const byPerson = Array.from(personMap.values()).map(function (p) {
      const cats = Array.from(p.cats.values()).sort(function (a, b) { return b.spent - a.spent || cmpStr(a.id, b.id); });
      return { name: p.name, spent: p.spent, count: p.count, categories: cats };
    }).sort(function (a, b) { return b.spent - a.spent || cmpStr(a.name, b.name); });

    // Everyone seen recently, so you can log for a partner even before they've spent anything this month.
    const people = authors.slice();
    for (let k = 1; k <= PEOPLE_LOOKBACK_MONTHS; k++) {
      const merged = monthData(shiftMonth(month, -k)).merged;
      merged.transactions.concat(merged.income).forEach(function (t) {
        if (t.author && people.indexOf(t.author) === -1) people.push(t.author);
      });
    }
    people.sort(cmpStr);

    // Month-end forecast. Closed months show how they finished; upcoming months haven't started.
    // This month: bills count at their planned amount (or what was paid, if more); everyday categories
    // continue at their spending rate so far, blended with the planned rate during the first week.
    const curMonth = localMonth(now);
    let forecast;
    if (!cur.plan) {
      forecast = { state: 'none', projected: spentTotal, budget: 0, diff: 0 };
    } else if (month < curMonth) {
      categories.forEach(function (c) { c.projected = c.spent; });
      forecast = { state: 'closed', projected: spentTotal, budget: effectiveTotal, diff: effectiveTotal - spentTotal };
    } else if (month > curMonth) {
      categories.forEach(function (c) { c.projected = Math.max(c.spent, c.effective); });
      forecast = { state: 'upcoming', projected: effectiveTotal, budget: effectiveTotal, diff: 0 };
    } else {
      const daysIn = daysInMonth(month);
      const day = (now || new Date()).getDate();
      const daysLeft = daysIn - day;
      const w = Math.min(1, day / FORECAST_RAMP_DAYS);
      let projected = uncategorizedSpent;
      categories.forEach(function (c) {
        if (c.fixed_recurring) c.projected = Math.max(c.spent, c.effective);
        else {
          const actualRate = Math.max(0, c.spent) / day;
          const plannedRate = Math.max(0, c.effective) / daysIn;
          c.projected = Math.round(c.spent + (w * actualRate + (1 - w) * plannedRate) * daysLeft);
        }
        projected += c.projected;
      });
      forecast = { state: 'current', projected: projected, budget: effectiveTotal, diff: effectiveTotal - projected };
    }

    // Compared with the same point last month: this month so far against last month up to the same day
    // (a finished month is compared with all of the month before). One-tap fixed bills are left out,
    // because the day they get logged moves around and would swamp the comparison.
    const cutoffDay = month < curMonth ? 31 : (month > curMonth ? 0 : (now || new Date()).getDate());
    const prevByCat = new Map();
    let prevTotal = 0;
    let prevAny = false;
    monthData(shiftMonth(month, -1)).merged.transactions.forEach(function (t) {
      if (t.id.indexOf('fixed-') === 0) return;
      prevAny = true;
      if (parseInt(t.date.slice(8, 10), 10) > cutoffDay) return;
      prevByCat.set(t.cat_id, (prevByCat.get(t.cat_id) || 0) + t.amountCents);
      prevTotal += t.amountCents;
    });
    let curEveryday = 0;
    transactions.forEach(function (t) { if (t.id.indexOf('fixed-') !== 0) curEveryday += t.amountCents; });
    categories.forEach(function (c) { c.prevSpent = prevByCat.get(c.id) || 0; });
    const compare = { has: prevAny && cutoffDay > 0, current: curEveryday, previous: prevTotal, day: cutoffDay };

    // Only this month and later ones: an old month without a newer category is just history.
    const lastMonth = cur.planSource === month && month >= localMonth(now) ? resolvePlan(shiftMonth(month, -1)) : null;
    const missing = lastMonth ? missingCategories(cur.plan, lastMonth.plan.categories) : [];

    const plannedIncome = cur.plan ? cur.plan.incomeCents : 0;
    return {
      month: month,
      monthLabel: monthLabel(month),
      isCurrentMonth: month === localMonth(now),
      elapsed: elapsed,
      today: localDateISO(now),
      plan: cur.plan,
      planError: cur.planError,
      planInherited: !!cur.plan && cur.planSource !== month,
      planSourceMonth: cur.planSource,
      missing: missing,
      jotCategories: jotCategories,
      jotSourceMonth: jotSource,
      categories: categories,
      uncategorizedSpent: uncategorizedSpent,
      totals: {
        income: plannedIncome, allocated: allocatedTotal, unallocated: plannedIncome - allocatedTotal,
        effective: effectiveTotal, spent: spentTotal, extraIncome: extraIncome
      },
      forecast: forecast,
      compare: compare,
      transactions: transactions,
      income: income,
      authors: authors.sort(),
      people: people,
      byPerson: byPerson,
      sharedBills: sharedBills,
      allIds: Array.from(cur.merged.allIds),
      warnings: { malformedLines: cur.malformed, partialTail: cur.partialTail },
      files: cur.files
    };
  }

  /** A month's spending and extra income as one list, newest first, for Activity. */
  function monthEntries(view) {
    return view.transactions.concat(view.income).sort(function (a, b) {
      if (a.date !== b.date) return a.date < b.date ? 1 : -1;
      return (tsMillis(b.ts) - tsMillis(a.ts)) || (a.id < b.id ? -1 : (a.id > b.id ? 1 : 0));
    });
  }

  // ───────────────────────── devices ─────────────────────────
  /**
   * One summary per device that has written logs, newest activity first. logs: [{ name, text, mtime }]
   * for the folder's tx files (conflict copies are skipped). Old devices pile up after reinstalls,
   * because each install starts its own log; see moveLines for tidying them into this device.
   */
  function summarizeDevices(logs, thisDevice) {
    const map = new Map();
    function dev(id) {
      if (!map.has(id)) map.set(id, { device: id, isThis: id === thisDevice, files: [], months: [], entries: 0, adds: 0, malformed: 0, lastTs: null, lastMillis: 0, authors: [] });
      return map.get(id);
    }
    if (thisDevice) dev(thisDevice);
    logs.forEach(function (log) {
      if (isConflictFile(log.name)) return;
      const info = parseTxFileName(log.name);
      if (!info) return;
      const d = dev(info.device);
      d.files.push(log.name);
      if (d.months.indexOf(info.month) === -1) d.months.push(info.month);
      const parsed = parseJsonl(log.text || '', log.name);
      d.malformed += parsed.malformed + (parsed.partialTail ? 1 : 0);
      parsed.entries.forEach(function (e) {
        d.entries++;
        if (e.ev.op === 'add' || e.ev.op === 'income') {
          d.adds++;
          if (typeof e.ev.author === 'string' && e.ev.author && d.authors.indexOf(e.ev.author) === -1) d.authors.push(e.ev.author);
        }
        const ms = tsMillis(e.ev.ts);
        if (Number.isFinite(ms) && ms > d.lastMillis) { d.lastMillis = ms; d.lastTs = e.ev.ts; }
      });
      if (!d.lastTs && log.mtime > d.lastMillis) d.lastMillis = log.mtime;
    });
    const out = Array.from(map.values());
    out.forEach(function (d) { d.files.sort(); d.months.sort(); d.authors.sort(); });
    return out.sort(function (a, b) {
      return (b.isThis - a.isThis) || (b.lastMillis - a.lastMillis) || (a.device < b.device ? -1 : (a.device > b.device ? 1 : 0));
    });
  }

  /**
   * The lines of a device log worth keeping when it's moved into another device's log: every line that
   * is a readable event, exactly as written. Torn or garbled lines are left behind (they never counted).
   */
  function moveLines(text) {
    const parsed = parseJsonl(text || '', '');
    const parts = String(text || '').split('\n');
    return parsed.entries.map(function (e) { return parts[e.line].replace(/\r$/, '').trim(); });
  }

  // ───────────────────────── undo ─────────────────────────
  /**
   * The events that take back the last thing done. Logs are append-only, so undo is more events:
   *   { kind: 'add', items: [{ id, month }] }           → delete what was added
   *   { kind: 'edit', before: tx }                      → edit it back to how it was
   *   { kind: 'move', newId, newMonth, before: tx }     → delete the moved copy, put the original back
   *   { kind: 'delete', before: tx }                    → put it back
   * A deleted id can never come back (deletes always win), so "put it back" adds the same entry under a
   * new id, keeping its original time so it sits where it was. Returns [{ month, ev }].
   */
  function undoEvents(action, device, allIds) {
    const out = [];
    function readd(t) {
      const month = monthOfDate(t.date);
      if (t.income) {
        out.push({ month: month, ev: makeIncomeEvent({
          ts: t.ts, date: t.date, device: device, author: t.author, logged_by: t.loggedBy || t.logged_by || '', amountCents: t.amountCents, note: t.note
        }) });
        return;
      }
      const fixed = String(t.id).indexOf('fixed-') === 0;
      out.push({ month: month, ev: makeAddEvent({
        id: fixed ? nextFixedStampId(t.cat_id, month, allIds || new Set()) : undefined, ts: t.ts, date: t.date, device: device,
        author: t.author, logged_by: t.loggedBy || t.logged_by || '', cat_id: t.cat_id, amountCents: t.amountCents, note: t.note
      }) });
    }
    if (action.kind === 'add') {
      action.items.forEach(function (it) { out.push({ month: it.month, ev: makeDeleteEvent({ target_id: it.id, device: device }) }); });
    } else if (action.kind === 'edit') {
      const b = action.before;
      out.push({ month: monthOfDate(b.date), ev: makeEditEvent({ target_id: b.id, device: device, date: b.date, cat_id: b.income ? undefined : b.cat_id, amountCents: b.amountCents, note: b.note, author: b.author || undefined }) });
    } else if (action.kind === 'move') {
      out.push({ month: action.newMonth, ev: makeDeleteEvent({ target_id: action.newId, device: device }) });
      readd(action.before);
    } else if (action.kind === 'delete') {
      readd(action.before);
    } else {
      throw new Error('Nothing to undo');
    }
    return out;
  }

  // ───────────────────────── backup & restore ─────────────────────────
  /**
   * What restoring a backup into the folder would do. backup and current are [{ name, text }].
   * Restore only ever adds: entries the folder no longer has go into THIS device's logs (so the
   * one-writer rule holds), and plan files the folder no longer has are written back. Nothing that's
   * there now is changed or removed, so restoring twice, or restoring an old backup, is harmless.
   */
  function planRestore(backup, current, thisDevice) {
    const have = new Set();
    const names = new Set();
    current.forEach(function (f) {
      names.add(f.name);
      if (!isConflictFile(f.name) && parseTxFileName(f.name)) moveLines(f.text).forEach(function (l) { have.add(l); });
    });
    const appends = new Map();
    const plans = [];
    let entries = 0;
    backup.slice().sort(function (a, b) { return a.name < b.name ? -1 : (a.name > b.name ? 1 : 0); }).forEach(function (f) {
      if (isConflictFile(f.name)) return;
      const tx = parseTxFileName(f.name);
      if (tx) {
        const own = txFileName(thisDevice, tx.month);
        moveLines(f.text).forEach(function (l) {
          if (have.has(l)) return;
          have.add(l);
          if (!appends.has(own)) appends.set(own, []);
          appends.get(own).push(l);
          entries++;
        });
      } else if (parsePlanFileName(f.name) && !names.has(f.name)) {
        let ok = false;
        try { const j = JSON.parse(f.text); ok = !!j && typeof j === 'object' && !Array.isArray(j); } catch (e) { /* not a plan */ }
        if (ok) { plans.push({ name: f.name, text: f.text }); names.add(f.name); }
      }
    });
    return {
      appends: Array.from(appends.keys()).sort().map(function (k) { return { name: k, lines: appends.get(k) }; }),
      plans: plans, entries: entries
    };
  }

  /** True for the files a backup holds: plans and logs, conflict copies included. */
  function isBackupFile(name) {
    return /^[A-Za-z0-9._~-]+$/.test(name) && (/^plan-\d{4}-\d{2}\b.*\.json$/.test(name) || /^tx-.+\.jsonl$/.test(name));
  }

  // A minimal zip, so a backup is one ordinary file any computer can open. Written uncompressed
  // (budget files are tiny); read with or without compression, since Android writes compressed ones.
  let crcTable = null;
  /** The CRC-32 checksum zip files need for each entry. */
  function crc32(bytes) {
    if (!crcTable) {
      crcTable = new Uint32Array(256);
      for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; crcTable[n] = c >>> 0; }
    }
    let c = 0xFFFFFFFF;
    for (let i = 0; i < bytes.length; i++) c = crcTable[(c ^ bytes[i]) & 0xFF] ^ (c >>> 8);
    return (c ^ 0xFFFFFFFF) >>> 0;
  }

  /** files: [{ name, text }] → Uint8Array of a zip. date sets every entry's timestamp. */
  function zipFiles(files, date) {
    const enc = new TextEncoder();
    const d = date || new Date();
    const dosTime = (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1);
    const dosDate = ((Math.max(1980, d.getFullYear()) - 1980) << 9) | ((d.getMonth() + 1) << 5) | d.getDate();
    const parts = [], central = [];
    let offset = 0;
    files.forEach(function (f) {
      const name = enc.encode(f.name), data = enc.encode(f.text), crc = crc32(data);
      const local = new DataView(new ArrayBuffer(30));
      local.setUint32(0, 0x04034b50, true); local.setUint16(4, 20, true); local.setUint16(6, 0x0800, true); local.setUint16(8, 0, true);
      local.setUint16(10, dosTime, true); local.setUint16(12, dosDate, true); local.setUint32(14, crc, true);
      local.setUint32(18, data.length, true); local.setUint32(22, data.length, true); local.setUint16(26, name.length, true); local.setUint16(28, 0, true);
      const cen = new DataView(new ArrayBuffer(46));
      cen.setUint32(0, 0x02014b50, true); cen.setUint16(4, 20, true); cen.setUint16(6, 20, true); cen.setUint16(8, 0x0800, true); cen.setUint16(10, 0, true);
      cen.setUint16(12, dosTime, true); cen.setUint16(14, dosDate, true); cen.setUint32(16, crc, true);
      cen.setUint32(20, data.length, true); cen.setUint32(24, data.length, true); cen.setUint16(28, name.length, true);
      cen.setUint32(42, offset, true);
      parts.push(new Uint8Array(local.buffer), name, data);
      central.push(new Uint8Array(cen.buffer), name);
      offset += 30 + name.length + data.length;
    });
    let cenSize = 0;
    central.forEach(function (c) { cenSize += c.length; });
    const end = new DataView(new ArrayBuffer(22));
    end.setUint32(0, 0x06054b50, true); end.setUint16(8, files.length, true); end.setUint16(10, files.length, true);
    end.setUint32(12, cenSize, true); end.setUint32(16, offset, true);
    const all = parts.concat(central, [new Uint8Array(end.buffer)]);
    const out = new Uint8Array(offset + cenSize + 22);
    let p = 0;
    all.forEach(function (a) { out.set(a, p); p += a.length; });
    return out;
  }

  const UNZIP_MAX_FILE = 32 * 1024 * 1024;

  /** Uint8Array of a zip → Promise of [{ name, text }] (files only; folders and oversized entries are skipped). */
  async function unzipFiles(bytes) {
    const v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let e = -1;
    for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 22 - 65535); i--) { if (v.getUint32(i, true) === 0x06054b50) { e = i; break; } }
    if (e < 0) throw new Error('That isn’t a zip file');
    const count = v.getUint16(e + 10, true);
    let p = v.getUint32(e + 16, true);
    const dec = new TextDecoder();
    const out = [];
    for (let k = 0; k < count; k++) {
      if (p + 46 > bytes.length || v.getUint32(p, true) !== 0x02014b50) throw new Error('The zip file is damaged');
      const method = v.getUint16(p + 10, true), csize = v.getUint32(p + 20, true), usize = v.getUint32(p + 24, true);
      const nlen = v.getUint16(p + 28, true), xlen = v.getUint16(p + 30, true), clen = v.getUint16(p + 32, true), lho = v.getUint32(p + 42, true);
      const name = dec.decode(bytes.subarray(p + 46, p + 46 + nlen));
      p += 46 + nlen + xlen + clen;
      if (name.endsWith('/') || usize > UNZIP_MAX_FILE) continue;
      if (lho + 30 > bytes.length || v.getUint32(lho, true) !== 0x04034b50) throw new Error('The zip file is damaged');
      const start = lho + 30 + v.getUint16(lho + 26, true) + v.getUint16(lho + 28, true);
      const raw = bytes.subarray(start, start + csize);
      let data;
      if (method === 0) data = raw;
      else if (method === 8) {
        if (typeof DecompressionStream === 'undefined') throw new Error('This browser can’t open compressed zip files');
        const stream = new Blob([raw]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
        data = new Uint8Array(await new Response(stream).arrayBuffer());
      } else continue;
      out.push({ name: name.split('/').pop(), text: dec.decode(data) });
    }
    return out;
  }

  // ───────────────────────── year view ─────────────────────────
  const MONTH_SHORT = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  const TREND_RECENT_MONTHS = 3;

  /** Wraps a loader so many month views in a row read and parse each file once. */
  function memoLoader(loader) {
    const plans = new Map(), events = new Map();
    let planMonths = null;
    return {
      plan(m) { if (!plans.has(m)) plans.set(m, loader.plan(m)); return plans.get(m); },
      events(m) { if (!events.has(m)) events.set(m, loader.events(m)); return events.get(m); },
      planMonths() { if (!planMonths) planMonths = loader.planMonths() || []; return planMonths; }
    };
  }

  /**
   * A calendar year at a glance. Each month up to today is worked out exactly like the month view
   * (rollover, carried-forward plans, uncategorized spending), so the numbers always agree with it.
   * "Complete" months are finished months that have a plan or spending; averages and trends use
   * only those, so a half-finished month never drags them down.
   */
  function computeYearView(year, loader, now) {
    const L = memoLoader(loader);
    const curMonth = localMonth(now);
    const months = [];
    const cats = new Map();
    const people = new Map();
    const tracked = new Array(12).fill(false);
    let sharedBills = 0;

    function catEntry(id) {
      if (!cats.has(id)) cats.set(id, { id: id, name: '', color: '', icon: 'tag', fixed: false, monthly: new Array(12).fill(null), total: 0, budget: 0 });
      return cats.get(id);
    }

    for (let i = 0; i < 12; i++) {
      const m = String(year) + '-' + pad(i + 1, 2);
      if (m > curMonth) {
        months.push({ month: m, short: MONTH_SHORT[i], state: 'future', hasData: false, hasPlan: false, spent: 0, budget: 0, income: 0, extraIncome: 0 });
        continue;
      }
      const v = computeMonthView(m, L, now);
      // Averages and trends are about spending, so a month with nothing but extra income isn't "tracked".
      tracked[i] = !!v.plan || v.transactions.length > 0;
      const hasData = tracked[i] || v.income.length > 0;
      months.push({
        month: m, short: MONTH_SHORT[i], state: m === curMonth ? 'current' : 'past', hasData: hasData, hasPlan: !!v.plan,
        spent: v.totals.spent, budget: v.plan ? v.totals.effective : 0, income: v.totals.income, extraIncome: v.totals.extraIncome
      });
      v.categories.forEach(function (c) {
        const e = catEntry(c.id);
        e.name = c.name; e.color = c.color; e.icon = c.icon; e.fixed = !!c.fixed_recurring;
        e.monthly[i] = c.spent; e.total += c.spent; e.budget += c.effective;
      });
      if (v.uncategorizedSpent !== 0) {
        const e = catEntry(UNCATEGORIZED_ID);
        e.name = 'Uncategorized'; e.color = UNCATEGORIZED_COLOR; e.icon = 'tag';
        e.monthly[i] = v.uncategorizedSpent; e.total += v.uncategorizedSpent;
      }
      v.byPerson.forEach(function (p) {
        if (!people.has(p.name)) people.set(p.name, { name: p.name, spent: 0, count: 0 });
        const e = people.get(p.name);
        e.spent += p.spent; e.count += p.count;
      });
      sharedBills += v.sharedBills;
    }

    const complete = [];
    months.forEach(function (mo, i) { if (mo.state === 'past' && tracked[i]) complete.push(i); });
    const n = complete.length;
    const recentN = Math.min(TREND_RECENT_MONTHS, Math.floor(n / 2));
    const earlier = complete.slice(0, n - recentN), recent = complete.slice(n - recentN);

    function cmpStr(a, b) { return a < b ? -1 : (a > b ? 1 : 0); }
    const categories = Array.from(cats.values()).map(function (c) {
      months.forEach(function (mo, i) { if (mo.hasData && mo.state !== 'future' && c.monthly[i] === null) c.monthly[i] = 0; });
      let completeSum = 0, recentSum = 0, earlierSum = 0;
      complete.forEach(function (i) { completeSum += c.monthly[i]; });
      recent.forEach(function (i) { recentSum += c.monthly[i]; });
      earlier.forEach(function (i) { earlierSum += c.monthly[i]; });
      const avg = n > 0 ? Math.round(completeSum / n) : null;
      let trendPct = null;
      if (recentN > 0 && earlierSum > 0) {
        const r = recentSum / recentN, e = earlierSum / earlier.length;
        trendPct = Math.round((r - e) * 100 / e);
      }
      return {
        id: c.id, name: c.name, color: c.color, icon: c.icon, fixed: c.fixed, monthly: c.monthly,
        total: c.total, budget: c.budget, avg: avg,
        recentAvg: recentN > 0 ? Math.round(recentSum / recentN) : null,
        earlierAvg: recentN > 0 ? Math.round(earlierSum / earlier.length) : null, trendPct: trendPct
      };
    }).filter(function (c) { return c.total !== 0 || c.budget !== 0; })
      .sort(function (a, b) { return b.total - a.total || cmpStr(a.id, b.id); });

    let spent = 0, budget = 0, income = 0, extraIncome = 0, completeSpent = 0;
    months.forEach(function (mo) { spent += mo.spent; budget += mo.budget; income += mo.income; extraIncome += mo.extraIncome; });
    complete.forEach(function (i) { completeSpent += months[i].spent; });

    return {
      year: Number(year),
      isCurrentYear: String(year) === curMonth.slice(0, 4),
      months: months,
      totals: { spent: spent, budget: budget, income: income, extraIncome: extraIncome, saved: income + extraIncome - spent },
      completeMonths: n,
      avgMonthly: n > 0 ? Math.round(completeSpent / n) : null,
      trendRecentMonths: recentN,
      trendEarlierMonths: earlier.length,
      categories: categories,
      people: Array.from(people.values()).sort(function (a, b) { return b.spent - a.spent || cmpStr(a.name, b.name); }),
      sharedBills: sharedBills
    };
  }

  /** Every entry of the given months, spending and extra income together (month views, so categories and people are resolved), oldest first. */
  function transactionsForMonths(monthList, loader, now) {
    const L = memoLoader(loader);
    const out = [];
    monthList.forEach(function (m) { const v = computeMonthView(m, L, now); v.transactions.concat(v.income).forEach(function (t) { out.push(t); }); });
    return out.sort(function (a, b) {
      return a.date < b.date ? -1 : (a.date > b.date ? 1 : (tsMillis(a.ts) - tsMillis(b.ts)) || (a.id < b.id ? -1 : (a.id > b.id ? 1 : 0)));
    });
  }

  // ───────────────────────── CSV export ─────────────────────────
  // Opens cleanly in Excel, Google Sheets, Numbers and LibreOffice: UTF-8 with a byte-order mark,
  // CRLF line endings, amounts as plain numbers so they add up. Text that a spreadsheet would treat
  // as a formula (starting with = + - @) gets a leading apostrophe.
  const CSV_BOM = '\uFEFF';
  /** A text cell for a CSV file: quoted when needed, and with a leading apostrophe if a spreadsheet would treat it as a formula. */
  function csvText(v) {
    let s = v === null || v === undefined ? '' : String(v);
    if (/^[=+\-@\t\r]/.test(s)) s = "'" + s;
    if (/[",\r\n]/.test(s)) s = '"' + s.replace(/"/g, '""') + '"';
    return s;
  }
  /** Cents → a plain decimal like "84.50" for a CSV cell, so spreadsheets can add it up. Empty for null. */
  function csvAmount(cents) {
    if (cents === null || cents === undefined) return '';
    const neg = cents < 0; const a = Math.abs(cents);
    return (neg ? '-' : '') + Math.floor(a / 100) + '.' + pad(a % 100, 2);
  }
  /** Rows → CSV text: UTF-8 byte-order mark first, commas between cells, CRLF line endings. */
  function csvJoin(rows) { return CSV_BOM + rows.map(function (r) { return r.join(','); }).join('\r\n') + '\r\n'; }

  /** The transactions export: one row per entry. Extra income has its own last column, so adding up Amount still gives what was spent. */
  function transactionsCsv(txs) {
    const rows = [['Date', 'Category', 'Amount', 'Note', 'Person', 'Logged by', 'ID', 'Income']];
    txs.forEach(function (t) {
      rows.push([t.date, csvText(t.catName), t.income ? '' : csvAmount(t.amountCents), csvText(t.note), csvText(t.author), csvText(t.loggedBy || ''), csvText(t.id), t.income ? csvAmount(t.amountCents) : '']);
    });
    return csvJoin(rows);
  }

  /** The year summary export: one row per category, one column per month, then totals. */
  function yearCsv(y) {
    const head = ['Category'].concat(MONTH_SHORT.map(function (s) { return s + ' ' + y.year; }), ['Total', 'Monthly average', 'Budget']);
    const rows = [head];
    y.categories.forEach(function (c) {
      rows.push([csvText(c.name)].concat(c.monthly.map(csvAmount), [csvAmount(c.total), csvAmount(c.avg), csvAmount(c.budget)]));
    });
    function monthRow(label, key, total, avg) {
      return [label].concat(y.months.map(function (mo) { return mo.state === 'future' || !mo.hasData ? '' : csvAmount(mo[key]); }), [csvAmount(total), csvAmount(avg), '']);
    }
    rows.push(monthRow('Total spent', 'spent', y.totals.spent, y.avgMonthly));
    rows.push(monthRow('Budget', 'budget', y.totals.budget, null));
    rows.push(monthRow('Income', 'income', y.totals.income, null));
    rows.push(monthRow('Extra income', 'extraIncome', y.totals.extraIncome, null));
    return csvJoin(rows);
  }

  return {
    TX_FILE_RE: TX_FILE_RE, PLAN_FILE_RE: PLAN_FILE_RE, PALETTE: PALETTE,
    ICON_KEYS: ICON_KEYS, guessIcon: guessIcon, resolveIcon: resolveIcon,
    UNCATEGORIZED_ID: UNCATEGORIZED_ID, UNCATEGORIZED_COLOR: UNCATEGORIZED_COLOR,
    INCOME_ID: INCOME_ID, INCOME_COLOR: INCOME_COLOR, INCOME_ICON: INCOME_ICON,
    monthEntries: monthEntries,
    UNALLOCATED_COLOR: UNALLOCATED_COLOR, OVER_COLOR: OVER_COLOR, PACE_TOLERANCE: PACE_TOLERANCE,
    INHERIT_LOOKBACK_MONTHS: INHERIT_LOOKBACK_MONTHS, FORECAST_RAMP_DAYS: FORECAST_RAMP_DAYS, inheritPlan: inheritPlan, missingCategories: missingCategories,
    isConflictFile: isConflictFile, parseTxFileName: parseTxFileName, parsePlanFileName: parsePlanFileName,
    planFileName: planFileName, txFileName: txFileName, sanitizeDeviceId: sanitizeDeviceId,
    isValidMonth: isValidMonth, isValidDate: isValidDate, daysInMonth: daysInMonth,
    shiftMonth: shiftMonth, prevMonth: prevMonth, nextMonth: nextMonth, monthOfDate: monthOfDate,
    localDateISO: localDateISO, localMonth: localMonth, nowTs: nowTs, tsMillis: tsMillis,
    monthLabel: monthLabel, monthElapsed: monthElapsed,
    toCents: toCents, centsToNumber: centsToNumber, centsToJson: centsToJson, formatMoney: formatMoney,
    evalExpression: evalExpression,
    normalizePlan: normalizePlan, serializePlan: serializePlan, newCategoryId: newCategoryId,
    starterCategories: starterCategories, newPlan: newPlan,
    uuidv4: uuidv4, parseJsonl: parseJsonl, mergeEvents: mergeEvents,
    makeAddEvent: makeAddEvent, makeIncomeEvent: makeIncomeEvent, makeEditEvent: makeEditEvent, makeDeleteEvent: makeDeleteEvent,
    serializeEvent: serializeEvent, nextFixedStampId: nextFixedStampId, computeMonthView: computeMonthView,
    summarizeDevices: summarizeDevices, moveLines: moveLines, undoEvents: undoEvents,
    planRestore: planRestore, isBackupFile: isBackupFile, zipFiles: zipFiles, unzipFiles: unzipFiles, crc32: crc32,
    MONTH_SHORT: MONTH_SHORT, computeYearView: computeYearView, transactionsForMonths: transactionsForMonths,
    transactionsCsv: transactionsCsv, yearCsv: yearCsv, csvText: csvText, csvAmount: csvAmount
  };
});
