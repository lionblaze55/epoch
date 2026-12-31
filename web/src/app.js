'use strict';
/*
 * Epoch's browser page: every screen, in plain JavaScript with no framework.
 *
 * How it fits together:
 *   - core.js (C) does all the budget thinking; store.js (api) does all the reading and writing.
 *     This file only draws things and reacts to clicks.
 *   - `state` (just below) holds everything the page currently knows. state.snap is the month as last
 *     read from the folder (see computeMonthView in core.js); state.draft is the Plan screen's copy being
 *     edited.
 *   - Screens are rebuilt from state rather than patched: change state, then call the render function.
 *     The exception is the Plan screen, which keeps its rows (state.rowEls) so typing isn't interrupted.
 *   - Elements are made with h('tag', {attrs}, children...). Icons come from ic(name). There are no
 *     templates and no build step; index.html holds the fixed shell (sidebar, dialogs, Quick add).
 *   - After anything is saved, reload() reads the month again and redraws, so the screen always shows
 *     what is really in the folder.
 *
 * Contents, in order (search for the "// ─────" banners):
 *   state, small helpers     formatting, plural(), money()
 *   DOM helpers              h(), s(), ic(), chip(), avatar(), paceBar(), toast() and Undo
 *   donut                    the SVG donut chart
 *   loading & navigation     reload(), applySnapshot(), setMonth(), setView()
 *   chrome                   the frame around the views, and the warning banners
 *   INSIGHTS                 the Month view and its cards
 *   INSIGHTS: YEAR           the Year view and its cards
 *   CSV export               downloadCsv()
 *   ACTIVITY                 the transaction list, search and filters
 *   PLAN                     the plan editor: rows, sliders, autosave, fixed bills
 *   dialogs                  edit, delete confirmation, icon and colour picker, confirmBox()
 *   SETTINGS                 the settings rows
 *   backup & restore, devices
 *   QUICK ADD                the keypad panel and keyboard shortcuts
 *   gate                     setup / reconnect / unsupported-browser screens, and init()
 *
 * The Android app has the same screens in ui/*.kt. Wording and behaviour should match; see
 * docs/wiki/Code-Tour.md for which file is which, and Changing-and-Extending.md for recipes.
 */
(function () {
  const C = window.BudgetCore;
  const api = window.EpochStore;
  const IC = window.EpochIcons;
  const OPS = '+−×÷';
  const VIEW_TITLES = { insights: 'Insights', plan: 'Plan', activity: 'Activity', settings: 'Settings' };
  const AVATAR_COLORS = ['#7C8CFF', '#EF5DA8', '#34C38F', '#F5A524', '#22B8CF', '#9B7BF4', '#FF8A4C', '#2EC4B6'];

  const state = {
    config: null,
    month: C.localMonth(),
    view: 'insights',
    snap: null,
    draft: null,
    draftVersion: 0,
    savedVersion: 0,
    saveTimer: null,
    savePromise: null,
    planBuilt: false,
    rowEls: new Map(),
    privacy: false,
    chartMode: 'side',
    jot: { expr: '', catId: null, note: '', date: C.localDateISO(), saving: false, showBills: false, income: false },
    actingAs: '', // who new spending is logged for, switched from the avatar on Quick add ('' = you)
    whoMenu: false,
    catSort: (function () { try { return localStorage.getItem('epoch.catSort') || 'plan'; } catch (e) { return 'plan'; } })(),
    person: '', // Insights: '' shows the whole household, a name shows that person
    insightMode: (function () { try { return localStorage.getItem('epoch.insightMode') === 'year' ? 'year' : 'month'; } catch (e) { return 'month'; } })(),
    year: null, // Insights in Year mode: null follows the month you're looking at
    yearData: { year: null, snap: null, view: null, loading: false, error: null },
    yearSort: 'total',
    filters: { cat: '', author: '', q: '' },
    setupDir: null,
    editing: null,
    editCat: null,
    today: C.localDateISO()
  };

  // ───────────────────────── DOM helpers ─────────────────────────
  const $ = (sel) => document.querySelector(sel);
  /** Builds an HTML element: h('div', { class: 'card', onclick: fn }, child, 'text', [more]). Attributes starting with "on" are event handlers; `style` takes an object; null children are skipped. Nearly all of the page is built with this. */
  function h(tag, attrs) {
    const el = document.createElement(tag);
    if (attrs) {
      for (const k of Object.keys(attrs)) {
        const v = attrs[k];
        if (v === null || v === undefined || v === false) continue;
        if (k === 'class') el.className = v;
        else if (k === 'text') el.textContent = v;
        else if (k === 'style') {
          for (const sk of Object.keys(v)) { if (sk.startsWith('--')) el.style.setProperty(sk, v[sk]); else el.style[sk] = v[sk]; }
        } else if (k === 'value' || k === 'checked' || k === 'disabled' || k === 'selected') el[k] = v;
        else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
        else el.setAttribute(k, v === true ? '' : String(v));
      }
    }
    for (let i = 2; i < arguments.length; i++) append(el, arguments[i]);
    return el;
  }
  /** Adds a child to an element; accepts a node, a string, or a (nested) array of them, and ignores null. */
  function append(el, kid) {
    if (kid === null || kid === undefined || kid === false) return;
    if (Array.isArray(kid)) { kid.forEach((k) => append(el, k)); return; }
    el.append(kid instanceof Node ? kid : document.createTextNode(String(kid)));
  }
  const SVGNS = 'http://www.w3.org/2000/svg';
  /** Builds an SVG element, the same way h() builds HTML ones. */
  function s(tag, attrs, text) {
    const el = document.createElementNS(SVGNS, tag);
    if (attrs) for (const k of Object.keys(attrs)) {
      const v = attrs[k];
      if (v === null || v === undefined) continue;
      if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
      else el.setAttribute(k, String(v));
    }
    if (text !== undefined) el.textContent = text;
    return el;
  }
  const ic = (name, size, cls) => IC.icon(name, size || 18, cls);
  const fmt = (c) => C.formatMoney(c);
  const fmtShort = (c) => { const v = Math.abs(c) / 100; const sgn = c < 0 ? '-' : ''; return v >= 10000 ? sgn + '$' + (v / 1000).toFixed(1) + 'k' : sgn + '$' + Math.round(v).toLocaleString('en-US'); };
  const money = (c, cls) => h('span', { class: 'money num' + (cls ? ' ' + cls : '') }, fmt(c));
  /** Extra income reads as money coming in: green, with a plus. */
  const moneyIn = (c, cls) => money(c, 'income' + (cls ? ' ' + cls : '')); // the "+" comes from styles.css (.money.income)
  const centsToField = (c) => (c / 100).toFixed(2);
  /** Text typed into a money box ("1,250.5") → cents, or null if it isn't an amount. */
  function parseMoneyField(str) {
    const v = C.evalExpression(String(str || '').replace(/\$/g, ''));
    return v === null ? null : C.toCents(v);
  }
  const clone = (o) => JSON.parse(JSON.stringify(o));
  const pctText = (p) => (Math.round(p * 10) / 10).toFixed(1).replace(/\.0$/, '');
  const plural = (n, w) => n + ' ' + (n === 1 ? w : /[^aeiou]y$/.test(w) ? w.slice(0, -1) + 'ies' : w + 's');

  /** The rounded square with a category's icon, tinted with its colour. */
  function chip(icon, color, size) {
    const cls = 'chip-ic' + (size === 'sm' ? ' sm' : size === 'lg' ? ' lg' : '');
    return h('span', { class: cls, style: { '--c': color } }, ic(icon, size === 'sm' ? 15 : size === 'lg' ? 22 : 18));
  }
  /** A stable colour for a person, picked from their name. */
  function avatarColor(name) {
    let x = 0; for (let i = 0; i < name.length; i++) x = (x * 31 + name.charCodeAt(i)) >>> 0;
    return AVATAR_COLORS[x % AVATAR_COLORS.length];
  }
  /** The round badge with a person's initial. */
  function avatar(name, small) {
    const n = (name || '?').trim();
    return h('span', { class: 'avatar' + (small ? ' sm' : ''), style: { background: avatarColor(n) }, title: n }, n.charAt(0).toUpperCase());
  }
  /** Everyone you can log for: you first, then people seen in the logs, then names added on this device. */
  function peopleList() {
    const out = [];
    const add = (n) => { if (n && out.indexOf(n) === -1) out.push(n); };
    add(state.config.author);
    (state.snap ? state.snap.people : []).forEach(add);
    api.getPeople().forEach(add);
    return out;
  }

  /** A row of person chips. onPick(name); extra nodes (like an add button) go after the chips. */
  function personChips(names, selected, onPick, extra) {
    return h('div', { class: 'people wrap' },
      names.map((n) => h('button', { type: 'button', class: 'person' + (n === selected ? ' active' : ''), onclick: () => onPick(n) },
        avatar(n, true), n === state.config.author ? n + ' (you)' : n)), extra || null);
  }

  /** The small "On track" / "Ahead of pace" / "Over" label for a category. */
  function statusPill(c) {
    if (c.status === 'over') return h('span', { class: 'pill over' }, ic('alert', 12), 'Over');
    if (c.status === 'ahead') return h('span', { class: 'pill ahead' }, ic('trending', 12), 'Ahead of pace');
    if (c.fixed_recurring && c.fixedStamped) return h('span', { class: 'pill neutral' }, ic('check', 12), 'Paid');
    return h('span', { class: 'pill ok' }, ic('checkCircle', 12), 'On track');
  }
  /** A progress bar: `frac` is how full it is; `elapsed` (0 to 1, or null) draws the thin line showing how much of the month has passed. */
  function paceBar(frac, elapsed, status, color, thick) {
    return h('div', { class: 'bar' + (thick ? ' thick' : '') },
      h('div', { class: 'bar-fill ' + (status || ''), style: { width: Math.min(100, Math.max(0, frac * 100)) + '%', background: color || 'var(--accent)' } }),
      elapsed !== null ? h('div', { class: 'bar-pace', style: { left: 'calc(' + (elapsed * 100) + '% - 1px)' }, title: Math.round(elapsed * 100) + '% of the month has passed' }) : null);
  }
  /** Epoch logo mark: a ring of three arcs with even gaps (same geometry as docs/favicon.svg). */
  function logoMark(size) {
    const svg = s('svg', { width: size, height: size, viewBox: '0 0 32 32', 'aria-hidden': 'true' });
    svg.append(s('circle', { cx: 16, cy: 16, r: 10.5, fill: 'none', stroke: '#232937', 'stroke-width': 7 }));
    [['M18.70 5.85A10.5 10.5 0 0 1 26.46 16.92', '#7C8CFF'], ['M22.63 24.14A10.5 10.5 0 0 1 10.43 24.90', '#34D399'], ['M5.73 18.20A10.5 10.5 0 0 1 10.60 6.99', '#F5A524']].forEach(([d, c]) =>
      svg.append(s('path', { d, fill: 'none', stroke: c, 'stroke-width': 7, 'stroke-linecap': 'round' })));
    return svg;
  }
  /** Fills in the icons and logo for markup written directly in index.html (elements with data-ic or class logo-slot). */
  function hydrateStatic(root) {
    root.querySelectorAll('[data-ic]').forEach((el) => { if (!el.firstChild || el.dataset.icDone !== '1') { el.replaceChildren(ic(el.dataset.ic, 18)); el.dataset.icDone = '1'; } });
    root.querySelectorAll('.logo-slot').forEach((el) => { if (!el.firstChild) el.append(logoMark(Number(el.dataset.size) || 30)); });
  }

  let toastTimer = null;
  /** undo: what a write returned as `undo`; adds an Undo button and keeps the toast up longer. */
  function toast(msg, isErr, icon, undo) {
    const t = $('#toast');
    t.replaceChildren(ic(icon || (isErr ? 'alert' : 'checkCircle'), 18), h('span', null, msg));
    if (undo) t.append(h('button', { class: 'toast-undo', id: 'toastUndo', onclick: () => runUndo(undo) }, ic('undo', 14), 'Undo'));
    t.className = 'toast' + (isErr ? ' err' : '');
    t.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.hidden = true; }, undo ? UNDO_MS : (isErr ? 4200 : 2200));
  }

  const UNDO_MS = 7000;
  /** Takes back the last change (the Undo button on a toast or on the Quick add confirmation). */
  async function runUndo(action) {
    $('#toast').hidden = true;
    jotFlash('');
    try {
      await api.undo(action);
      toast('Undone', false, 'undo');
      await reload();
    } catch (e) { toast(e.message, true); }
  }

  // ───────────────────────── donut chart ─────────────────────────
  function donut(size, rings, center, onHover, onClick) {
    const cx = size / 2;
    const svgEl = s('svg', { width: size, height: size, viewBox: '0 0 ' + size + ' ' + size, role: 'img' });
    rings.forEach((ring) => {
      const r = ring.radius;
      const circ = 2 * Math.PI * r;
      if (ring.track !== false) svgEl.append(s('circle', { cx, cy: cx, r, fill: 'none', stroke: '#1E2330', 'stroke-width': ring.thickness }));
      const segs = ring.segments.filter((g) => g.value > 0);
      const total = ring.total || segs.reduce((a, g) => a + g.value, 0);
      if (total <= 0) return;
      let offset = 0;
      segs.forEach((g) => {
        const len = (g.value / total) * circ;
        const gap = segs.length > 1 && g.color !== 'transparent' ? Math.min(2.2, len * 0.3) : 0;
        if (g.color !== 'transparent') {
          const c = s('circle', {
            cx, cy: cx, r, fill: 'none', stroke: g.color, 'stroke-width': ring.thickness,
            'stroke-dasharray': Math.max(0.01, len - gap) + ' ' + circ, 'stroke-dashoffset': -offset,
            transform: 'rotate(-90 ' + cx + ' ' + cx + ')', class: 'donut-seg', 'data-id': g.id || '',
            onmouseenter: () => onHover && onHover(g.id), onmouseleave: () => onHover && onHover(null),
            onclick: () => onClick && onClick(g.id)
          });
          const pct = Math.round((g.value / total) * 1000) / 10;
          c.append(s('title', null, g.label + (state.privacy ? '' : ': ' + fmt(g.value)) + ' (' + pct + '%)'));
          svgEl.append(c);
        }
        offset += len;
      });
    });
    if (center) {
      svgEl.append(s('text', { x: cx, y: cx + 1, 'text-anchor': 'middle', class: 'donut-big' + (center[2] ? ' over' : '') + (center[3] ? ' money' : '') }, center[0]));
      svgEl.append(s('text', { x: cx, y: cx + 19, 'text-anchor': 'middle', class: 'donut-small' }, center[1]));
    }
    return h('div', { class: 'donut-wrap' }, svgEl);
  }

  /** A plan as donut segments: one per category plus "Unallocated" if income isn't all assigned. */
  function planSegments(plan) {
    const alloc = plan.categories.reduce((a, c) => a + c.allocatedCents, 0);
    const segs = plan.categories.map((c) => ({ id: c.id, label: c.name, value: c.allocatedCents, color: c.color }));
    const unalloc = plan.incomeCents - alloc;
    if (unalloc > 0) segs.push({ id: '__unallocated__', label: 'Unallocated', value: unalloc, color: C.UNALLOCATED_COLOR });
    return { segs, alloc, unalloc, total: Math.max(plan.incomeCents, alloc) };
  }

  // ───────────────────────── loading ─────────────────────────
  const isDirty = () => state.draftVersion !== state.savedVersion;
  const planKey = (p) => (p ? JSON.stringify({ m: p.month, i: p.incomeCents, c: p.categories }) : null);

  /** Reads the month from the folder again and redraws. Called after every save, when the store reports a change, and when the tab becomes visible. */
  async function reload() {
    if (!state.config) return;
    try {
      applySnapshot(await api.loadView(state.month));
    } catch (e) {
      renderBanners(e.message);
    }
  }

  /** Takes a freshly loaded month and updates the screen. It leaves the Plan screen's unsaved edits alone, so a sync arriving while you type doesn't wipe them. */
  function applySnapshot(snap) {
    if (snap.month !== state.month) return;
    state.snap = snap;
    let rebuild = !state.planBuilt;
    if (!isDirty() && planKey(snap.plan) !== planKey(state.draft)) {
      state.draft = snap.plan ? clone(snap.plan) : null;
      rebuild = true;
    }
    renderChrome();
    renderBanners();
    if (state.view === 'plan') { if (rebuild) renderPlan(); else updatePlanFromSnap(); }
    else renderView();
    renderJotCats();
    const dot = $('#syncDot');
    if (dot) { dot.classList.add('pulse'); setTimeout(() => dot.classList.remove('pulse'), 700); }
  }

  /** Switches to another month (saving any unsaved plan edits first). */
  async function setMonth(m) {
    await flushSave();
    state.month = m;
    state.draft = null;
    state.planBuilt = false;
    state.draftVersion = state.savedVersion = 0;
    state.snap = null;
    await reload();
  }

  /** Switches between Insights, Plan, Activity and Settings (saving any unsaved plan edits first). */
  async function setView(v) {
    if (state.view === 'plan' && v !== 'plan') await flushSave();
    // "See all" on the extra income card is a one-off look: next time Activity shows everything again.
    if (state.view === 'activity' && v !== 'activity' && state.filters.cat === C.INCOME_ID) state.filters.cat = '';
    state.view = v;
    document.querySelectorAll('.nav-item').forEach((t) => t.classList.toggle('active', t.dataset.view === v));
    Object.keys(VIEW_TITLES).forEach((n) => { $('#view-' + n).hidden = n !== v; });
    $('#viewTitle').textContent = VIEW_TITLES[v];
    $('.main').scrollTop = 0;
    renderView();
  }

  /** Draws the current view. */
  function renderView() {
    if (state.view === 'plan') renderPlan();
    else if (state.view === 'insights') renderInsights();
    else if (state.view === 'activity') renderActivity();
    else renderSettings();
  }

  // ───────────────────────── chrome ─────────────────────────
  function monthSub(snap) {
    if (!snap) return '';
    if (snap.isCurrentMonth) {
      const left = C.daysInMonth(snap.month) - Number(snap.today.slice(8, 10)) + 1;
      return plural(left, 'day') + ' left';
    }
    return snap.month < C.localMonth() ? 'Closed month' : 'Upcoming';
  }

  /** Draws everything around the views: the month label, the avatar and who-menu, the sidebar and the privacy eye. */
  function renderChrome() {
    $('#monthLabel').textContent = C.monthLabel(state.month);
    $('#monthSub').textContent = monthSub(state.snap);
    $('#thisMonth').hidden = state.month === C.localMonth();
    const cfg = state.config;
    $('#authorAvatar').replaceWith(Object.assign(avatar(cfg.author), { id: 'authorAvatar' }));
    $('#authorName').textContent = cfg.author;
    $('#deviceName').textContent = cfg.deviceId;
    const pb = $('#privacyBtn');
    pb.replaceChildren(ic(state.privacy ? 'eyeOff' : 'eye', 18));
    pb.classList.toggle('on', state.privacy);
    pb.title = state.privacy ? 'Show amounts' : 'Hide amounts (for public places)';
    document.body.classList.toggle('privacy', state.privacy);
    const snap = state.snap;
    const entries = snap ? snap.transactions.length + snap.income.length : 0;
    $('#activityCount').textContent = entries ? String(entries) : '';
    const sl = $('#syncStatus');
    sl.replaceChildren(h('span', { class: 'sync-dot', id: 'syncDot' }),
      h('span', null, 'Synced ' + new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }) +
        (snap ? ' · ' + plural(snap.files.length, 'log') : '')));
    sl.title = 'Folder: ' + cfg.folderName + '. Checks for Syncthing changes every few seconds.';
  }

  /** Draws the warning banners at the top: conflict copies, unreadable lines, a corrupt plan, lost folder access. */
  function renderBanners(extraError) {
    const b = $('#banners');
    b.replaceChildren();
    const snap = state.snap;
    if (extraError) b.append(h('div', { class: 'banner error' }, ic('alert', 16), extraError));
    if (!snap) return;
    if (snap.planError) b.append(h('div', { class: 'banner warn' }, ic('hourglass', 16), snap.planError + '. Waiting for Syncthing to finish…'));
    if (snap.conflictFiles && snap.conflictFiles.length) {
      b.append(h('div', { class: 'banner warn' }, ic('files', 16),
        'Syncthing conflict ' + (snap.conflictFiles.length === 1 ? 'copy' : 'copies') + ' ignored: ',
        snap.conflictFiles.slice(0, 2).map((n) => h('code', null, n)),
        snap.conflictFiles.length > 2 ? ' +' + (snap.conflictFiles.length - 2) + ' more' : '',
        h('span', { class: 'muted small' }, 'Compare in your file manager, then delete the copy.')));
    }
    if (snap.warnings.malformedLines > 0) {
      b.append(h('div', { class: 'banner warn' }, ic('alert', 16), 'Skipped ' + plural(snap.warnings.malformedLines, 'unreadable log line') + ' this month.'));
    }
  }

  // ───────────────────────── INSIGHTS ─────────────────────────
  function renderInsights() {
    const root = $('#view-insights');
    root.replaceChildren();
    const snap = state.snap;
    if (!snap) return;
    root.append(insightModeBar());
    if (state.insightMode === 'year') { renderYear(root); return; }
    if (!snap.plan && !snap.transactions.length && !snap.income.length) {
      root.append(emptyState('pie', 'Nothing to compare for ' + snap.monthLabel,
        'Plan how this month’s income should be split, then add spending as it happens. Insights shows how close you’re tracking.',
        [h('button', { class: 'btn primary', onclick: () => setView('plan') }, ic('pie', 16), 'Plan ' + snap.monthLabel)]));
      return;
    }
    const persons = snap.byPerson.filter((p) => p.name);
    const names = persons.map((p) => p.name);
    snap.income.forEach((t) => { if (t.author && names.indexOf(t.author) === -1) names.push(t.author); });
    if (names.length >= 2 || state.person) {
      if (state.person && names.indexOf(state.person) === -1) names.push(state.person);
      root.append(h('div', { class: 'people wrap', id: 'insightPeople' },
        h('button', { class: 'person' + (!state.person ? ' active' : ''), style: { paddingLeft: '11px' }, onclick: () => { state.person = ''; renderInsights(); } }, ic('users', 14), 'Everyone'),
        names.map((n) => h('button', { class: 'person' + (state.person === n ? ' active' : ''), onclick: () => { state.person = state.person === n ? '' : n; renderInsights(); } }, avatar(n, true), n))));
    }
    if (state.person) { personView(root, snap, state.person); return; }

    root.append(heroCard(snap));
    if (snap.income.length) root.append(incomeCard(snap, ''));
    root.append(h('div', { class: 'grid-2 split' }, chartsCard(snap), attentionCard(snap)));
    if (persons.length >= 2) root.append(peopleCard(snap, persons));

    root.append(h('div', { class: 'grid-2 split' }, dailyCard(snap), biggestCard(snap)));

    const list = snap.categories.slice();
    if (snap.uncategorizedSpent !== 0) {
      list.push({ id: C.UNCATEGORIZED_ID, name: 'Uncategorized', color: C.UNCATEGORIZED_COLOR, icon: 'tag', uncategorized: true,
        spent: snap.uncategorizedSpent, effective: 0, remaining: -snap.uncategorizedSpent, carry: 0, status: 'over', projected: snap.uncategorizedSpent, prevSpent: 0 });
    }
    const sorter = CAT_SORTS[state.catSort] || CAT_SORTS.plan;
    if (sorter.cmp) list.sort(sorter.cmp); // Array.sort is stable, so ties keep plan order
    const sortSelect = h('select', { class: 'input select small', id: 'catSort', title: 'Sort categories',
      onchange: (e) => { state.catSort = e.target.value; try { localStorage.setItem('epoch.catSort', state.catSort); } catch (err) { /* private mode */ } renderInsights(); } },
      Object.keys(CAT_SORTS).map((k) => h('option', Object.assign({ value: k }, k === state.catSort ? { selected: 'selected' } : {}), CAT_SORTS[k].label)));
    root.append(h('div', null,
      h('div', { class: 'card-head' }, h('h3', null, ic('target', 16), 'Categories'), h('span', { class: 'spacer' }),
        h('label', { class: 'sort-label' }, ic('sliders', 14), 'Sort', sortSelect)),
      list.length ? h('div', { class: 'grid-3' }, list.map((c) => categoryCard(c, snap))) : h('p', { class: 'muted' }, 'No categories in this month’s plan.')));
  }

  const usedFrac = (c) => (c.effective > 0 ? c.spent / c.effective : (c.spent > 0 ? 9 : 0));
  const STATUS_RANK = { over: 0, ahead: 1, ok: 2 };
  /** Ways to order the category cards on Insights. */
  const CAT_SORTS = {
    plan: { label: 'Plan order', cmp: null },
    attention: { label: 'Needs attention first', cmp: (a, b) => STATUS_RANK[a.status] - STATUS_RANK[b.status] || usedFrac(b) - usedFrac(a) },
    spent: { label: 'Most spent', cmp: (a, b) => b.spent - a.spent },
    used: { label: 'Most of budget used', cmp: (a, b) => usedFrac(b) - usedFrac(a) },
    left: { label: 'Least left', cmp: (a, b) => a.remaining - b.remaining },
    change: { label: 'Biggest change from last month', cmp: (a, b) => Math.abs(b.spent - b.prevSpent) - Math.abs(a.spent - a.prevSpent) },
    name: { label: 'Name', cmp: (a, b) => a.name.localeCompare(b.name) }
  };

  /** Everyday spending per day of the month (one-tap fixed bills left out so they don't flatten the rest). */
  function dailyCard(snap) {
    const days = C.daysInMonth(snap.month);
    const perDay = new Array(days).fill(0);
    snap.transactions.forEach((t) => { if (t.id.indexOf('fixed-') !== 0) perDay[Number(t.date.slice(8, 10)) - 1] += t.amountCents; });
    const today = snap.isCurrentMonth ? Number(snap.today.slice(8, 10)) : (snap.elapsed >= 1 ? days : 0);
    const max = Math.max(1, Math.max.apply(null, perDay));
    const W = 560, H = 150, gap = 3, bw = (W - gap * (days - 1)) / days;
    const svg = s('svg', { viewBox: '0 0 ' + W + ' ' + (H + 18), class: 'daily', role: 'img', 'aria-label': 'Spending by day' });
    perDay.forEach((v, i) => {
      const day = i + 1;
      const bh = v > 0 ? Math.max(3, Math.round(v / max * H)) : 2;
      const date = snap.month + '-' + String(day).padStart(2, '0');
      const rect = s('rect', { x: i * (bw + gap), y: H - bh, width: bw, height: bh, rx: Math.min(3, bw / 2),
        class: day === today ? 'today' : (day > today ? 'future' : (v > 0 ? 'on' : 'zero')) });
      const tip = s('title'); tip.textContent = new Date(date + 'T12:00:00').toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' }) + ': ' + (state.privacy ? '•••' : fmt(v));
      rect.append(tip);
      svg.append(rect);
      if (day === 1 || day === today || day === days || day % 5 === 0) {
        const tx = s('text', { x: i * (bw + gap) + bw / 2, y: H + 14, 'text-anchor': 'middle', class: day === today ? 'today' : '' });
        tx.textContent = day === today ? 'today' : String(day);
        if (!(day !== today && Math.abs(day - today) < 2)) svg.append(tx);
      }
    });
    const spentDays = Math.max(1, today);
    const total = perDay.reduce((a, v) => a + v, 0);
    const top = perDay.indexOf(Math.max.apply(null, perDay));
    const quiet = perDay.slice(0, today).filter((v) => v === 0).length;
    return h('div', { class: 'card', id: 'dailyCard' },
      h('div', { class: 'card-head' }, h('h3', null, ic('activity', 16), 'Spending by day'), h('span', { class: 'spacer' }), h('span', { class: 'muted small' }, 'bills not included')),
      svg,
      h('div', { class: 'daily-facts' },
        h('span', null, h('b', { class: 'money' }, fmt(Math.round(total / spentDays))), ' a day on average'),
        total > 0 ? h('span', null, 'Biggest day: ', h('b', null, new Date(snap.month + '-' + String(top + 1).padStart(2, '0') + 'T12:00:00').toLocaleDateString(undefined, { weekday: 'short', day: 'numeric' })), ' (', h('span', { class: 'money' }, fmt(perDay[top])), ')') : null,
        today > 0 ? h('span', null, h('b', null, String(quiet)), ' no-spend ' + (quiet === 1 ? 'day' : 'days')) : null));
  }

  /** The purchases that moved the month the most. */
  function biggestCard(snap) {
    const top = snap.transactions.filter((t) => t.id.indexOf('fixed-') !== 0 && t.amountCents > 0)
      .sort((a, b) => b.amountCents - a.amountCents).slice(0, 5);
    return h('div', { class: 'card', id: 'biggestCard' },
      h('div', { class: 'card-head' }, h('h3', null, ic('up', 16), 'Biggest purchases'), h('span', { class: 'spacer' }),
        h('button', { class: 'btn ghost small', onclick: () => setView('activity') }, 'All ' + snap.transactions.length, ic('right', 14))),
      top.length ? top.map((t) => txRow(t)) : h('p', { class: 'muted' }, 'No spending logged yet. Use Quick add on the right.'));
  }

  /** Who spent what: one row per person; click one for their own breakdown. */
  function peopleCard(snap, persons) {
    const total = persons.reduce((a, p) => a + Math.max(0, p.spent), 0);
    return h('div', { class: 'card', id: 'peopleCard' },
      h('div', { class: 'card-head' }, h('h3', null, ic('users', 16), 'Who spent what')),
      persons.map((p) => {
        const share = total > 0 ? Math.max(0, p.spent) / total : 0;
        const top = p.categories[0];
        return h('button', { class: 'person-row', onclick: () => { state.person = p.name; renderInsights(); window.scrollTo(0, 0); } },
          avatar(p.name),
          h('div', { class: 'pr-main' },
            h('div', { class: 'pr-top' }, h('b', null, p.name), h('span', { class: 'muted' }, plural(p.count, 'purchase') + (top ? ' · mostly ' + top.name : ''))),
            h('div', { class: 'pr-bar' }, h('i', { style: { width: (share * 100) + '%', background: avatarColor(p.name) } }))),
          h('div', { class: 'pr-amt' }, money(p.spent), h('small', null, Math.round(share * 100) + '%')),
          ic('right', 16));
      }),
      snap.sharedBills ? h('div', { class: 'pc-row shared' }, h('span', { class: 'chip-ic', style: { '--c': '#8B93A7' } }, ic('pin', 18)),
        h('div', { class: 'pr-main' }, h('div', { class: 'pr-top' }, h('b', null, 'Shared bills'), h('span', { class: 'muted' }, 'fixed bills logged with one tap; not counted against anyone'))),
        h('div', { class: 'pr-amt' }, money(snap.sharedBills))) : null);
  }

  /** One person's month: what they spent, on what, and their purchases. Budgets stay household-wide. */
  function personView(root, snap, name) {
    const p = snap.byPerson.find((x) => x.name === name) || { name: name, spent: 0, count: 0, categories: [] };
    const txs = snap.transactions.filter((t) => t.author === name);
    const household = snap.byPerson.reduce((a, x) => a + Math.max(0, x.spent), 0);
    const share = household > 0 ? Math.max(0, p.spent) / household : 0;
    const biggest = txs.reduce((m, t) => (!m || t.amountCents > m.amountCents ? t : m), null);
    const top = p.categories[0];
    root.append(h('div', { class: 'card hero', id: 'personHero' },
      h('div', null,
        h('div', { class: 'hero-label' }, avatar(name, true), name + ' spent in ' + snap.monthLabel),
        h('div', { class: 'hero-amount money' }, fmt(p.spent)),
        h('div', { class: 'hero-of' }, p.count ? plural(p.count, 'purchase') + ' · ' + Math.round(share * 100) + '% of everyday household spending' : 'Nothing logged for ' + name + ' this month.'),
        p.count ? h('div', { class: 'pr-bar', style: { marginTop: '16px', height: '10px' } }, h('i', { style: { width: (share * 100) + '%', background: avatarColor(name) } })) : null,
        h('div', { class: 'hero-scale' }, h('span', null, 'Share of household spending, not counting fixed bills'), h('span', { class: 'money' }, fmt(household) + ' total'))),
      h('div', { class: 'hero-stats' },
        stat('Average purchase', 'receipt', p.count ? money(Math.round(p.spent / p.count)) : h('span', null, '—'), '', p.count ? 'across ' + plural(p.count, 'purchase') : ''),
        stat('Biggest purchase', 'up', biggest ? money(biggest.amountCents) : h('span', null, '—'), '', biggest ? (biggest.note || biggest.catName) : ''),
        stat('Most spent on', top ? top.icon : 'tag', h('span', null, top ? top.name : '—'), '', top ? (state.privacy ? '' : fmt(top.spent)) : ''),
        stat('Not included', 'pin', h('span', null, 'Fixed bills'), '', 'those are shared by the household'))));
    if (snap.income.some((t) => t.author === name)) root.append(incomeCard(snap, name));
    if (!p.count) return;

    const segs = p.categories.filter((c) => c.spent > 0).map((c) => ({ id: c.id, label: c.name, value: c.spent, color: c.color }));
    const segTotal = segs.reduce((a, x) => a + x.value, 0);
    const catRows = p.categories.map((c) => {
      const all = c.id ? (snap.categories.find((x) => x.id === c.id) || {}).spent : snap.uncategorizedSpent;
      const ofCat = all > 0 ? Math.round(Math.max(0, c.spent) / all * 100) : null;
      const frac = segTotal > 0 ? Math.max(0, c.spent) / segTotal : 0;
      return h('div', { class: 'pc-row' }, chip(c.icon, c.color),
        h('div', { class: 'pr-main' },
          h('div', { class: 'pr-top' }, h('b', null, c.name),
            h('span', { class: 'muted' }, plural(c.count, 'purchase') + (ofCat !== null ? ' · ' + ofCat + '% of all ' + c.name : ''))),
          h('div', { class: 'pr-bar' }, h('i', { style: { width: (frac * 100) + '%', background: c.color } }))),
        h('div', { class: 'pr-amt' }, money(c.spent), h('small', null, Math.round(frac * 100) + '%')));
    });
    root.append(h('div', { class: 'grid-2 split' },
      h('div', { class: 'card' }, h('div', { class: 'card-head' }, h('h3', null, ic('pie', 16), 'Where it went')),
        h('div', { class: 'charts-row' }, donut(190, [{ radius: 74, thickness: 20, total: segTotal, segments: segs }], [fmtShort(p.spent), 'spent', false, true]))),
      h('div', { class: 'card' }, h('div', { class: 'card-head' }, h('h3', null, ic('target', 16), 'By category')), catRows)));
    root.append(h('div', { class: 'card' },
      h('div', { class: 'card-head' }, h('h3', null, ic('activity', 16), name + '’s purchases'), h('span', { class: 'spacer' }),
        h('button', { class: 'btn ghost small', onclick: () => { state.filters.author = name; state.filters.cat = ''; state.filters.q = ''; setView('activity'); } }, 'See all ' + txs.length, ic('right', 14))),
      txs.slice(0, 8).map((t) => txRow(t))));
  }

  /**
   * Extra income this month: gifts, side jobs and anything else added as income. Only shown when there is
   * some. name: '' for the household, or a person to show just what they received.
   */
  function incomeCard(snap, name) {
    const list = snap.income.filter((t) => !name || t.author === name);
    const extra = list.reduce((a, t) => a + t.amountCents, 0);
    const planned = snap.totals.income;
    const left = planned + snap.totals.extraIncome - snap.totals.spent;
    const seeAll = () => { state.filters.cat = C.INCOME_ID; state.filters.author = name; state.filters.q = ''; setView('activity'); };
    return h('div', { class: 'card', id: 'incomeCard' },
      h('div', { class: 'card-head' }, h('h3', null, ic(C.INCOME_ICON, 16), name ? 'Extra income for ' + name : 'Extra income'), h('span', { class: 'spacer' }),
        h('button', { class: 'btn ghost small', onclick: seeAll }, 'See all ' + list.length, ic('right', 14))),
      h('div', { class: 'income-body' },
        h('div', { class: 'income-stats' },
          stat(name ? 'Received' : 'Came in', 'plus', moneyIn(extra), '', name || !planned ? 'in ' + snap.monthLabel : h('span', null, 'on top of ', money(planned), ' planned')),
          !name && planned > 0 ? stat(left >= 0 ? 'Left over' + (snap.isCurrentMonth ? ' so far' : '') : 'Short', 'wallet', money(Math.abs(left)), left >= 0 ? 'good' : 'bad', 'all income minus spending') : null),
        h('div', { class: 'income-list' }, list.slice(0, 4).map((t) => txRow(t)))));
  }

  /** The Insights top card for a month: spent against budget, the forecast and the comparison with last month. */
  function heroCard(snap) {
    const t = snap.totals;
    const budget = snap.plan ? t.effective : 0;
    const remaining = budget - t.spent;
    const daysTotal = C.daysInMonth(snap.month);
    const dayNum = snap.isCurrentMonth ? Number(snap.today.slice(8, 10)) : (snap.elapsed >= 1 ? daysTotal : 0);
    const frac = budget > 0 ? t.spent / budget : (t.spent > 0 ? 1 : 0);
    const status = budget > 0 && t.spent > budget ? 'over' : (frac > snap.elapsed + C.PACE_TOLERANCE ? 'ahead' : 'ok');
    const expectedByNow = Math.round(budget * snap.elapsed);
    const diff = expectedByNow - t.spent;

    let statusText;
    if (!snap.plan) statusText = 'No plan for this month yet. Spending shows as uncategorized.';
    else if (snap.elapsed === 0) statusText = 'This month hasn’t started yet.';
    else if (status === 'over') statusText = 'Over budget by ' + fmt(-remaining) + '.';
    else if (snap.elapsed >= 1) statusText = 'Finished ' + fmt(remaining) + ' under budget.';
    else if (diff >= 0) statusText = fmt(diff) + ' under where you’d expect by day ' + dayNum + '.';
    else if (status === 'ahead') statusText = fmt(-diff) + ' ahead of an even pace. Ease off a little.';
    else statusText = 'Slightly ahead of an even pace (' + fmt(-diff) + '), within normal range.';

    const pill = status === 'over' ? h('span', { class: 'pill over' }, ic('alert', 12), 'Over budget')
      : status === 'ahead' ? h('span', { class: 'pill ahead' }, ic('trending', 12), 'Ahead of pace')
        : h('span', { class: 'pill ok' }, ic('checkCircle', 12), snap.elapsed >= 1 ? 'Under budget' : 'On track');

    return h('div', { class: 'card hero' },
      h('div', null,
        h('div', { class: 'hero-label' }, ic('wallet', 16), 'Spent in ' + snap.monthLabel),
        h('div', { class: 'hero-amount money' }, fmt(t.spent)),
        h('div', { class: 'hero-of' }, 'of ', h('b', { class: 'money' }, fmt(budget)), ' budgeted',
          snap.plan && t.effective !== t.allocated ? h('span', null, ' (incl. ', h('span', { class: 'money' }, fmt(t.effective - t.allocated)), ' rolled over)') : null),
        explainedBar('The budget', frac, snap, status === 'ok' ? '' : status, 'linear-gradient(90deg, #7C8CFF, #A78BFA)', true),
        h('div', { class: 'hero-scale' }, h('span', null, snap.isCurrentMonth ? 'Day ' + dayNum + ' of ' + daysTotal : snap.monthLabel),
          h('span', null, Math.round(frac * 100) + '% used')),
        h('div', { class: 'hero-status' }, pill, h('span', { class: 'money' }, statusText))),
      h('div', { class: 'hero-stats' },
        stat('Left to spend', 'wallet', money(remaining), remaining < 0 ? 'bad' : 'good', remaining < 0 ? 'over the plan' : 'across all categories'),
        forecastStat(snap.forecast),
        compareStat(snap),
        t.unallocated < 0
          ? stat('Over-allocated', 'pie', money(-t.unallocated), 'bad', 'the plan spends more than you earn')
          : stat('Planned income', 'piggy', money(t.income), '', t.unallocated > 0 ? fmt(t.unallocated) + ' not assigned yet' : 'all of it assigned')));
  }

  /** Everyday spending so far against the same point last month. */
  function compareStat(snap) {
    const c = snap.compare;
    const label = 'Vs last month';
    if (!c.has) return stat(label, 'calendar', h('span', null, '—'), '', 'nothing to compare yet');
    const d = c.current - c.previous;
    const when = snap.forecast.state === 'current' ? 'than by day ' + c.day + ' last month' : 'than the month before';
    if (d === 0) return stat(label, 'calendar', h('span', null, 'Same'), '', 'as last month so far');
    return stat(label, d > 0 ? 'up' : 'down', h('span', null, money(Math.abs(d)), h('small', null, d > 0 ? ' more' : ' less')), d > 0 ? 'bad' : 'good', when + ', bills aside');
  }

  /** Where the month is heading: projected spending against the budget (see Budget maths in the wiki). */
  function forecastStat(f) {
    const label = 'Month-end forecast';
    if (!f || f.state === 'none') return stat(label, 'trending', h('span', null, '—'), '', 'needs a plan');
    if (f.state === 'upcoming') return stat(label, 'trending', h('span', null, '—'), '', 'month hasn’t started');
    const under = f.diff >= 0;
    const value = h('span', null, money(Math.abs(f.diff)), h('small', null, under ? ' under' : ' over'));
    if (f.state === 'closed') return stat('Finished', 'checkCircle', value, under ? 'good' : 'bad', under ? 'under budget' : 'over budget');
    return stat(label, 'trending', value, under ? 'good' : 'bad',
      'if spending continues like this');
  }

  /** One small labelled number inside a top card. */
  function stat(label, icon, valueNode, cls, sub) {
    return h('div', { class: 'stat' },
      h('div', { class: 'label' }, ic(icon, 13), label),
      h('div', { class: 'value ' + (cls || '') }, valueNode),
      sub ? h('div', { class: 'sub' }, sub) : null);
  }

  /** The two donuts: how the month was planned, and where the money actually went. */
  function chartsCard(snap) {
    const t = snap.totals;
    const budget = snap.plan ? t.effective : 0;
    const planned = snap.plan ? planSegments(snap.plan) : { segs: [], total: 0, alloc: 0 };
    const actual = snap.categories.map((c) => ({ id: c.id, label: c.name, value: c.spent, color: c.color }));
    if (snap.uncategorizedSpent > 0) actual.push({ id: C.UNCATEGORIZED_ID, label: 'Uncategorized', value: snap.uncategorizedSpent, color: C.UNCATEGORIZED_COLOR });
    const over = budget > 0 && t.spent > budget;
    const body = h('div');
    if (state.chartMode === 'side') {
      const remain = Math.max(0, budget - t.spent);
      const actualAll = actual.concat(remain > 0 ? [{ id: '__remaining__', label: 'Not yet spent', value: remain, color: C.UNALLOCATED_COLOR }] : []);
      body.append(h('div', { class: 'charts-row' },
        h('div', null, donut(158, [{ radius: 60, thickness: 18, total: planned.total, segments: planned.segs }], [fmtShort(planned.alloc), 'planned', false, true]), h('div', { class: 'chart-cap' }, 'Planned')),
        h('div', null, donut(158, [{ radius: 60, thickness: 18, total: Math.max(budget, t.spent), segments: actualAll }], [fmtShort(t.spent), over ? 'over budget' : 'spent', over, true]), h('div', { class: 'chart-cap' }, 'Actual'))));
    } else {
      const outer = Math.max(planned.total, t.spent);
      body.append(donut(230, [
        { radius: 100, thickness: 18, total: outer, segments: planned.segs },
        { radius: 75, thickness: 18, total: outer, segments: actual }
      ], [fmtShort(t.spent), 'spent of ' + (state.privacy ? 'budget' : fmtShort(budget)), over, true]));
      body.append(h('div', { class: 'chart-cap' }, 'Outer ring planned · inner ring actual'));
    }
    return h('div', { class: 'card' },
      h('div', { class: 'card-head' }, h('h3', null, ic('pie', 16), 'Planned vs actual'), h('span', { class: 'spacer' }),
        h('div', { class: 'seg' },
          h('button', { class: state.chartMode === 'side' ? 'active' : '', onclick: () => { state.chartMode = 'side'; renderInsights(); } }, 'Side by side'),
          h('button', { class: state.chartMode === 'rings' ? 'active' : '', onclick: () => { state.chartMode = 'rings'; renderInsights(); } }, 'Rings'))),
      body);
  }

  /** "Needs attention": categories over or ahead of pace, and fixed bills not logged yet. */
  function attentionCard(snap) {
    const flagged = snap.categories.filter((c) => c.status !== 'ok').sort((a, b) => (b.status === 'over') - (a.status === 'over') || b.pct - a.pct);
    const fixedDue = snap.categories.filter((c) => c.fixed_recurring && !c.fixedStamped && c.allocated > 0);
    const items = [];
    flagged.forEach((c) => items.push(h('div', { class: 'attn' }, chip(c.icon, c.color, 'sm'),
      h('div', { class: 'grow' }, h('div', { class: 't' }, c.name),
        h('div', { class: 's money' }, c.status === 'over'
          ? (c.effective > 0 ? fmt(c.spent - c.effective) + ' over its ' + fmt(c.effective) + ' budget' : fmt(c.spent) + ' spent with no budget')
          : Math.round(c.pct * 100) + '% spent with ' + Math.round(snap.elapsed * 100) + '% of the month gone')),
      statusPill(c))));
    if (snap.isCurrentMonth) fixedDue.forEach((c) => items.push(h('div', { class: 'attn' }, chip(c.icon, c.color, 'sm'),
      h('div', { class: 'grow' }, h('div', { class: 't' }, c.name + ' not logged yet'), h('div', { class: 's' }, 'Fixed bill · ', money(c.allocated))),
      h('button', { class: 'btn small', onclick: () => stampFixed(c.id) }, ic('check', 14), 'Log it'))));
    return h('div', { class: 'card' },
      h('div', { class: 'card-head' }, h('h3', null, ic('alert', 16), 'Needs attention'), h('span', { class: 'spacer' }),
        items.length ? h('span', { class: 'muted small' }, plural(items.length, 'item')) : null),
      items.length ? h('div', { class: 'attn-list' }, items)
        : h('div', { class: 'all-good' }, ic('checkCircle', 34), h('b', null, 'Everything’s on track'), h('span', { class: 'small' }, 'No category is ahead of pace and all fixed bills are logged.')));
  }

  /** A plain sentence about where a category is heading, and how it compares with last month. */
  function categoryNotes(c, snap) {
    const notes = [];
    if (c.uncategorized) return [h('span', null, 'Spending in categories that aren’t in this month’s plan')];
    if (snap.forecast.state === 'current') {
      if (c.fixed_recurring) notes.push(h('span', null, c.fixedStamped ? 'Bill paid' : 'Bill not logged yet'));
      else {
        const d = c.effective - c.projected;
        notes.push(h('span', { class: d < 0 ? 'bad' : '' }, 'On pace to finish ', h('b', { class: 'money' }, fmt(Math.abs(d))), d < 0 ? ' over' : ' under'));
      }
    }
    if (snap.compare.has && !c.fixed_recurring && (c.prevSpent !== 0 || c.spent !== 0)) {
      const d = c.spent - c.prevSpent;
      const when = snap.forecast.state === 'current' ? 'this point last month' : 'the month before';
      notes.push(h('span', null, d === 0 ? 'Same as ' + when : [h('b', { class: 'money' }, fmt(Math.abs(d))), (d > 0 ? ' more than ' : ' less than ') + when]));
    }
    return notes;
  }

  /** What the line on a bar means, in words, for this bar. Shown on hover or tap. */
  function paceExplanation(name, frac, snap) {
    const used = Math.round(frac * 100), gone = Math.round(snap.elapsed * 100);
    const day = Number(snap.today.slice(8, 10));
    return 'The line marks today, day ' + day + ' of ' + C.daysInMonth(snap.month) + ' (' + gone + '% of the month). ' + name + ' is ' + used + '% used, so '
      + (used > gone ? 'it’s being spent faster than the month is passing.' : used < gone ? 'it’s being spent slower than the month is passing.' : 'it’s right on pace.');
  }

  /** A pace bar that explains itself on hover or tap: the line is today. */
  function explainedBar(name, frac, snap, status, color, thick) {
    if (!snap.isCurrentMonth) return paceBar(frac, null, status, color, thick);
    // Hover shows the explanation with a mouse; a click or tap pins it open for touch screens.
    const tip = h('div', { class: 'bar-tip', role: 'tooltip' }, ic('info', 13), h('span', null, paceExplanation(name, frac, snap)));
    const bar = paceBar(frac, snap.elapsed, status, color, thick);
    bar.classList.add('clickable');
    bar.querySelector('.bar-pace').removeAttribute('title');
    const wrap = h('div', { class: 'bar-wrap' }, bar, tip);
    bar.onclick = () => wrap.classList.toggle('open');
    return wrap;
  }

  /** One category's card on Insights, with its bar, numbers and notes. */
  function categoryCard(c, snap) {
    const frac = c.effective > 0 ? c.spent / c.effective : (c.spent > 0 ? 1 : 0);
    const notes = categoryNotes(c, snap);
    return h('div', { class: 'cat-card' },
      h('div', { class: 'cat-card-top' }, chip(c.icon, c.color), h('div', { class: 'cat-card-name' }, c.name), statusPill(c)),
      h('div', { class: 'cat-card-amt' }, h('span', { class: 'spent money' }, fmt(c.spent)), h('span', { class: 'of' }, 'of ', money(c.effective))),
      c.fixed_recurring || c.uncategorized ? paceBar(frac, null, c.status === 'ok' ? '' : c.status, c.color)
        : explainedBar(c.name, frac, snap, c.status === 'ok' ? '' : c.status, c.color),
      h('div', { class: 'cat-card-foot' },
        h('span', { class: 'left' + (c.remaining < 0 ? ' neg' : '') }, money(Math.abs(c.remaining)), c.remaining < 0 ? ' over' : ' left'),
        c.carry ? h('span', null, ic('repeat', 12), ' ', money(c.carry), ' carried') : h('span', null, Math.round(frac * 100) + '% used')),
      notes.length ? h('div', { class: 'cat-card-notes' }, notes) : null);
  }

  /** One transaction row; with edit and delete buttons when withActions is true. */
  function txRow(t, withActions) {
    const title = t.note || t.catName;
    return h('div', { class: 'tx', title: 'Logged on ' + t.device },
      chip(t.catIcon, t.catColor),
      h('div', null,
        h('div', { class: 't' }, title),
        h('div', { class: 's' }, t.note ? t.catName : 'No note', h('span', { class: 'sep' }, '·'), avatar(t.author, true), t.author || '?',
          t.loggedBy ? h('span', { class: 'edited' }, 'added by ' + t.loggedBy) : null,
          t.edited ? h('span', { class: 'edited' }, 'edited') : null)),
      t.income ? moneyIn(t.amountCents, 'amt') : money(t.amountCents, 'amt' + (t.amountCents < 0 ? ' refund' : '')),
      withActions ? h('div', { class: 'acts' },
        h('button', { class: 'icon-btn', title: 'Edit', onclick: () => openEdit(t) }, ic('edit', 16)),
        h('button', { class: 'icon-btn', title: 'Delete', onclick: () => deleteTx(t) }, ic('trash', 16))) : h('span'));
  }

  /** The centred icon, title and text shown when there's nothing to display. */
  function emptyState(icon, title, text, actions) {
    return h('div', { class: 'card empty' }, h('div', { class: 'empty-ic' }, ic(icon, 30)), h('h2', null, title), h('p', null, text),
      actions && actions.length ? h('div', { class: 'actions' }, actions) : null);
  }

  // ───────────────────────── INSIGHTS: YEAR ─────────────────────────
  const shownYear = () => state.year || Number(state.month.slice(0, 4));

  /** Switches Insights between Month and Year, and remembers the choice. */
  function setInsightMode(mode) {
    state.insightMode = mode;
    try { localStorage.setItem('epoch.insightMode', mode); } catch (e) { /* private mode */ }
    renderInsights();
  }

  /** Month / Year switch at the top of Insights, with the year arrows and export in Year mode. */
  function insightModeBar() {
    const y = shownYear();
    const thisYear = Number(C.localMonth().slice(0, 4));
    return h('div', { class: 'mode-bar', id: 'insightMode' },
      h('div', { class: 'seg big' },
        h('button', { class: state.insightMode === 'month' ? 'active' : '', id: 'modeMonth', onclick: () => setInsightMode('month') }, ic('calendar', 14), 'Month'),
        h('button', { class: state.insightMode === 'year' ? 'active' : '', id: 'modeYear', onclick: () => setInsightMode('year') }, ic('barChart', 14), 'Year')),
      state.insightMode === 'year' ? [
        h('div', { class: 'year-nav' },
          h('button', { class: 'icon-btn', title: 'Previous year', id: 'yearPrev', onclick: () => { state.year = y - 1; renderInsights(); } }, ic('left', 18)),
          h('b', { id: 'yearLabel' }, String(y)),
          h('button', { class: 'icon-btn', title: 'Next year', id: 'yearNext', disabled: y >= thisYear, onclick: () => { state.year = y + 1; renderInsights(); } }, ic('right', 18))),
        h('span', { class: 'spacer' }),
        h('button', { class: 'btn small', id: 'exportYear', onclick: () => downloadCsv('summary', y + '-01') }, ic('sheet', 15), 'Export ' + y)
      ] : null);
  }

  /** Year mode: works the year out in the background (it reads up to a year of files), then draws it. */
  function renderYear(root) {
    const year = shownYear();
    const d = state.yearData;
    if (d.view && d.year === year && d.snap === state.snap) { yearBody(root, d.view); return; }
    if (d.view && d.year === year) yearBody(root, d.view); // slightly stale: show it while refreshing
    else root.append(h('div', { class: 'card muted', id: 'yearLoading' }, 'Adding up ' + year + '…'));
    if (d.loading) return;
    d.loading = true;
    const snap = state.snap;
    api.loadYear(year).then((view) => {
      state.yearData = { year: year, snap: snap, view: view, loading: false, error: null };
    }, (e) => {
      state.yearData = { year: year, snap: snap, view: null, loading: false, error: e.message };
      toast(e.message, true);
    }).then(() => { if (state.view === 'insights' && state.insightMode === 'year') renderInsights(); });
  }

  /** Draws the Year view's cards for a computed year. */
  function yearBody(root, y) {
    const shown = y.months.filter((m) => m.hasData);
    if (!shown.length) {
      root.append(emptyState('barChart', 'Nothing in ' + y.year + ' yet',
        y.isCurrentYear || y.year > Number(C.localMonth().slice(0, 4)) ? 'Plan a month or add some spending and the year fills in here.'
          : 'There’s no plan or spending in this year’s files.',
        [h('button', { class: 'btn', onclick: () => setInsightMode('month') }, ic('calendar', 16), 'Back to the month')]));
      return;
    }
    root.append(yearHero(y));
    root.append(h('div', { class: 'grid-2 split' }, yearChartCard(y), yearTrendsCard(y)));
    const named = y.people.filter((p) => p.name);
    if (named.length >= 2) root.append(yearPeopleCard(y, named));
    root.append(yearCategoriesCard(y));
  }

  /** The Year view's top card: spent against budget, average and biggest month, income and what's left. */
  function yearHero(y) {
    const t = y.totals;
    const live = y.months.filter((m) => m.hasData && m.state !== 'future');
    const biggest = live.reduce((b, m) => (!b || m.spent > b.spent ? m : b), null);
    const frac = t.budget > 0 ? t.spent / t.budget : 0;
    const left = y.months.filter((m) => m.state === 'future').length + (y.months.some((m) => m.state === 'current') ? 1 : 0);
    return h('div', { class: 'card hero', id: 'yearHero' },
      h('div', null,
        h('div', { class: 'hero-label' }, ic('barChart', 16), 'Spent in ' + y.year + (y.isCurrentYear ? ' so far' : '')),
        h('div', { class: 'hero-amount money' }, fmt(t.spent)),
        t.budget > 0 ? h('div', { class: 'hero-of' }, 'of ', h('b', { class: 'money' }, fmt(t.budget)), ' budgeted across ' + plural(y.months.filter((m) => m.hasPlan).length, 'month')) : h('div', { class: 'hero-of' }, 'No plans this year'),
        t.budget > 0 ? h('div', { class: 'bar thick' }, h('div', { class: 'bar-fill' + (frac > 1 ? ' over' : ''), style: { width: Math.min(100, frac * 100) + '%', background: 'linear-gradient(90deg, #7C8CFF, #A78BFA)' } })) : null,
        h('div', { class: 'hero-scale' },
          h('span', null, plural(y.completeMonths, 'finished month') + (left > 0 && y.isCurrentYear ? ' · ' + plural(left, 'month') + ' to go' : '')),
          t.budget > 0 ? h('span', null, Math.round(frac * 100) + '% of the budget used') : h('span'))),
      h('div', { class: 'hero-stats' },
        stat('Average month', 'calendar', y.avgMonthly !== null ? money(y.avgMonthly) : h('span', null, '—'), '',
          y.avgMonthly !== null ? 'over ' + plural(y.completeMonths, 'finished month') : 'once a month is finished'),
        stat('Biggest month', 'up', biggest ? money(biggest.spent) : h('span', null, '—'), '', biggest ? C.monthLabel(biggest.month) : ''),
        stat('Income', 'piggy', money(t.income + t.extraIncome), '', t.extraIncome ? h('span', null, 'including ', money(t.extraIncome), ' extra')
          : (t.income > 0 ? 'from this year’s plans' : 'no income in the plans')),
        t.income > 0
          ? stat(t.saved >= 0 ? 'Left over' : 'Short', 'wallet', money(Math.abs(t.saved)), t.saved >= 0 ? 'good' : 'bad', 'income minus spending')
          : stat('Shared bills', 'pin', money(y.sharedBills), '', 'fixed bills logged with one tap')));
  }

  /** Twelve bars of spending, each with its month's budget as a line. Hover (or tap) for the numbers; click to open the month. */
  function yearChartCard(y) {
    const W = 560, H = 250, gap = 10, bw = (W - gap * 11) / 12;
    const max = Math.max(1, Math.max.apply(null, y.months.map((m) => Math.max(m.spent, m.budget))));
    const svg = s('svg', { viewBox: '0 0 ' + W + ' ' + (H + 20), class: 'yearbars', role: 'img', 'aria-label': 'Spending by month' });
    const tip = h('div', { class: 'year-tip', id: 'yearTip' }, h('span', { class: 'muted' }, 'Hover or tap a month for its numbers. Click to open it.'));
    function describe(m) {
      if (m.state === 'future') return [h('b', null, C.monthLabel(m.month)), ' hasn’t started yet.'];
      if (!m.hasData) return [h('b', null, C.monthLabel(m.month)), ': nothing logged.'];
      const parts = [h('b', null, C.monthLabel(m.month)), ': ', money(m.spent), ' spent'];
      if (m.budget > 0) {
        const d = m.budget - m.spent;
        parts.push(' of ', money(m.budget), ' · ', h('span', { class: d >= 0 ? 'good' : 'bad' }, money(Math.abs(d)), d >= 0 ? ' under' : ' over'));
      }
      if (m.extraIncome) parts.push(' · ', moneyIn(m.extraIncome), ' extra income');
      if (m.state === 'current') parts.push(' (so far)');
      return parts;
    }
    y.months.forEach((m, i) => {
      const x = i * (bw + gap);
      const g = s('g', { class: 'ym ' + m.state + (m.hasData ? '' : ' empty') + (m.budget > 0 && m.spent > m.budget ? ' over' : ''), 'data-month': m.month, tabindex: m.state === 'future' ? null : 0 });
      g.append(s('rect', { x: x - gap / 2, y: 0, width: bw + gap, height: H + 20, class: 'hit' }));
      const bh = m.spent > 0 ? Math.max(3, Math.round(m.spent / max * H)) : 2;
      g.append(s('rect', { x: x, y: H - bh, width: bw, height: bh, rx: Math.min(5, bw / 3), class: 'yb' }));
      if (m.budget > 0) {
        const by = H - Math.round(m.budget / max * H);
        g.append(s('line', { x1: x - 3, x2: x + bw + 3, y1: by, y2: by, class: 'budget' }));
      }
      g.append(s('text', { x: x + bw / 2, y: H + 16, 'text-anchor': 'middle' }, m.short));
      const show = () => { svg.querySelectorAll('g.ym').forEach((n) => n.classList.toggle('sel', n === g)); tip.replaceChildren.apply(tip, describe(m)); };
      g.addEventListener('mouseenter', show);
      g.addEventListener('focus', show);
      g.addEventListener('click', () => {
        if (m.state === 'future') { show(); return; }
        if (g.classList.contains('sel') || window.matchMedia('(hover: hover)').matches) { state.insightMode = 'month'; setMonth(m.month); try { localStorage.setItem('epoch.insightMode', 'month'); } catch (e) { /* ignore */ } }
        else show();
      });
      svg.append(g);
    });
    return h('div', { class: 'card', id: 'yearChart' },
      h('div', { class: 'card-head' }, h('h3', null, ic('barChart', 16), 'Month by month'), h('span', { class: 'spacer' }),
        h('span', { class: 'legend' }, h('i', { class: 'lg-bar' }), 'spent', h('i', { class: 'lg-line' }), 'budget')),
      svg, tip);
  }

  /** Categories moving the most: the last few finished months against the ones before. */
  function yearTrendsCard(y) {
    const head = h('div', { class: 'card-head' }, h('h3', null, ic('trending', 16), 'Trends'));
    if (!y.trendRecentMonths) {
      return h('div', { class: 'card', id: 'yearTrends' }, head,
        h('p', { class: 'muted' }, 'Trends show up once ' + y.year + ' has two finished months. They compare your latest months with the ones before, so you can see which categories are creeping up.'));
    }
    const moving = y.categories.filter((c) => !c.fixed && c.trendPct !== null && Math.abs(c.trendPct) >= 10 && Math.abs(c.recentAvg - c.earlierAvg) >= 500)
      .sort((a, b) => Math.abs(b.trendPct) - Math.abs(a.trendPct)).slice(0, 5);
    const span = y.trendRecentMonths === 1 ? 'last month' : 'the last ' + y.trendRecentMonths + ' months';
    head.append(h('span', { class: 'spacer' }), h('span', { class: 'muted small' }, span + ' vs the ' + plural(y.trendEarlierMonths, 'month') + ' before'));
    return h('div', { class: 'card', id: 'yearTrends' }, head,
      moving.length ? moving.map((c) => {
        const up = c.trendPct > 0;
        return h('div', { class: 'attn' }, chip(c.icon, c.color, 'sm'),
          h('div', { class: 'grow' }, h('div', { class: 't' }, c.name),
            h('div', { class: 's' }, 'About ', money(c.recentAvg), ' a month now, ', up ? 'up from ' : 'down from ', money(c.earlierAvg))),
          trendBadge(c.trendPct));
      }) : h('div', { class: 'all-good' }, ic('checkCircle', 34), h('b', null, 'Steady'), h('span', { class: 'small' }, 'No everyday category moved more than 10% compared with earlier in the year.')));
  }

  /** The small up / down / flat percentage label. */
  function trendBadge(pct) {
    if (pct === null || pct === undefined) return h('span', { class: 'trend flat', title: 'Not enough finished months to compare' }, '—');
    if (pct === 0) return h('span', { class: 'trend flat' }, ic('minus', 12), '0%');
    const up = pct > 0;
    return h('span', { class: 'trend ' + (up ? 'up' : 'down'), title: (up ? 'Up ' : 'Down ') + Math.abs(pct) + '% on earlier months' },
      ic(up ? 'trending' : 'trendingDown', 12), Math.abs(pct) + '%');
  }

  /** A tiny chart of one category's twelve months. */
  function sparkline(c, y) {
    const W = 120, H = 30, gap = 2, bw = (W - gap * 11) / 12;
    const max = Math.max(1, Math.max.apply(null, c.monthly.map((v) => v || 0)));
    const svg = s('svg', { viewBox: '0 0 ' + W + ' ' + H, class: 'spark', 'aria-hidden': 'true' });
    c.monthly.forEach((v, i) => {
      const bh = v > 0 ? Math.max(2, Math.round(v / max * H)) : 1;
      svg.append(s('rect', { x: i * (bw + gap), y: H - bh, width: bw, height: bh, rx: 1.5,
        fill: v === null ? 'var(--surface-2)' : (v > 0 ? c.color : 'var(--surface-3)'), opacity: y.months[i].state === 'current' ? 0.55 : 1 }));
    });
    return svg;
  }

  const YEAR_SORTS = {
    total: { label: 'Most spent', cmp: (a, b) => b.total - a.total },
    rise: { label: 'Biggest rise', cmp: (a, b) => (b.trendPct === null ? -1e9 : b.trendPct) - (a.trendPct === null ? -1e9 : a.trendPct) },
    drop: { label: 'Biggest drop', cmp: (a, b) => (a.trendPct === null ? 1e9 : a.trendPct) - (b.trendPct === null ? 1e9 : b.trendPct) },
    budget: { label: 'Most over budget', cmp: (a, b) => (b.total - b.budget) - (a.total - a.budget) },
    name: { label: 'Name', cmp: (a, b) => a.name.localeCompare(b.name) }
  };

  /** The Year view's list of categories, each with a twelve-month sparkline, total, average and trend. */
  function yearCategoriesCard(y) {
    const list = y.categories.slice().sort((YEAR_SORTS[state.yearSort] || YEAR_SORTS.total).cmp);
    const sel = h('select', { class: 'input select small', id: 'yearSort', onchange: (e) => { state.yearSort = e.target.value; renderInsights(); } },
      Object.keys(YEAR_SORTS).map((k) => h('option', Object.assign({ value: k }, k === state.yearSort ? { selected: 'selected' } : {}), YEAR_SORTS[k].label)));
    return h('div', { class: 'card', id: 'yearCategories' },
      h('div', { class: 'card-head' }, h('h3', null, ic('target', 16), 'Categories over the year'), h('span', { class: 'spacer' }),
        h('label', { class: 'sort-label' }, ic('sliders', 14), 'Sort', sel)),
      h('div', { class: 'yc-head muted small' }, h('span', null, 'Category'), h('span', null, 'Jan–Dec'), h('span', null, 'Total'), h('span', null, 'A month'), h('span', null, 'Trend')),
      list.map((c) => {
        const over = c.budget > 0 && c.total > c.budget;
        return h('div', { class: 'yc-row' },
          h('div', { class: 'yc-name' }, chip(c.icon, c.color, 'sm'), h('div', null, h('b', null, c.name),
            h('div', { class: 'muted small' }, c.fixed ? 'Fixed bill' : (c.budget > 0 ? [money(Math.abs(c.budget - c.total)), over ? ' over budget' : ' under budget'] : 'not in the plan')))),
          sparkline(c, y),
          h('div', { class: 'yc-num' }, money(c.total)),
          h('div', { class: 'yc-num muted' }, c.avg !== null ? money(c.avg) : '—'),
          h('div', { class: 'yc-trend' }, c.fixed ? h('span', { class: 'trend flat' }, 'fixed') : trendBadge(c.trendPct)));
      }));
  }

  /** The Year view's "Who spent what" card. */
  function yearPeopleCard(y, named) {
    const total = named.reduce((a, p) => a + Math.max(0, p.spent), 0);
    return h('div', { class: 'card', id: 'yearPeople' },
      h('div', { class: 'card-head' }, h('h3', null, ic('users', 16), 'Who spent what in ' + y.year)),
      named.map((p) => {
        const share = total > 0 ? Math.max(0, p.spent) / total : 0;
        return h('div', { class: 'pc-row' }, avatar(p.name),
          h('div', { class: 'pr-main' },
            h('div', { class: 'pr-top' }, h('b', null, p.name), h('span', { class: 'muted' }, plural(p.count, 'purchase'))),
            h('div', { class: 'pr-bar' }, h('i', { style: { width: (share * 100) + '%', background: avatarColor(p.name) } }))),
          h('div', { class: 'pr-amt' }, money(p.spent), h('small', null, Math.round(share * 100) + '%')));
      }),
      y.sharedBills ? h('div', { class: 'pc-row shared' }, h('span', { class: 'chip-ic', style: { '--c': '#8B93A7' } }, ic('pin', 18)),
        h('div', { class: 'pr-main' }, h('div', { class: 'pr-top' }, h('b', null, 'Shared bills'), h('span', { class: 'muted' }, 'fixed bills logged with one tap'))),
        h('div', { class: 'pr-amt' }, money(y.sharedBills))) : null);
  }

  // ───────────────────────── CSV export ─────────────────────────
  /** kind: 'month', 'year', 'summary' or 'all' (see EpochStore.exportCsv). Saves through the browser's downloads. */
  async function downloadCsv(kind, month) {
    try {
      const r = await api.exportCsv(kind, month || state.month);
      const url = URL.createObjectURL(new Blob([r.text], { type: 'text/csv;charset=utf-8' }));
      const a = h('a', { href: url, download: r.fileName, hidden: true });
      document.body.append(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
      toast('Saved ' + r.fileName + (kind === 'summary' ? '' : ' (' + plural(r.rows, 'transaction') + ')'), false, 'sheet');
    } catch (e) {
      toast(e.message, true);
    }
  }

  // ───────────────────────── ACTIVITY ─────────────────────────
  function renderActivity() {
    const root = $('#view-activity');
    const focused = document.activeElement && document.activeElement.id === 'activitySearch';
    const caret = focused ? document.activeElement.selectionStart : 0;
    root.replaceChildren();
    const snap = state.snap;
    if (!snap) return;
    const f = state.filters;
    const all = C.monthEntries(snap);
    const catOpts = new Map();
    if (snap.income.length || f.cat === C.INCOME_ID) catOpts.set(C.INCOME_ID, 'Income');
    snap.categories.forEach((c) => catOpts.set(c.id, c.name));
    snap.transactions.forEach((t) => { if (!catOpts.has(t.cat_id)) catOpts.set(t.cat_id, t.catName); });
    const q = f.q.trim().toLowerCase();
    const list = all.filter((t) => (!f.cat || t.cat_id === f.cat) && (!f.author || t.author === f.author) &&
      (!q || (t.note || '').toLowerCase().includes(q) || t.catName.toLowerCase().includes(q)));
    // Spending and income are never added together: the big number is spending, with income beside it.
    const sum = (l, income) => l.reduce((a, t) => a + (t.income === income ? t.amountCents : 0), 0);
    const total = sum(list, false), got = sum(list, true);
    const onlyIncome = list.length > 0 && list.every((t) => t.income);

    const search = h('div', { class: 'search' }, ic('search', 16),
      h('input', { id: 'activitySearch', class: 'input', placeholder: 'Search notes and categories', value: f.q, oninput: (e) => { f.q = e.target.value; renderActivity(); } }));
    const catSel = h('select', { class: 'input', onchange: (e) => { f.cat = e.target.value; renderActivity(); } },
      h('option', { value: '' }, 'All categories'),
      Array.from(catOpts.entries()).map(([id, name]) => h('option', { value: id, selected: f.cat === id }, name)));
    const people = h('div', { class: 'people' },
      h('button', { class: 'person' + (!f.author ? ' active' : ''), style: { paddingLeft: '11px' }, onclick: () => { f.author = ''; renderActivity(); } }, 'Everyone'),
      snap.authors.concat(f.author && snap.authors.indexOf(f.author) === -1 ? [f.author] : []).map((a) => h('button', { class: 'person' + (f.author === a ? ' active' : ''), onclick: () => { f.author = f.author === a ? '' : a; renderActivity(); } }, avatar(a, true), a)));

    const body = h('div', { class: 'tx-list acting' });
    if (!list.length) {
      body.append(h('div', { class: 'empty' }, h('div', { class: 'empty-ic' }, ic(all.length ? 'search' : 'list', 28)),
        h('h2', null, all.length ? 'No matches' : 'Nothing here yet'),
        h('p', null, all.length ? 'Try a different search or filter.' : 'Everything added from any device shows up here.')));
    } else {
      let lastDate = null; let dayBox = null;
      list.forEach((t) => {
        if (t.date !== lastDate) {
          lastDate = t.date;
          const dt = new Date(t.date + 'T12:00:00');
          const label = t.date === snap.today ? 'Today' : dt.toLocaleDateString(undefined, { weekday: 'long', month: 'short', day: 'numeric' });
          const day = list.filter((x) => x.date === t.date);
          body.append(h('div', { class: 'tx-day' }, h('span', null, label), h('span', { class: 'day-sums' },
            day.some((x) => x.income) ? moneyIn(sum(day, true)) : null, day.some((x) => !x.income) ? money(sum(day, false)) : null)));
          dayBox = h('div'); body.append(dayBox);
        }
        dayBox.append(txRow(t, true));
      });
    }
    root.append(h('div', { class: 'card' },
      h('div', { class: 'card-head' },
        h('div', { class: 'activity-total' }, onlyIncome ? moneyIn(got, 'big') : h('span', { class: 'big money' }, fmt(total)),
          got && !onlyIncome ? h('span', { class: 'came-in' }, moneyIn(got), ' came in') : null,
          h('span', { class: 'muted' }, plural(list.length, 'transaction') + (list.length !== all.length ? ' (filtered)' : '') + ' in ' + snap.monthLabel))),
      h('div', { class: 'filters' }, search, catSel, people), body));
    if (focused) { const n = $('#activitySearch'); n.focus(); n.setSelectionRange(caret, caret); }
  }

  // ───────────────────────── PLAN ─────────────────────────
  function renderPlan() {
    const root = $('#view-plan');
    root.replaceChildren();
    state.rowEls.clear();
    const snap = state.snap;
    if (!snap) return;
    state.planBuilt = true;
    if (snap.planError) {
      root.append(emptyState('hourglass', 'Waiting for Syncthing…',
        C.planFileName(state.month) + ' is still arriving or is damaged. This view reloads by itself, and nothing will overwrite the file.',
        [h('button', { class: 'btn', onclick: () => reload() }, ic('refresh', 16), 'Check again')]));
      return;
    }
    if (!state.draft) {
      root.append(emptyState('pie', 'Plan your first month',
        'Split your take-home pay into categories. Start with a common household set, or build your own. After this, every new month uses your plan automatically.',
        [h('button', { class: 'btn primary', onclick: () => createPlan('starter') }, ic('sparkles', 16), 'Starter categories'),
          h('button', { class: 'btn ghost', onclick: () => createPlan('blank') }, 'Blank plan')]));
      return;
    }
    if (snap.planInherited) root.append(inheritedNote(snap));
    const d = state.draft;

    const incomeInput = h('input', {
      id: 'incomeInput', value: centsToField(d.incomeCents), inputmode: 'decimal', autocomplete: 'off',
      oninput: (e) => {
        const c = parseMoneyField(e.target.value);
        if (c === null || c < 0) return;
        d.incomeCents = c;
        state.rowEls.forEach((r, id) => syncRowPct(id));
        markDirty();
      },
      onblur: (e) => { e.target.value = centsToField(d.incomeCents); }
    });
    const side = h('div', { class: 'plan-side' },
      h('div', { class: 'card' },
        h('label', { class: 'field-label', for: 'incomeInput' }, ic('wallet', 14), 'Monthly take-home income'),
        h('div', { class: 'money-input xl' }, h('span', null, '$'), incomeInput),
        h('div', { id: 'planDonut', style: { margin: '18px 0 6px' } }),
        h('div', { class: 'alloc-summary', id: 'planSummary' }),
        h('div', { class: 'legend', id: 'planLegend' })));

    const fixedCount = d.categories.filter((c) => c.fixed_recurring).length;
    const list = h('div', { class: 'card' },
      h('div', { class: 'card-head' },
        h('h3', null, ic('list', 16), 'Categories'),
        h('span', { class: 'save-state', id: 'saveState' }),
        h('span', { class: 'spacer' }),
        fixedCount ? h('button', { class: 'btn small', id: 'stampAll', title: 'Log every fixed bill not yet logged this month', onclick: stampAll }, ic('check', 14), 'Log bills') : null,
        h('button', { class: 'btn small primary', onclick: addCategory }, ic('plus', 14), 'Add category')),
      h('div', { class: 'cat-rows', id: 'catRows' }, d.categories.map((c, i) => buildRow(c, i))),
      h('div', { class: 'unalloc-row', id: 'unallocRow' }),
      h('div', { class: 'plan-hint' }, ic('info', 14), h('span', null,
        'Click a category’s icon to change its icon and colour. ', h('b', null, 'Rollover'), ' carries last month’s leftover (or overspend) forward. ',
        h('b', null, 'Fixed bill'), ' categories can be logged in one click each month, and duplicates from other devices are merged automatically.')));

    root.append(h('div', { class: 'plan-grid' }, side, list));
    updatePlanDerived();
    setSaveState(isDirty() ? 'dirty' : 'saved');
  }

  /** Builds one category row on the Plan screen (name, amount, percentage slider, rollover and fixed switches) and remembers its elements in state.rowEls. */
  function buildRow(c, index) {
    const d = state.draft;
    const snapCat = state.snap && state.snap.categories.find((x) => x.id === c.id);
    const iconKey = C.resolveIcon(c);
    const iconBtn = h('button', { class: 'chip-ic', style: { '--c': c.color }, title: 'Change icon and colour', onclick: () => openLook(c) }, ic(iconKey, 18));
    const amt = h('input', {
      value: centsToField(c.allocatedCents), inputmode: 'decimal', autocomplete: 'off', title: 'Allocated amount (math like 450+120 works)',
      oninput: (e) => {
        const v = parseMoneyField(e.target.value);
        if (v === null || v < 0) return;
        c.allocatedCents = v; syncRowPct(c.id); markDirty();
      },
      onblur: (e) => { e.target.value = centsToField(c.allocatedCents); }
    });
    const pctNum = h('input', {
      inputmode: 'decimal', autocomplete: 'off', title: 'Percent of income',
      oninput: (e) => {
        const p = parseFloat(e.target.value);
        if (!Number.isFinite(p) || p < 0) return;
        c.allocatedCents = Math.round((d.incomeCents * p) / 100);
        amt.value = centsToField(c.allocatedCents);
        setRange(range, Math.min(100, p));
        markDirty();
      },
      onblur: () => syncRowPct(c.id, true)
    });
    const range = h('input', {
      type: 'range', class: 'range', min: '0', max: '100', step: '0.5', title: 'Percent of income', style: { '--c': c.color },
      oninput: (e) => {
        const p = parseFloat(e.target.value);
        c.allocatedCents = Math.round((d.incomeCents * p) / 100);
        amt.value = centsToField(c.allocatedCents);
        pctNum.value = pctText(p);
        setRange(range, p);
        markDirty();
      }
    });
    const rollBtn = h('button', { class: 'toggle-pill', 'aria-pressed': String(!!c.rollover), title: 'Carry unused balance (or overspend) from last month',
      onclick: () => { c.rollover = !c.rollover; rollBtn.setAttribute('aria-pressed', String(c.rollover)); markDirty(); } }, ic('repeat', 13), 'Rollover');
    const fixBtn = h('button', { class: 'toggle-pill', 'aria-pressed': String(!!c.fixed_recurring), title: 'Fixed recurring bill: log it in one click each month',
      onclick: () => { c.fixed_recurring = !c.fixed_recurring; fixBtn.setAttribute('aria-pressed', String(c.fixed_recurring)); markDirty(); renderStamp(c.id); } }, ic('pin', 13), 'Fixed bill');
    const carry = h('span', { class: 'carry' });
    const stampSlot = h('span');
    const row = h('div', { class: 'cat-row', 'data-id': c.id },
      h('div', { class: 'cat-line' },
        iconBtn,
        h('input', {
          class: 'cat-name', value: c.name, maxlength: '60', title: 'Rename',
          oninput: (e) => { c.name = e.target.value; if (!c.icon) iconBtn.replaceChildren(ic(C.resolveIcon(c), 18)); markDirty(); },
          onblur: (e) => { if (!c.name.trim()) { c.name = 'Untitled'; e.target.value = c.name; markDirty(); } }
        }),
        h('div', { class: 'money-input cat-amt' }, h('span', null, '$'), amt),
        h('div', { class: 'money-input cat-pct' }, pctNum, h('span', null, '%')),
        h('div', { class: 'row-actions' },
          h('button', { class: 'icon-btn', title: 'Move up', disabled: index === 0, onclick: () => moveCategory(index, -1) }, ic('up', 15)),
          h('button', { class: 'icon-btn', title: 'Move down', disabled: index === d.categories.length - 1, onclick: () => moveCategory(index, 1) }, ic('downArrow', 15)),
          h('button', { class: 'icon-btn', title: 'Remove category', onclick: () => removeCategory(index) }, ic('trash', 15)))),
      h('div', { class: 'cat-line wrap' }, range, rollBtn, fixBtn, carry, stampSlot));
    state.rowEls.set(c.id, { row, amt, pctNum, range, carry, stampSlot, iconBtn, cat: c });
    syncRowPct(c.id, true);
    renderCarry(c.id, snapCat);
    renderStamp(c.id);
    return row;
  }

  /** Sets a slider's value and the CSS variable that colours its filled part. */
  function setRange(range, p) { range.value = String(p); range.style.setProperty('--p', p + '%'); }

  /** Updates a Plan row's percentage box and slider from its amount. */
  function syncRowPct(id, force) {
    const r = state.rowEls.get(id);
    if (!r) return;
    const inc = state.draft.incomeCents;
    const p = inc > 0 ? (r.cat.allocatedCents / inc) * 100 : 0;
    if (force || document.activeElement !== r.pctNum) r.pctNum.value = pctText(p);
    if (document.activeElement !== r.range) setRange(r.range, Math.min(100, p));
    r.range.disabled = inc <= 0;
    r.pctNum.disabled = inc <= 0;
  }

  /** Shows the carry-over line under a Plan row ("+$40 rolled over"). */
  function renderCarry(id, snapCat) {
    const r = state.rowEls.get(id);
    if (!r) return;
    r.carry.replaceChildren();
    r.carry.className = 'carry';
    if (snapCat && snapCat.rollover && snapCat.carry !== 0) {
      r.carry.classList.add(snapCat.carry > 0 ? 'pos' : 'neg');
      r.carry.append(ic('repeat', 12), money(snapCat.carry), ' carried');
      r.carry.title = 'Carried from last month: effective budget ' + fmt(snapCat.effective);
    }
  }

  /** Shows the "Log this bill" button, or "Logged", on a fixed category's Plan row. */
  function renderStamp(id) {
    const r = state.rowEls.get(id);
    if (!r) return;
    r.stampSlot.replaceChildren();
    if (!r.cat.fixed_recurring) return;
    const snapCat = state.snap && state.snap.categories.find((x) => x.id === id);
    if (snapCat && snapCat.fixedStamped) {
      r.stampSlot.append(h('button', { class: 'btn small stamp-btn done', disabled: true, title: 'Already logged this month' }, ic('checkCircle', 14), 'Logged'));
    } else {
      r.stampSlot.append(h('button', { class: 'btn small stamp-btn', title: 'Add this bill to this month’s spending', onclick: () => stampFixed(id) }, ic('check', 14), 'Log ', money(r.cat.allocatedCents)));
    }
  }

  /** Refreshes the carry-over and fixed-bill parts of every Plan row after new data arrives. */
  function updatePlanFromSnap() {
    state.rowEls.forEach((r, id) => {
      renderCarry(id, state.snap.categories.find((x) => x.id === id));
      renderStamp(id);
    });
  }

  /** Highlights a category's Plan row and its donut segment together. */
  function highlightCat(id) {
    state.rowEls.forEach((r, rid) => r.row.classList.toggle('hl', rid === id));
    document.querySelectorAll('#planDonut .donut-seg').forEach((el) => el.classList.toggle('hl', el.dataset.id === id));
  }

  /** Redraws everything on the Plan screen that's calculated from the draft: the donut, totals and the "left to assign" line. */
  function updatePlanDerived() {
    const d = state.draft;
    if (!d) return;
    const { segs, alloc, unalloc, total } = planSegments(d);
    const over = unalloc < 0;
    const rings = [{ radius: 104, thickness: 30, total, segments: segs }];
    if (over) rings.push({ radius: 126, thickness: 7, track: false, total: alloc, segments: [{ value: d.incomeCents, color: 'transparent' }, { id: '__over__', label: 'Over-allocated', value: -unalloc, color: C.OVER_COLOR }] });
    const center = over ? [fmtShort(-unalloc), 'over-allocated', true, true]
      : [d.incomeCents > 0 ? Math.round((alloc / d.incomeCents) * 100) + '%' : '—', 'of income planned', false, false];
    const donutEl = $('#planDonut');
    if (donutEl) donutEl.replaceChildren(donut(272, rings, center, highlightCat, (id) => {
      const r = state.rowEls.get(id);
      if (r) { r.amt.focus(); r.amt.select(); r.row.scrollIntoView({ block: 'nearest', behavior: 'smooth' }); }
    }));
    const sum = $('#planSummary');
    if (sum) sum.replaceChildren(
      stat('Planned', 'pie', money(alloc), '', d.incomeCents > 0 ? pctText((alloc / d.incomeCents) * 100) + '% of income' : ''),
      stat(over ? 'Over by' : 'Unallocated', over ? 'alert' : 'wallet', money(Math.abs(unalloc)), over ? 'bad' : (unalloc === 0 && d.incomeCents > 0 ? 'good' : ''),
        over ? 'reduce a category' : unalloc === 0 && d.incomeCents > 0 ? 'every dollar has a job' : 'still to assign'));
    const leg = $('#planLegend');
    if (leg) leg.replaceChildren(...d.categories.map((c) => h('span', null, h('span', { class: 'dot', style: { background: c.color } }), c.name)),
      ...(unalloc > 0 ? [h('span', null, h('span', { class: 'dot', style: { background: C.UNALLOCATED_COLOR } }), 'Unallocated')] : []));
    const ur = $('#unallocRow');
    if (ur) {
      ur.className = 'unalloc-row' + (over ? ' over' : '');
      ur.replaceChildren(ic(over ? 'alert' : 'wallet', 18),
        h('span', { class: 'grow' }, over ? 'Over-allocated: categories add up to more than income' : 'Unallocated'),
        money(Math.abs(unalloc)),
        h('span', { class: 'muted small' }, d.incomeCents > 0 ? pctText((Math.abs(unalloc) / d.incomeCents) * 100) + '%' : ''));
    }
  }

  /** Shows the Plan screen's "Saving…" / "Saved" / error indicator. */
  function setSaveState(kind, msg) {
    const el = $('#saveState');
    if (!el) return;
    el.className = 'save-state ' + kind;
    const text = kind === 'saving' ? 'Saving…' : kind === 'dirty' ? 'Unsaved changes' : kind === 'error' ? 'Save failed: ' + msg : 'Saved';
    el.replaceChildren(ic(kind === 'error' ? 'alert' : kind === 'saved' ? 'check' : 'clock', 13), text);
    el.title = 'plan-' + state.month + '.json';
  }

  /** Called on every Plan edit: redraws the totals and schedules a save 0.7 s after the last keystroke. */
  function markDirty() {
    state.draftVersion++;
    updatePlanDerived();
    setSaveState('dirty');
    clearTimeout(state.saveTimer);
    state.saveTimer = setTimeout(flushSave, 700);
  }

  /** Saves the Plan draft now, if it has unsaved changes. */
  async function flushSave() {
    clearTimeout(state.saveTimer);
    state.saveTimer = null;
    if (state.savePromise) await state.savePromise;
    if (!state.draft || !isDirty()) return;
    const version = state.draftVersion;
    const plan = clone(state.draft);
    setSaveState('saving');
    state.savePromise = (async () => {
      try {
        const wasInherited = state.snap && state.snap.month === plan.month && state.snap.planInherited;
        const snap = await api.savePlan(plan);
        state.savedVersion = version;
        if (wasInherited && !snap.planInherited) {
          const note = $('#planNote');
          if (note) note.remove();
          toast(snap.monthLabel.split(' ')[0] + ' now has its own plan', false, 'check');
        }
        if (snap.month === state.month) { state.snap = snap; updatePlanFromSnap(); renderJotCats(); renderBanners(); }
        setSaveState(isDirty() ? 'dirty' : 'saved');
      } catch (e) { setSaveState('error', e.message); }
    })();
    await state.savePromise;
    state.savePromise = null;
  }

  /** Explains a month that runs on an earlier month's plan, which is how new months work. */
  function inheritedNote(snap) {
    const from = C.monthLabel(snap.planSourceMonth);
    const name = snap.monthLabel.split(' ')[0];
    return h('div', { class: 'plan-note', id: 'planNote' }, ic('repeat', 16),
      h('span', null, h('b', null, 'Using your plan from ' + from + '.'),
        ' Change anything here and ' + name + ' keeps its own version, which later months then follow. Leave it alone and nothing changes.'));
  }

  /** Starts a plan for a month that has none: from the starter categories or empty. */
  async function createPlan(mode) {
    try {
      const snap = await api.createPlan(state.month, mode);
      state.draft = null; state.draftVersion = state.savedVersion = 0;
      applySnapshot(snap);
      renderPlan();
      toast('Plan created', false, 'sparkles');
    } catch (e) { toast(e.message, true); }
  }

  /** Adds a new category to the Plan draft. */
  function addCategory() {
    const d = state.draft;
    const used = d.categories.map((c) => c.color);
    const color = C.PALETTE.find((p) => used.indexOf(p) === -1) || C.PALETTE[d.categories.length % C.PALETTE.length];
    const cat = { id: C.newCategoryId('New category', d.categories.map((c) => c.id)), name: 'New category', color, icon: '', allocatedCents: 0, rollover: false, fixed_recurring: false };
    d.categories.push(cat);
    markDirty();
    renderPlan();
    const r = state.rowEls.get(cat.id);
    if (r) { const n = r.row.querySelector('.cat-name'); n.focus(); n.select(); r.row.scrollIntoView({ block: 'nearest' }); }
  }

  /** Moves a category up or down in the plan. */
  function moveCategory(i, delta) {
    const arr = state.draft.categories;
    const j = i + delta;
    if (j < 0 || j >= arr.length) return;
    const t = arr[i]; arr[i] = arr[j]; arr[j] = t;
    markDirty();
    renderPlan();
  }

  /** Removes a category from the plan, after asking if it has spending. */
  async function removeCategory(i) {
    const cat = state.draft.categories[i];
    const used = state.snap.transactions.filter((t) => t.cat_id === cat.id).length;
    const msg = used ? plural(used, 'transaction') + ' this month use “' + cat.name + '”. They’ll stay, shown as Uncategorized.' : '“' + cat.name + '” has no spending this month.';
    if (!(await confirmBox('Remove ' + cat.name + '?', msg, 'Remove', true, 'trash'))) return;
    state.draft.categories.splice(i, 1);
    markDirty();
    renderPlan();
  }

  /** Logs one fixed bill for the month with one tap. */
  async function stampFixed(id) {
    await flushSave();
    try {
      const snap = await api.stampFixed(state.month, id);
      applySnapshot(snap);
      const cat = snap.categories.find((c) => c.id === id);
      toast('Logged ' + (state.privacy ? cat.name : fmt(cat.allocated) + ' for ' + cat.name), false, 'checkCircle', snap.stamped ? { kind: 'add', items: [snap.stamped] } : null);
    } catch (e) { toast(e.message, true); }
  }

  /** Logs every fixed bill that hasn't been logged yet. */
  async function stampAll() {
    await flushSave();
    const todo = state.snap.categories.filter((c) => c.fixed_recurring && !c.fixedStamped && c.allocated > 0);
    if (!todo.length) { toast('All fixed bills are already logged for ' + C.monthLabel(state.month), false, 'check'); return; }
    let snap = state.snap;
    const stamped = [];
    try {
      for (const c of todo) { snap = await api.stampFixed(state.month, c.id); if (snap.stamped) stamped.push(snap.stamped); }
      applySnapshot(snap);
      toast('Logged ' + plural(todo.length, 'fixed bill'), false, 'checkCircle', stamped.length ? { kind: 'add', items: stamped } : null);
    } catch (e) { toast(e.message, true); reload(); }
  }

  // icon & colour picker
  function openLook(cat) {
    const dlg = $('#lookDialog');
    const draw = () => {
      const key = C.resolveIcon(cat);
      $('#lookPreview').replaceChildren(chip(key, cat.color, 'lg'));
      $('#lookTitle').textContent = cat.name;
      $('#lookSub').textContent = cat.icon ? 'Custom icon' : 'Icon picked automatically from the name';
      $('#lookColors').replaceChildren(
        ...C.PALETTE.map((c) => h('button', { class: c.toUpperCase() === cat.color.toUpperCase() ? 'sel' : '', style: { background: c }, title: c,
          onclick: () => { cat.color = c; changed(); } })),
        h('label', { title: 'Custom colour' }, ic('palette', 15),
          h('input', { type: 'color', value: cat.color, oninput: (e) => { cat.color = e.target.value.toUpperCase(); changed(); } })));
      $('#lookIcons').replaceChildren(...IC.CATEGORY_KEYS.map((k) => h('button', {
        class: k === key ? 'sel' : '', style: { '--c': cat.color }, title: k, onclick: () => { cat.icon = k; changed(); }
      }, ic(k, 20))));
    };
    const changed = () => {
      draw();
      const r = state.rowEls.get(cat.id);
      if (r) { r.iconBtn.style.setProperty('--c', cat.color); r.iconBtn.replaceChildren(ic(C.resolveIcon(cat), 18)); r.range.style.setProperty('--c', cat.color); }
      markDirty();
    };
    $('#lookAuto').onclick = () => { cat.icon = ''; changed(); };
    $('#lookDone').onclick = () => dlg.close();
    draw();
    dlg.showModal();
  }

  // ───────────────────────── dialogs ─────────────────────────
  function confirmBox(title, message, okLabel, danger, icon, warning) {
    return new Promise((resolve) => {
      const dlg = $('#confirmDialog');
      $('#confirmTitle').textContent = title;
      $('#confirmMsg').replaceChildren(message);
      const warn = $('#confirmWarn');
      warn.hidden = !warning;
      warn.replaceChildren(...(warning ? [ic('alert', 16), h('span', null, warning)] : []));
      const icEl = $('#confirmIc');
      icEl.className = 'dialog-ic' + (danger ? ' danger' : '');
      icEl.replaceChildren(ic(icon || (danger ? 'trash' : 'info'), 18));
      const ok = $('#confirmOk');
      ok.textContent = okLabel || 'OK';
      ok.className = 'btn ' + (danger ? 'danger' : 'primary');
      const done = (v) => { dlg.close(); ok.onclick = null; $('#confirmCancel').onclick = null; resolve(v); };
      ok.onclick = () => done(true);
      $('#confirmCancel').onclick = () => done(false);
      dlg.oncancel = (e) => { e.preventDefault(); done(false); };
      dlg.showModal();
      // For anything destructive, the safe choice has focus, so a stray Enter doesn't delete.
      (danger ? $('#confirmCancel') : ok).focus();
    });
  }

  /** Opens the edit dialog for a transaction. */
  function openEdit(t) {
    state.editing = t;
    state.editCat = t.cat_id;
    $('#editTitle').textContent = t.income ? 'Edit income' : 'Edit transaction';
    $('#editCatField').hidden = !!t.income;
    $('#editWhoLabel').textContent = t.income ? 'Who received it' : 'Who spent it';
    $('#editAmount').value = centsToField(t.amountCents);
    $('#editNote').value = t.note || '';
    $('#editDate').value = t.date;
    const cats = (state.snap.plan ? state.snap.categories : state.snap.jotCategories).map((c) => ({ id: c.id, name: c.name, color: c.color, icon: c.icon }));
    if (!cats.some((c) => c.id === t.cat_id)) cats.push({ id: t.cat_id, name: t.catName + ' (not in plan)', color: t.catColor, icon: t.catIcon });
    const box = $('#editCats');
    const draw = () => box.replaceChildren(...cats.map((c) => h('button', {
      type: 'button', class: c.id === state.editCat ? 'sel' : '', style: { '--c': c.color },
      onclick: () => { state.editCat = c.id; draw(); }
    }, chip(c.icon, c.color, 'sm'), c.name)));
    draw();
    state.editWho = t.author || state.config.author;
    const names = peopleList();
    if (names.indexOf(state.editWho) === -1) names.push(state.editWho);
    const drawWho = () => $('#editWho').replaceChildren(personChips(names, state.editWho, (n) => { state.editWho = n; drawWho(); }));
    drawWho();
    $('#editWhoField').hidden = names.length < 2;
    const mv = () => {
      const d = $('#editDate').value;
      const moving = C.isValidDate(d) && C.monthOfDate(d) !== C.monthOfDate(t.date);
      $('#editMove').hidden = !moving;
      if (moving) $('#editMove').textContent = 'This will move it to ' + C.monthLabel(C.monthOfDate(d)) + '.';
    };
    $('#editDate').oninput = mv; mv();
    $('#editError').hidden = true;
    $('#editDialog').showModal();
    $('#editAmount').focus();
    $('#editAmount').select();
  }

  /** Saves the edit dialog. */
  async function submitEdit(e) {
    e.preventDefault();
    const t = state.editing;
    if (!t) return;
    const cents = parseMoneyField($('#editAmount').value);
    const date = $('#editDate').value;
    const err = $('#editError');
    if (cents === null || cents === 0) { err.textContent = 'Enter a non-zero amount'; err.hidden = false; return; }
    if (t.income && cents < 0) { err.textContent = 'Income has to be more than zero'; err.hidden = false; return; }
    if (!C.isValidDate(date)) { err.textContent = 'Pick a valid date'; err.hidden = false; return; }
    try {
      const res = await api.editTx({ target_id: t.id, original_date: t.date, original_author: t.author, date, cat_id: state.editCat, amountCents: cents, note: $('#editNote').value, author: state.editWho, before: t, income: t.income });
      $('#editDialog').close();
      state.editing = null;
      toast(C.monthOfDate(date) !== C.monthOfDate(t.date) ? 'Moved to ' + C.monthLabel(C.monthOfDate(date)) : 'Changes saved', false, 'check', res.undo);
      await reload();
    } catch (ex) { err.textContent = ex.message; err.hidden = false; }
  }

  /** Asks for confirmation, then deletes a transaction (with Undo offered afterwards). */
  async function deleteTx(t) {
    const when = new Date(t.date + 'T12:00:00').toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' });
    const summary = h('div', null,
      'This will delete:',
      h('div', { class: 'tx-summary' },
        chip(t.catIcon, t.catColor, 34),
        h('div', { class: 'tx-main' },
          h('b', null, t.note || t.catName),
          h('span', null, (t.note ? t.catName + ' · ' : '') + when + (t.author ? ' · added by ' + t.author : ''))),
        h('span', { class: 'amt money' }, state.privacy ? '•••' : (t.income ? '+' : '') + fmt(t.amountCents))));
    const what = t.income ? 'income' : 'transaction';
    const ok = await confirmBox('Delete this ' + what + '?', summary, 'Delete ' + what, true, 'trash',
      'It will be removed on every device that shares this budget. You can undo it for a few seconds afterwards.');
    if (!ok) return false;
    try {
      const res = await api.deleteTx(t.id, t.date, t);
      toast(t.income ? 'Income deleted' : 'Transaction deleted', false, 'trash', res.undo);
      await reload();
      return true;
    } catch (e) { toast(e.message, true); return false; }
  }

  // ───────────────────────── SETTINGS ─────────────────────────
  function renderSettings() {
    const root = $('#view-settings');
    root.replaceChildren();
    const cfg = state.config;
    const snap = state.snap;
    const authorInput = h('input', { class: 'input', value: cfg.author, maxlength: '24', style: { maxWidth: '240px' } });
    const ownFile = C.txFileName(cfg.deviceId, state.month);
    const personInput = h('input', { class: 'input', placeholder: 'Name', maxlength: '24', style: { maxWidth: '200px' }, onkeydown: (e) => { if (e.key === 'Enter') addPersonFromSettings(); } });
    const addPersonFromSettings = () => {
      try { api.addPerson(personInput.value); renderSettings(); renderJot(); } catch (e) { toast(e.message, true); }
    };
    const row = (icon, title, sub, content) => h('div', { class: 'set-row' }, h('span', { class: 'chip-ic', style: { '--c': '#7C8CFF' } }, ic(icon, 18)),
      h('div', { class: 'lbl' }, title, sub ? h('small', null, sub) : null), h('div', null, content));
    root.append(h('div', { class: 'settings' },
      h('div', { class: 'card' },
        row('folder', 'Budget folder', 'The Syncthing folder shared by every device.',
          h('div', null, h('div', { class: 'folder-pill', style: { marginTop: 0 } }, ic('folder', 16), cfg.folderName),
            h('div', { class: 'inline', style: { marginTop: '10px' } }, h('button', { class: 'btn small', onclick: changeFolder }, ic('folderOpen', 14), 'Change folder…')))),
        row('user', 'Your name', 'Shown next to everything you add from this browser.',
          h('div', { class: 'inline' }, authorInput,
            h('button', { class: 'btn small primary', onclick: async () => {
              try { state.config = await api.setAuthor(authorInput.value); renderChrome(); renderJot(); toast('Name updated', false, 'user'); } catch (e) { toast(e.message, true); }
            } }, 'Save'))),
        row('users', 'People', 'Everyone you can log spending for. Anyone who has logged something appears here on their own.',
          h('div', null,
            h('div', { class: 'people wrap' }, peopleList().map((n) => {
              const local = api.getPeople().indexOf(n) !== -1 && !(snap && snap.people.indexOf(n) !== -1) && n !== cfg.author;
              return h('span', { class: 'person static' }, avatar(n, true), n === cfg.author ? n + ' (you)' : n,
                local ? h('button', { class: 'x', title: 'Remove ' + n, onclick: () => { api.removePerson(n); renderSettings(); renderJot(); } }, ic('x', 12)) : null);
            })),
            h('div', { class: 'inline', style: { marginTop: '10px' } }, personInput,
              h('button', { class: 'btn small', onclick: addPersonFromSettings }, ic('userPlus', 14), 'Add person')))),
        row('laptop', 'Devices', 'Each device writes only its own log, so two devices never edit the same file and Syncthing never has to merge anything.',
          h('div', { id: 'devicesBox' }, h('code', null, cfg.deviceId), h('div', { class: 'muted small', style: { marginTop: '6px' } }, 'This device · writes to ', h('code', null, ownFile)),
            h('div', { class: 'muted small', style: { marginTop: '10px' } }, 'Looking at the folder…'))),
        row('sheet', 'Export', 'CSV files that open in Excel, Google Sheets, Numbers or LibreOffice. Amounts are plain numbers, so they add up.',
          h('div', { class: 'export-grid' },
            h('button', { class: 'btn small', id: 'exportMonth', onclick: () => downloadCsv('month', state.month) }, ic('download', 14), C.monthLabel(state.month) + ' transactions'),
            h('button', { class: 'btn small', id: 'exportYearTx', onclick: () => downloadCsv('year', state.month) }, ic('download', 14), state.month.slice(0, 4) + ' transactions'),
            h('button', { class: 'btn small', id: 'exportSummary', onclick: () => downloadCsv('summary', state.month) }, ic('sheet', 14), state.month.slice(0, 4) + ' by category and month'),
            h('button', { class: 'btn small', id: 'exportAll', onclick: () => downloadCsv('all', state.month) }, ic('download', 14), 'Everything'))),
        row('archive', 'Backup', 'Syncthing copies changes everywhere, including mistakes, so it isn’t a backup. Save a copy of the folder now and then.',
          h('div', null,
            h('div', { class: 'export-grid' },
              h('button', { class: 'btn small', id: 'backupNow', onclick: backupNow }, ic('download', 14), 'Back up now'),
              h('button', { class: 'btn small', id: 'restoreBtn', onclick: () => $('#restoreFile').click() }, ic('upload', 14), 'Restore from a backup'),
              h('input', { type: 'file', id: 'restoreFile', accept: '.zip,application/zip', hidden: true, onchange: (e) => { const f = e.target.files[0]; e.target.value = ''; if (f) restoreFrom(f); } })),
            h('div', { class: 'muted small', style: { marginTop: '8px', lineHeight: '1.5' } }, 'A backup is one zip with every plan and log. Restoring only puts back what’s missing; it never changes or removes what’s in the folder now.'))),
        row('lock', 'Privacy', null,
          h('div', { class: 'muted', style: { lineHeight: '1.55' } }, 'Epoch runs entirely in this browser tab and is forbidden from making network requests. There’s no account, no telemetry and no cloud. Your data is plain JSON in your folder, readable by any text editor.')),
        row('heart', 'Support Epoch', 'Version ' + cfg.version,
          h('div', null,
            h('div', { class: 'muted', style: { lineHeight: '1.55' } }, 'Epoch is free and open source. If it helps your household, you can buy me a coffee on Ko-fi.'),
            h('div', { style: { display: 'flex', gap: '8px', marginTop: '12px', flexWrap: 'wrap' } },
              h('a', { class: 'btn', href: 'https://ko-fi.com/lionblaze55', target: '_blank', rel: 'noopener' }, ic('coffee', 16), 'Ko-fi'),
              h('a', { class: 'btn', href: 'https://lionblaze55.github.io/epoch/wiki/', target: '_blank', rel: 'noopener' }, ic('book', 16), 'Help & wiki')))))));
    renderDevices();
  }

  // ───────────────────────── backup & restore ─────────────────────────
  function saveBlob(bytes, type, fileName) {
    const url = URL.createObjectURL(new Blob([bytes], { type: type }));
    const a = h('a', { href: url, download: fileName, hidden: true });
    document.body.append(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  }

  /** Settings → Backup → Back up now: downloads the folder as a zip. */
  async function backupNow() {
    try {
      await flushSave();
      const b = await api.backup();
      if (!b.files) { toast('There’s nothing in the folder to back up yet', true); return; }
      saveBlob(b.bytes, 'application/zip', b.fileName);
      toast('Saved ' + b.fileName + ' (' + plural(b.files, 'file') + ')', false, 'archive');
    } catch (e) { toast(e.message, true); }
  }

  /** Settings → Backup → Restore: reads a zip, says what's missing, and restores it after confirmation. */
  async function restoreFrom(file) {
    try {
      const plan = await api.previewRestore(new Uint8Array(await file.arrayBuffer()));
      if (!plan.entries && !plan.plans.length) { toast('Nothing to restore: everything in that backup is already in the folder', false, 'checkCircle'); return; }
      const what = [plan.entries ? plural(plan.entries, 'missing entry') : null, plan.plans.length ? plural(plan.plans.length, 'missing plan') : null].filter(Boolean).join(' and ');
      const msg = file.name + ' has ' + what + '. Entries go into this device’s logs' + (plan.plans.length ? ', and plans come back for ' + plan.plans.map((p) => C.monthLabel(C.parsePlanFileName(p.name).month)).join(', ') : '') + '. Nothing that’s in the folder now is changed or removed.';
      if (!(await confirmBox('Restore from this backup?', msg, 'Restore', false, 'upload'))) return;
      await api.applyRestore(plan);
      toast('Restored ' + what.replace(/missing /g, ''), false, 'upload');
      await reload();
      renderDevices();
    } catch (e) { toast('Couldn’t restore: ' + e.message, true); }
  }

  // ───────────────────────── devices ─────────────────────────
  const OLD_DEVICE_DAYS = 30;
  const isOldDevice = (d) => !d.isThis && Date.now() - d.lastMillis >= OLD_DEVICE_DAYS * 86400000;
  /** "Last used Dec 14, 2026 (9 days ago)" for a device. */
  function lastUsedText(d) {
    if (!d.lastMillis) return 'never used';
    const days = Math.floor((Date.now() - d.lastMillis) / 86400000);
    const ago = days <= 0 ? 'today' : days === 1 ? 'yesterday' : days < 60 ? days + ' days ago' : Math.floor(days / 30) + ' months ago';
    return 'Last used ' + new Date(d.lastMillis).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' }) + ' (' + ago + ')';
  }
  const monthsText = (d) => !d.months.length ? 'no logs yet' : d.months.length === 1 ? C.monthLabel(d.months[0])
    : C.monthLabel(d.months[0]) + ' to ' + C.monthLabel(d.months[d.months.length - 1]);

  /** Fills Settings → Devices: this device, then the others, with when each was last used. */
  async function renderDevices() {
    const box = $('#devicesBox');
    if (!box) return;
    let list;
    try { list = await api.devices(); } catch (e) { toast(e.message, true); return; }
    const cfg = state.config;
    const me = list.find((d) => d.isThis);
    const others = list.filter((d) => !d.isThis);
    const old = others.filter(isOldDevice);
    box.replaceChildren(
      h('code', null, cfg.deviceId),
      h('div', { class: 'muted small', style: { marginTop: '6px' } }, 'This device · writes to ', h('code', null, C.txFileName(cfg.deviceId, state.month)),
        me && me.entries ? ' · ' + plural(me.entries, 'entry') + ' · ' + monthsText(me) : ''),
      others.length ? h('div', { class: 'device-list' },
        others.map((d) => h('div', { class: 'device', 'data-device': d.device },
          h('div', { class: 'device-top' }, ic(d.device.indexOf('android') === 0 ? 'phone' : 'laptop', 15), h('code', null, d.device),
            isOldDevice(d) ? h('span', { class: 'pill' }, 'Not used lately') : null),
          h('div', null, lastUsedText(d)),
          h('div', { class: 'muted small' }, [plural(d.entries, 'entry'), d.authors.length ? 'by ' + d.authors.join(', ') : null, monthsText(d), plural(d.files.length, 'file')].filter(Boolean).join(' · ')),
          h('button', { class: 'btn small', onclick: () => moveDevices([d]) }, ic('files', 14), 'Move into this device')))) :
        h('div', { class: 'muted small', style: { marginTop: '10px' } }, 'No other devices have written to this folder.'),
      old.length >= 2 ? h('button', { class: 'btn small', id: 'tidyOld', style: { marginTop: '10px' }, onclick: () => moveDevices(old) }, ic('files', 14), 'Tidy up ' + old.length + ' devices not used in ' + OLD_DEVICE_DAYS + ' days') : null,
      others.length ? h('div', { class: 'muted small', style: { marginTop: '10px', lineHeight: '1.5' } },
        'Clearing this browser’s data or reinstalling the app starts a new device, so old ones can pile up. Moving one copies its entries into this device’s log, then removes its files. Your budget doesn’t change.') : null);
  }

  /** Settings → Devices: moves old devices' entries into this device after confirmation. */
  async function moveDevices(list) {
    const entries = list.reduce((a, d) => a + d.entries, 0);
    const files = list.reduce((a, d) => a + d.files.length, 0);
    const recent = list.filter((d) => !isOldDevice(d));
    const bad = list.reduce((a, d) => a + d.malformed, 0);
    const title = list.length === 1 ? 'Move ' + list[0].device + ' into this device?' : 'Move ' + list.length + ' old devices into this device?';
    const msg = 'Copies ' + plural(entries, 'entry') + ' into this device’s logs, checks they’re all there, then deletes ' + plural(files, 'file') + '. Every expense, edit and delete stays in your budget.' +
      (bad ? ' ' + plural(bad, 'unreadable line') + ' will be left out; they never counted toward the budget.' : '');
    const warn = recent.length ? recent.map((d) => d.device).join(', ') + ' was used in the last ' + OLD_DEVICE_DAYS + ' days. Only move a device you’ve stopped using. If it’s still in use nothing is lost, but it will just start a new file.' : null;
    if (!(await confirmBox(title, msg, 'Move', false, 'files', warn))) return;
    let moved = 0, removed = 0;
    try {
      for (const d of list) { const r = await api.absorbDevice(d.device); moved += r.moved; removed += r.files; }
      toast('Moved ' + plural(moved, 'entry') + ' into this device and removed ' + plural(removed, 'old file'), false, 'files');
    } catch (e) { toast('Stopped: ' + e.message, true); }
    await reload();
    renderDevices();
  }

  /** Settings → Folder: picks a different budget folder after confirmation. */
  async function changeFolder() {
    try {
      const r = await api.chooseFolder();
      if (!r) return;
      if (r.error) { toast(r.error, true); return; }
      if (!(await confirmBox('Switch budget folder?', 'Switch to “' + r.dir + '”. It has ' + plural(r.planFiles, 'plan file') + ' and ' + plural(r.txFiles, 'transaction log') + '.', 'Switch', false, 'folderOpen'))) return;
      await flushSave();
      state.config = await api.completeSetup(null, state.config.author);
      state.draft = null; state.planBuilt = false; state.draftVersion = state.savedVersion = 0;
      await reload();
      renderSettings();
      toast('Budget folder changed', false, 'folder');
    } catch (e) { toast(e.message, true); }
  }

  // ───────────────────────── QUICK ADD ─────────────────────────
  function renderJot() {
    const j = $('#jot');
    j.replaceChildren(
      h('div', { class: 'jot-head' }, h('h3', null, ic('zap', 18), 'Quick add'), h('span', { class: 'spacer' }), h('div', { class: 'who-wrap', id: 'jotWho' })),
      h('div', { class: 'jot-display', id: 'jotDisplay', title: 'Type numbers and + − × ÷, Enter to save' },
        h('div', { class: 'jot-top' },
          h('div', { class: 'seg', id: 'jotKind', title: 'Income is money that came in, like a gift or a side job. It needs no category.' },
            h('button', { type: 'button', id: 'jotExpense', onclick: () => setJotIncome(false) }, 'Expense'),
            h('button', { type: 'button', id: 'jotIncome', onclick: () => setJotIncome(true) }, 'Income')),
          h('div', { class: 'jot-expr', id: 'jotExpr' })),
        h('div', { class: 'jot-result', id: 'jotResult' }),
        h('div', { class: 'jot-cat-line', id: 'jotCatLine' })),
      h('div', { class: 'jot-section' }, h('span', { id: 'jotSection' }, 'Category'), h('button', { class: 'link', id: 'jotBills', hidden: true })),
      h('div', { class: 'jot-cats', id: 'jotCats' }),
      h('div', { class: 'jot-row' },
        h('input', { class: 'input', id: 'jotNote', placeholder: 'Note (optional)', maxlength: '200', value: state.jot.note, oninput: (e) => { state.jot.note = e.target.value; if (state.jot.income) renderJotCats(); }, onkeydown: (e) => { if (e.key === 'Enter') { e.preventDefault(); saveJot(); } } }),
        h('input', { class: 'input', id: 'jotDate', type: 'date', value: state.jot.date, oninput: (e) => { state.jot.date = e.target.value; } })),
      h('div', { class: 'keypad' },
        ['7', '8', '9', '÷', '4', '5', '6', '×', '1', '2', '3', '−', '.', '0', '⌫', '+', 'C', '(', ')', '00'].map((k) =>
          h('button', { class: 'key' + (OPS.includes(k) ? ' op' : '') + (['⌫', 'C', '(', ')', '00'].includes(k) ? ' fn' : ''), title: k === '⌫' ? 'Backspace' : k === 'C' ? 'Clear' : null, onclick: () => jotKey(k) },
            k === '⌫' ? ic('backspace', 20) : k))),
      h('button', { class: 'btn primary jot-save', id: 'jotSave', onclick: saveJot }, ic('check', 20), h('span', { id: 'jotSaveLabel' }, 'Add expense')),
      h('div', { class: 'jot-flash', id: 'jotFlash' }),
      h('div', { class: 'jot-hint' }, 'Type anywhere: ', h('kbd', null, '0–9'), ' ', h('kbd', null, '+ − * /'), ' then ', h('kbd', null, 'Enter')));
    renderJotDisplay();
    renderJotCats();
    renderJotWho();
  }

  /** Switches Quick add between Expense and Income. The amount, note and date stay as they are. */
  function setJotIncome(on) {
    state.jot.income = on;
    clearJotError();
    renderJotDisplay(); renderJotCats();
  }

  /**
   * The avatar at the top right of Quick add shows who new spending is logged for. Click it to switch to
   * someone else in the household (it stays switched until you switch back), or to add a person.
   */
  function renderJotWho() {
    const box = $('#jotWho');
    if (!box) return;
    const me = state.config.author;
    const acting = state.actingAs || me;
    const names = peopleList();
    if (names.indexOf(acting) === -1) names.push(acting);
    const pick = (n) => {
      state.actingAs = n === me ? '' : n; state.whoMenu = false;
      renderJotWho(); renderJotDisplay();
      toast(n === me ? 'Logging as yourself' : 'Logging for ' + n + ' until you switch back', false, 'users');
    };
    const btn = h('button', { type: 'button', class: 'who-switch' + (state.actingAs ? ' other' : ''), id: 'whoSwitch', title: 'Who this is for',
      onclick: (e) => { e.stopPropagation(); state.whoMenu = !state.whoMenu; renderJotWho(); } },
      state.actingAs ? h('span', null, 'for ' + acting) : h('span', null, acting), avatar(acting, true), ic('down', 14));
    box.replaceChildren(btn);
    if (!state.whoMenu) return;
    const input = h('input', { class: 'input', placeholder: 'Add a person…', maxlength: '24', id: 'whoNew',
      onclick: (e) => e.stopPropagation(),
      onkeydown: (e) => {
        e.stopPropagation();
        if (e.key === 'Enter' && input.value.trim()) { e.preventDefault(); try { pick(api.addPerson(input.value)); } catch (ex) { toast(ex.message, true); } }
        else if (e.key === 'Escape') { state.whoMenu = false; renderJotWho(); }
      } });
    box.append(h('div', { class: 'who-menu', id: 'whoMenu', onclick: (e) => e.stopPropagation() },
      h('div', { class: 'who-menu-title' }, 'Logging for'),
      names.map((n) => h('button', { type: 'button', class: 'who-item' + (n === acting ? ' sel' : ''), onclick: () => pick(n) },
        avatar(n, true), h('span', null, n === me ? n + ' (you)' : n), n === acting ? ic('check', 14) : null)),
      h('div', { class: 'who-new' }, ic('userPlus', 15), input)));
  }

  /** Draws the Quick add display: what's typed and its running total. */
  function renderJotDisplay() {
    const e = state.jot.expr;
    const v = C.evalExpression(e);
    const hasOp = /[+−×÷()]/.test(e.replace(/^−/, ''));
    const income = state.jot.income;
    $('#jotExpense').classList.toggle('active', !income);
    $('#jotIncome').classList.toggle('active', income);
    $('#jotExpr').textContent = hasOp ? e : '';
    const res = $('#jotResult');
    res.className = 'jot-result num' + (!e || v === null ? ' dim' : '') + (v !== null && (v < 0) !== income ? ' refund' : '');
    res.textContent = e ? (v === null ? e : (income && v > 0 ? '+' : '') + fmt(C.toCents(v))) : '$0.00';
    const cat = state.snap && state.snap.jotCategories.find((c) => c.id === state.jot.catId);
    const line = $('#jotCatLine');
    line.replaceChildren();
    if (income) {
      line.append(chip(C.INCOME_ICON, C.INCOME_COLOR, 'sm'), 'Income', h('span', { class: 'left' }, '· no category needed'));
      $('#jotSaveLabel').textContent = 'Add income' + (state.actingAs ? ' for ' + state.actingAs : '');
      return;
    }
    const cv = cat && state.snap.plan ? state.snap.categories.find((c) => c.id === cat.id) : null;
    if (cat) line.append(chip(cat.icon, cat.color, 'sm'), cat.name,
      cv ? h('span', { class: 'left money' + (cv.remaining < 0 ? ' neg' : '') }, '· ' + (cv.remaining < 0 ? fmtShort(-cv.remaining) + ' over' : fmtShort(cv.remaining) + ' left')) : null);
    else line.append(h('span', { style: { color: 'var(--faint)' } }, 'Pick a category below'));
    $('#jotSaveLabel').textContent = (v !== null && v < 0 ? 'Add refund' : 'Add expense') + (state.actingAs ? ' for ' + state.actingAs : '');
  }

  /** Draws the Quick add category tiles and the folded-away fixed bills. */
  function renderJotCats() {
    const box = $('#jotCats');
    if (!box || !state.snap) return;
    const snap = state.snap;
    const cats = snap.jotCategories;
    box.replaceChildren();
    const bills = $('#jotBills');
    $('#jotSection').textContent = state.jot.income ? 'Where from? (optional)' : 'Category';
    if (state.jot.income) { bills.hidden = true; renderJotSources(box); return; }
    if (!cats.length) {
      if (bills) bills.hidden = true;
      box.append(h('div', { class: 'jot-empty' }, 'No categories yet. ', h('button', { class: 'btn small', onclick: () => setView('plan') }, 'Make a plan')));
      return;
    }
    if (state.jot.catId && !cats.some((c) => c.id === state.jot.catId)) state.jot.catId = null;
    // Everyday categories come first. Fixed bills are normally logged from Plan or Insights with one tap,
    // so they stay folded away here unless asked for (or one is already picked).
    const fixedIds = new Set(snap.plan ? snap.categories.filter((c) => c.fixed_recurring).map((c) => c.id) : []);
    const everyday = cats.filter((c) => !fixedIds.has(c.id));
    const fixed = cats.filter((c) => fixedIds.has(c.id));
    const foldable = everyday.length > 0 && fixed.length > 0;
    const open = !foldable || state.jot.showBills || fixedIds.has(state.jot.catId);
    if (bills) {
      bills.hidden = !foldable;
      bills.textContent = open ? 'Hide bills' : 'Show ' + plural(fixed.length, 'bill');
      bills.onclick = () => { state.jot.showBills = !open; if (open && fixedIds.has(state.jot.catId)) state.jot.catId = null; renderJotCats(); renderJotDisplay(); };
    }
    // How much of the category is used: its colour, or red once it's over.
    const byId = new Map(snap.plan ? snap.categories.map((c) => [c.id, c]) : []);
    const usedBar = (id) => {
      const v = byId.get(id);
      if (!v) return null;
      const frac = v.effective > 0 ? Math.min(1, Math.max(0, v.spent / v.effective)) : (v.spent > 0 ? 1 : 0);
      return h('span', { class: 'mini' }, h('i', { class: v.remaining < 0 ? 'over' : '', style: { width: (frac * 100) + '%' } }));
    };
    (open ? everyday.concat(fixed) : everyday).forEach((c) => {
      box.append(h('button', {
        class: 'jot-cat' + (state.jot.catId === c.id ? ' sel' : ''), style: { '--c': c.color }, title: c.name,
        onclick: () => { state.jot.catId = state.jot.catId === c.id ? null : c.id; clearJotError(); renderJotCats(); renderJotDisplay(); }
      }, chip(c.icon, c.color, 'sm'), h('span', { class: 'nm' }, c.name), usedBar(c.id)));
    });
  }

  /** With Income on: optional one-tap sources in place of the categories. Tapping one just fills in the note. */
  function renderJotSources(box) {
    const cur = C.incomeSource(state.jot.note);
    C.INCOME_SOURCES.forEach((src) => {
      const on = cur === src.label;
      box.append(h('button', { type: 'button', class: 'jot-cat source' + (on ? ' sel' : ''), 'aria-pressed': String(on), style: { '--c': C.INCOME_COLOR },
        onclick: () => { state.jot.note = C.toggleIncomeSource(state.jot.note, src.label); $('#jotNote').value = state.jot.note; renderJotCats(); }
      }, chip(src.icon, C.INCOME_COLOR, 'sm'), h('span', { class: 'nm' }, src.label)));
    });
    box.append(h('p', { class: 'jot-note' }, 'Extra money on top of your planned income. It doesn’t change your budget, and shows up in Insights and Activity.'));
  }

  /** Handles one keypad key for Quick add, applying the typing rules (no two operators in a row, one decimal point per number, and so on). */
  function jotKey(k) {
    let e = state.jot.expr;
    const last = e.slice(-1);
    const seg = e.split(/[+−×÷()]/).pop();
    if (k === 'C') e = '';
    else if (k === '⌫') e = e.slice(0, -1);
    else if (OPS.includes(k)) {
      if (!e || last === '(') { if (k === '−') e += k; }
      else if (OPS.includes(last)) e = e.slice(0, -1) + k;
      else e += k;
    } else if (k === '.') {
      if (!seg.includes('.') && last !== ')') e += seg ? '.' : '0.';
    } else if (k === '(') {
      if (!e || OPS.includes(last) || last === '(') e += k;
    } else if (k === ')') {
      const open = (e.match(/\(/g) || []).length - (e.match(/\)/g) || []).length;
      if (open > 0 && !OPS.includes(last) && last !== '(') e += k;
    } else {
      if (last === ')') return;
      const dec = seg.split('.')[1];
      if (dec !== undefined && dec.length + k.length > 2) return;
      if (seg === '0' && k !== '.') e = e.slice(0, -1);
      e += k;
    }
    state.jot.expr = e.slice(0, 48);
    clearJotError();
    renderJotDisplay();
  }

  /** Shows the short message under Quick add ("Added $9.99 to Groceries"), with Undo when given. */
  function jotFlash(msg, isErr, undo) {
    const f = $('#jotFlash');
    f.replaceChildren();
    if (msg) f.append(ic(isErr ? 'alert' : 'checkCircle', 15), msg);
    if (msg && undo) f.append(h('button', { class: 'flash-undo', id: 'jotUndo', onclick: () => runUndo(undo) }, 'Undo'));
    f.className = 'jot-flash' + (isErr ? ' err' : '');
    clearTimeout(jotFlash.t);
    jotFlash.t = setTimeout(() => { f.replaceChildren(); }, undo ? UNDO_MS : 2600);
  }

  /** Takes an error message ("Pick a category") down once the person does something about it. */
  function clearJotError() { if ($('#jotFlash').classList.contains('err')) jotFlash(''); }

  /** Saves what's in Quick add as a new expense, refund or income. Afterwards Quick add goes back to Expense. */
  async function saveJot() {
    if (state.jot.saving) return;
    const v = C.evalExpression(state.jot.expr);
    if (v === null || C.toCents(v) === 0) { jotFlash('Enter an amount', true); return; }
    const income = state.jot.income;
    if (income && v < 0) { jotFlash('Income has to be more than zero', true); return; }
    const cat = income ? null : state.snap && state.snap.jotCategories.find((c) => c.id === state.jot.catId);
    if (!income && !cat) { jotFlash('Pick a category', true); return; }
    if (!C.isValidDate(state.jot.date)) { jotFlash('Pick a valid date', true); return; }
    state.jot.saving = true;
    try {
      const cents = C.toCents(v);
      const who = state.actingAs && state.actingAs !== state.config.author ? state.actingAs : null;
      const entry = { date: state.jot.date, amountCents: cents, note: state.jot.note.trim(), author: who };
      const res = income ? await api.addIncome(entry) : await api.addTx(Object.assign(entry, { cat_id: cat.id }));
      const disp = $('#jotDisplay');
      disp.classList.add('saved');
      setTimeout(() => disp.classList.remove('saved'), 900);
      const amount = state.privacy ? '' : fmt(cents) + ' ';
      jotFlash('Added ' + amount + (income ? 'income' : 'to ' + cat.name) + (who ? ' for ' + who : '') + (res.month !== state.month ? ' (' + C.monthLabel(res.month) + ')' : ''), false, res.undo);
      state.jot.expr = ''; state.jot.note = ''; state.jot.catId = null; state.jot.date = C.localDateISO();
      $('#jotNote').value = ''; $('#jotDate').value = state.jot.date;
      setJotIncome(false); // clears the display right away, before the folder is read again
      await reload();
      renderJotDisplay();
    } catch (e) {
      jotFlash(e.message, true);
    } finally {
      state.jot.saving = false;
    }
  }

  /** Keyboard shortcuts: with no text box focused, digits and + − * / go to Quick add, Enter saves, Esc clears. */
  function onKeyDown(e) {
    if ($('#app').hidden || document.querySelector('dialog[open]')) return;
    const tag = (e.target.tagName || '').toLowerCase();
    if (tag === 'input' || tag === 'select' || tag === 'textarea') return;
    if (e.ctrlKey || e.metaKey || e.altKey) return;
    const map = { '*': '×', x: '×', X: '×', '/': '÷', '-': '−', '+': '+', ',': '.', '.': '.', '(': '(', ')': ')' };
    let k = null;
    if (/^[0-9]$/.test(e.key)) k = e.key;
    else if (map[e.key]) k = map[e.key];
    else if (e.key === 'Backspace') k = '⌫';
    else if (e.key === 'Escape') k = 'C';
    else if (e.key === 'Enter') { e.preventDefault(); saveJot(); return; }
    if (k) { e.preventDefault(); jotKey(k); }
  }

  // ───────────────────────── gates ─────────────────────────
  function showOnly(id) { ['setup', 'reconnect', 'unsupported', 'app'].forEach((n) => { $('#' + n).hidden = n !== id; }); }

  /** Shows the first-run screen (choose a folder, enter your name). */
  function showSetup() {
    showOnly('setup');
    const cfg = state.config;
    if (cfg.author) $('#setupAuthor').value = cfg.author;
    const update = () => { $('#setupDone').disabled = !(state.setupDir && $('#setupAuthor').value.trim()); };
    $('#setupAuthor').oninput = update;
    $('#setupAuthor').onkeydown = (e) => { if (e.key === 'Enter' && !$('#setupDone').disabled) $('#setupDone').click(); };
    $('#setupPick').onclick = async () => {
      try {
        const r = await api.chooseFolder();
        if (!r) return;
        const pill = $('#setupFolder');
        pill.hidden = false;
        const err = $('#setupError');
        if (r.error) {
          state.setupDir = null; pill.replaceChildren(ic('folder', 16), r.dir); err.textContent = r.error; err.hidden = false;
        } else {
          state.setupDir = r.dir; err.hidden = true;
          pill.replaceChildren(h('span', { class: 'ok' }, ic('checkCircle', 16)), h('b', null, r.dir),
            h('span', { class: 'muted' }, r.planFiles || r.txFiles ? '· found ' + plural(r.planFiles, 'plan') + ', ' + plural(r.txFiles, 'log') : '· empty folder, a fresh budget starts here'));
        }
        update();
      } catch (e) { toast(e.message, true); }
    };
    $('#setupDone').onclick = async () => {
      try { state.config = await api.completeSetup(state.setupDir, $('#setupAuthor').value); showApp(); }
      catch (e) { const err = $('#setupError'); err.textContent = e.message; err.hidden = false; }
    };
    update();
    $('#setupAuthor').focus();
  }

  /** Shows the "Reconnect" screen after a browser restart, when the folder is remembered but permission has to be given again. */
  function showReconnect() {
    showOnly('reconnect');
    $('#reconnectName').textContent = api.savedFolderName();
    $('#reconnectBtn').onclick = async () => {
      try { state.config = await api.reconnect(); showApp(); }
      catch (e) { const err = $('#reconnectError'); err.textContent = e.message; err.hidden = false; }
    };
    $('#reconnectOther').onclick = () => showSetup();
  }

  let appBound = false;
  /** Shows the app itself and starts watching the folder. */
  function showApp() {
    showOnly('app');
    if (!appBound) {
      appBound = true;
      document.querySelectorAll('.nav-item').forEach((t) => t.addEventListener('click', () => setView(t.dataset.view)));
      $('#prevMonth').addEventListener('click', () => setMonth(C.prevMonth(state.month)));
      $('#nextMonth').addEventListener('click', () => setMonth(C.nextMonth(state.month)));
      $('#thisMonth').addEventListener('click', () => setMonth(C.localMonth()));
      $('#privacyBtn').addEventListener('click', () => {
        state.privacy = !state.privacy;
        api.setPrivacy(state.privacy);
        renderChrome();
        if (state.view !== 'plan') renderView();
        toast(state.privacy ? 'Privacy on: amounts hidden. Click the eye to show them.' : 'Amounts visible', false, state.privacy ? 'eyeOff' : 'eye');
      });
      $('#editForm').addEventListener('submit', submitEdit);
      $('#editCancel').addEventListener('click', () => { $('#editDialog').close(); state.editing = null; });
      $('#editDelete').addEventListener('click', async () => {
        const t = state.editing;
        if (!t) return;
        if (await deleteTx(t)) { $('#editDialog').close(); state.editing = null; }
      });
      document.addEventListener('keydown', onKeyDown);
      document.addEventListener('click', () => { if (state.whoMenu) { state.whoMenu = false; renderJotWho(); } });
      api.onFolderChanged(() => reload());
      setInterval(() => {
        const t = C.localDateISO();
        if (t !== state.today) {
          if (state.jot.date === state.today) { state.jot.date = t; const d = $('#jotDate'); if (d) d.value = t; }
          state.today = t;
          reload();
        }
      }, 30000);
      // Plan edits save after 0.7 s; flush when the tab is hidden and warn before closing mid-save.
      document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden') flushSave(); });
      window.addEventListener('beforeunload', (e) => { if (isDirty()) { flushSave(); e.preventDefault(); e.returnValue = ''; } });
    }
    renderJot();
    setView(state.view);
    reload();
  }

  /** Starts the page: finds out whether the browser is supported and whether a folder is remembered, then shows the right screen. */
  async function init() {
    hydrateStatic(document);
    const status = await api.init();
    state.config = await api.getConfig();
    state.privacy = state.config.privacy;
    if (status === 'unsupported') showOnly('unsupported');
    else if (status === 'reconnect') showReconnect();
    else if (status === 'setup') showSetup();
    else showApp();
  }

  init().catch((e) => { document.body.textContent = 'Failed to start: ' + e.message; });
})();
