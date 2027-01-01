'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const C = require('../src/core');
const repo = require('./node-repo');

function tmpDir() { return fs.mkdtempSync(path.join(os.tmpdir(), 'epoch-')); }
function line(o) { return JSON.stringify(o) + '\n'; }

test('month math crosses year boundaries', () => {
  assert.strictEqual(C.prevMonth('2027-01'), '2026-12');
  assert.strictEqual(C.nextMonth('2026-12'), '2027-01');
  assert.strictEqual(C.shiftMonth('2026-03', -15), '2024-12');
  assert.strictEqual(C.daysInMonth('2028-02'), 29);
  assert.ok(!C.isValidDate('2026-02-30'));
});

test('file name parsing ignores conflicts and junk', () => {
  assert.deepStrictEqual(C.parseTxFileName('tx-android-a8f3-2026-12.jsonl'), { device: 'android-a8f3', month: '2026-12' });
  assert.strictEqual(C.parseTxFileName('tx-android-a8f3-2026-12.sync-conflict-20261214-101010-ABCDEFG.jsonl'), null);
  assert.strictEqual(C.parseTxFileName('tx-android-a8f3-2026-13.jsonl'), null);
  assert.strictEqual(C.parsePlanFileName('plan-2026-12.sync-conflict-20261214-101010-ABC.json'), null);
  assert.deepStrictEqual(C.parsePlanFileName('plan-2026-12.json'), { month: '2026-12' });
});

test('keypad math', () => {
  assert.strictEqual(C.evalExpression('45.20 + 12.80'), 58);
  assert.strictEqual(C.evalExpression('3×4.99'), 14.97);
  assert.strictEqual(C.evalExpression('(20+5)÷2'), 12.5);
  assert.strictEqual(C.evalExpression('10+'), 10);
  assert.strictEqual(C.evalExpression('−5+2'), -3);
  assert.strictEqual(C.evalExpression('1..2'), null);
  assert.strictEqual(C.evalExpression('5/0'), null);
  assert.strictEqual(C.evalExpression(''), null);
});

test('cents serialisation', () => {
  assert.strictEqual(C.centsToJson(8450), '84.5');
  assert.strictEqual(C.centsToJson(90000), '900');
  assert.strictEqual(C.centsToJson(8455), '84.55');
  assert.strictEqual(C.centsToJson(-5), '-0.05');
  assert.strictEqual(C.formatMoney(123456789), '$1,234,567.89');
});

test('jsonl parsing skips torn tail and counts garbage', () => {
  const text = line({ op: 'add', id: 'a' }) + 'not json\n' + '\n' + '{"op":"add","id":"b"';
  const r = C.parseJsonl(text, 'tx-x-2026-12.jsonl');
  assert.strictEqual(r.entries.length, 1);
  assert.strictEqual(r.malformed, 1);
  assert.strictEqual(r.partialTail, true);
});

test('merge: dedupe, edit LWW per field, delete tombstone, orphan edits wait', () => {
  const A = 'tx-linux-aaaa-2026-12.jsonl';
  const B = 'tx-android-bbbb-2026-12.jsonl';
  const add = { op: 'add', id: 't1', ts: '2026-12-14T10:00:00.000Z', date: '2026-12-14', device: 'android-bbbb', author: 'Wife', cat_id: 'cat_g', amount: 84.5, note: 'Aldi' };
  const entries = [
    { ev: add, file: B, line: 0 },
    { ev: Object.assign({}, add, { amount: 999, ts: '2026-12-14T11:00:00.000Z' }), file: A, line: 0 }, // dup id later → ignored
    { ev: { op: 'edit', target_id: 't1', ts: '2026-12-14T12:00:00Z', note: 'Aldi - cleaning' }, file: A, line: 1 },
    { ev: { op: 'edit', target_id: 't1', ts: '2026-12-14T11:30:00Z', cat_id: 'cat_h', note: 'older note' }, file: B, line: 1 },
    { ev: { op: 'edit', target_id: 't1', ts: '2026-12-14T13:00:00Z', date: '2027-01-02' }, file: B, line: 2 }, // cross-month date ignored
    { ev: { op: 'add', id: 't2', ts: '2026-12-15T10:00:00Z', date: '2026-12-15', cat_id: 'cat_g', amount: 10 }, file: A, line: 2 },
    { ev: { op: 'delete', target_id: 't2', ts: '2026-12-15T09:00:00Z' }, file: B, line: 3 }, // delete "before" add still wins
    { ev: { op: 'edit', target_id: 'ghost', ts: '2026-12-15T09:00:00Z', amount: 1 }, file: B, line: 4 }
  ];
  const r = C.mergeEvents(entries);
  assert.strictEqual(r.transactions.length, 1);
  const t = r.transactions[0];
  assert.strictEqual(t.amountCents, 8450);
  assert.strictEqual(t.cat_id, 'cat_h');
  assert.strictEqual(t.note, 'Aldi - cleaning');
  assert.strictEqual(t.date, '2026-12-14');
  assert.strictEqual(t.edited, true);
  assert.ok(r.allIds.has('t2'));
  // order independence
  const r2 = C.mergeEvents(entries.slice().reverse());
  assert.deepStrictEqual(r2.transactions, r.transactions);
});

test('event serialisation round-trips through merge', () => {
  const ev = C.makeAddEvent({ date: '2026-12-01', device: 'linux-aaaa', author: 'Me "quoted"', cat_id: 'cat_g', amountCents: 1999, note: 'line\nbreak' });
  const text = C.serializeEvent(ev) + '\n';
  const r = C.mergeEvents(C.parseJsonl(text, 'tx-linux-aaaa-2026-12.jsonl').entries);
  assert.strictEqual(r.transactions[0].amountCents, 1999);
  assert.strictEqual(r.transactions[0].note, 'line\nbreak');
  assert.strictEqual(r.transactions[0].author, 'Me "quoted"');
});

test('plan serialisation is stable and normalises garbage', () => {
  const p = C.normalizePlan({ month: '2026-12', income: '6500', categories: [{ id: 'a', name: 'A', color: 'red', allocated: 10.005 }, { id: 'a' }, null, { name: 'no id' }] }, '2026-12');
  assert.strictEqual(p.incomeCents, 650000);
  assert.strictEqual(p.categories.length, 1);
  assert.strictEqual(p.categories[0].color, C.PALETTE[0]);
  const text = C.serializePlan(p);
  const back = C.normalizePlan(JSON.parse(text), '2026-12');
  assert.deepStrictEqual(back, p);
});

test('repo + rollover across year boundary, fixed stamp dedupe, conflict files ignored', () => {
  const dir = tmpDir();
  const plan = (m, alloc, roll) => C.serializePlan({
    month: m, incomeCents: 650000, updated_at: '2026-01-01T00:00:00.000Z',
    categories: [
      { id: 'cat_g', name: 'Groceries', color: '#4CAF50', allocatedCents: alloc, rollover: roll, fixed_recurring: false },
      { id: 'cat_m', name: 'Mortgage', color: '#5C6BC0', allocatedCents: 200000, rollover: false, fixed_recurring: true }
    ]
  });
  fs.writeFileSync(path.join(dir, 'plan-2026-11.json'), plan('2026-11', 90000, false));
  fs.writeFileSync(path.join(dir, 'plan-2026-12.json'), plan('2026-12', 90000, true));
  fs.writeFileSync(path.join(dir, 'plan-2027-01.json'), plan('2027-01', 90000, true));
  // Nov: spent 950 → Dec carry comes from Nov only if Dec has rollover (yes) → 900-950 = -50
  repo.appendEvent(dir, 'linux-aaaa', '2026-11', C.makeAddEvent({ date: '2026-11-03', device: 'linux-aaaa', author: 'Me', cat_id: 'cat_g', amountCents: 95000 }));
  // Dec: spent 800 → Jan carry = (900 - 50) - 800 = 50
  repo.appendEvent(dir, 'android-bbbb', '2026-12', C.makeAddEvent({ date: '2026-12-10', device: 'android-bbbb', author: 'Wife', cat_id: 'cat_g', amountCents: 80000 }));
  fs.writeFileSync(path.join(dir, 'tx-android-bbbb-2027-01.sync-conflict-20270101-000000-XYZ.jsonl'), 'garbage');
  fs.writeFileSync(path.join(dir, 'tx-android-bbbb-2027-01.jsonl'), '{"op":"add","id":"x","date":"2027-01-0'); // torn tail

  const jan = repo.loadMonthView(dir, '2027-01', new Date(2027, 0, 16));
  const g = jan.categories.find((c) => c.id === 'cat_g');
  assert.strictEqual(g.carry, 5000);
  assert.strictEqual(g.effective, 95000);
  assert.strictEqual(jan.warnings.partialTail, true);
  assert.strictEqual(jan.warnings.malformedLines, 0);
  assert.deepStrictEqual(jan.conflictFiles, ['tx-android-bbbb-2027-01.sync-conflict-20270101-000000-XYZ.jsonl']);
  assert.ok(Math.abs(jan.elapsed - 16 / 31) < 1e-9);

  // two devices stamp the mortgage offline with the same deterministic id → one transaction
  const id = C.nextFixedStampId('cat_m', '2027-01', new Set(jan.allIds));
  assert.strictEqual(id, 'fixed-cat_m-2027-01');
  repo.appendEvent(dir, 'linux-aaaa', '2027-01', C.makeAddEvent({ id, date: '2027-01-01', device: 'linux-aaaa', author: 'Me', cat_id: 'cat_m', amountCents: 200000 }));
  repo.appendEvent(dir, 'android-bbbb', '2027-01', C.makeAddEvent({ id, date: '2027-01-01', device: 'android-bbbb', author: 'Wife', cat_id: 'cat_m', amountCents: 200000 }));
  const jan2 = repo.loadMonthView(dir, '2027-01', new Date(2027, 0, 16));
  assert.strictEqual(jan2.transactions.length, 1);
  assert.strictEqual(jan2.categories.find((c) => c.id === 'cat_m').fixedStamped, true);
  // the torn tail was healed: appended line started on a new line, and the torn line now counts as malformed
  assert.strictEqual(jan2.warnings.partialTail, false);
  assert.strictEqual(jan2.warnings.malformedLines, 1);

  // pacing status
  const dec = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 5));
  const dg = dec.categories.find((c) => c.id === 'cat_g');
  assert.strictEqual(dg.effective, 85000);
  assert.strictEqual(dg.status, 'ahead');
});

test('writePlan is atomic and leaves no temp file', () => {
  const dir = tmpDir();
  repo.writePlan(dir, C.newPlan('2026-12', C.starterCategories(), 650000));
  repo.writePlan(dir, C.newPlan('2026-12', [], 1000));
  const names = fs.readdirSync(dir);
  assert.deepStrictEqual(names, ['plan-2026-12.json']);
  assert.strictEqual(repo.readPlan(dir, '2026-12').plan.income, 10);
});

test('plans carry forward to months without their own plan', () => {
  const dir = tmpDir();
  const plan = (m, alloc) => C.serializePlan({
    month: m, incomeCents: 500000, updated_at: '2026-01-01T00:00:00.000Z',
    categories: [
      { id: 'cat_g', name: 'Groceries', color: '#4CAF50', allocatedCents: alloc, rollover: true, fixed_recurring: false },
      { id: 'cat_r', name: 'Rent', color: '#5C6BC0', allocatedCents: 150000, rollover: false, fixed_recurring: true }
    ]
  });
  fs.writeFileSync(path.join(dir, 'plan-2026-10.json'), plan('2026-10', 60000));
  repo.appendEvent(dir, 'linux-aaaa', '2026-10', C.makeAddEvent({ date: '2026-10-05', device: 'linux-aaaa', author: 'Me', cat_id: 'cat_g', amountCents: 50000 }));
  repo.appendEvent(dir, 'linux-aaaa', '2026-11', C.makeAddEvent({ date: '2026-11-05', device: 'linux-aaaa', author: 'Me', cat_id: 'cat_g', amountCents: 70000 }));

  // November and December have no plan file: they run on October's plan, and rollover keeps going through them.
  const nov = repo.loadMonthView(dir, '2026-11', new Date(2026, 11, 20));
  assert.strictEqual(nov.planInherited, true);
  assert.strictEqual(nov.planSourceMonth, '2026-10');
  assert.strictEqual(nov.plan.month, '2026-11');
  assert.strictEqual(nov.categories.find((c) => c.id === 'cat_g').carry, 10000);
  const dec = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 20));
  assert.strictEqual(dec.planInherited, true);
  assert.strictEqual(dec.categories.find((c) => c.id === 'cat_g').carry, 0); // 600+100-700
  assert.deepStrictEqual(dec.jotCategories.map((c) => c.id), ['cat_g', 'cat_r']);

  // Giving December its own plan stops the inheritance there; January then inherits December's.
  fs.writeFileSync(path.join(dir, 'plan-2026-12.json'), plan('2026-12', 80000));
  const jan = repo.loadMonthView(dir, '2027-01', new Date(2026, 11, 20));
  assert.strictEqual(jan.planSourceMonth, '2026-12');
  assert.strictEqual(jan.categories.find((c) => c.id === 'cat_g').allocated, 80000);
  const ownDec = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 20));
  assert.strictEqual(ownDec.planInherited, false);

  // Months before the first plan have none.
  const sep = repo.loadMonthView(dir, '2026-09', new Date(2026, 11, 20));
  assert.strictEqual(sep.plan, null);
  assert.strictEqual(sep.forecast.state, 'none');
});

test('month-end forecast', () => {
  const dir = tmpDir();
  fs.writeFileSync(path.join(dir, 'plan-2026-12.json'), C.serializePlan({
    month: '2026-12', incomeCents: 500000, updated_at: '2026-01-01T00:00:00.000Z',
    categories: [
      { id: 'cat_g', name: 'Groceries', color: '#4CAF50', allocatedCents: 62000, rollover: false, fixed_recurring: false },
      { id: 'cat_r', name: 'Rent', color: '#5C6BC0', allocatedCents: 150000, rollover: false, fixed_recurring: true }
    ]
  }));
  repo.appendEvent(dir, 'linux-aaaa', '2026-12', C.makeAddEvent({ date: '2026-12-02', device: 'linux-aaaa', author: 'Me', cat_id: 'cat_g', amountCents: 40000 }));

  // Day 20 of 31: groceries at $400 in 20 days = $20/day for 11 more days = $620; rent counts at its plan.
  const late = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 20));
  assert.strictEqual(late.forecast.state, 'current');
  assert.strictEqual(late.categories.find((c) => c.id === 'cat_g').projected, 62000);
  assert.strictEqual(late.categories.find((c) => c.id === 'cat_r').projected, 150000);
  assert.strictEqual(late.forecast.projected, 212000);
  assert.strictEqual(late.forecast.diff, 0);

  // Day 2: a big early shop doesn't make the forecast explode; it leans on the plan for the first week.
  const early = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 2));
  const g = early.categories.find((c) => c.id === 'cat_g').projected;
  const w = 2 / 7;
  assert.strictEqual(g, Math.round(40000 + (w * 40000 / 2 + (1 - w) * 62000 / 31) * 29));
  assert.ok(g < 40000 + 20000 * 29);

  // Closed months report how they finished; upcoming months haven't started.
  const closed = repo.loadMonthView(dir, '2026-12', new Date(2027, 0, 3));
  assert.strictEqual(closed.forecast.state, 'closed');
  assert.strictEqual(closed.forecast.projected, 40000);
  assert.strictEqual(closed.forecast.diff, 212000 - 40000);
  const upcoming = repo.loadMonthView(dir, '2027-01', new Date(2026, 11, 20));
  assert.strictEqual(upcoming.forecast.state, 'upcoming');
  assert.strictEqual(upcoming.forecast.diff, 0);
});

test('people, per-person spending and logging for someone else', () => {
  const dir = tmpDir();
  fs.writeFileSync(path.join(dir, 'plan-2026-12.json'), C.serializePlan({
    month: '2026-12', incomeCents: 500000, updated_at: '2026-01-01T00:00:00.000Z',
    categories: [
      { id: 'cat_g', name: 'Groceries', color: '#4CAF50', allocatedCents: 60000, rollover: false, fixed_recurring: false },
      { id: 'cat_r', name: 'Rent', color: '#5C6BC0', allocatedCents: 150000, rollover: false, fixed_recurring: true }
    ]
  }));
  const add = (m, o) => { const ev = C.makeAddEvent(Object.assign({ device: 'linux-aaaa' }, o)); repo.appendEvent(dir, 'linux-aaaa', m, ev); return ev; };
  add('2026-09', { date: '2026-09-03', author: 'Old', cat_id: 'cat_g', amountCents: 100 });
  add('2026-11', { date: '2026-11-03', author: 'Alex', cat_id: 'cat_g', amountCents: 100 });
  const mine = add('2026-12', { date: '2026-12-03', author: 'Sam', logged_by: 'Sam', cat_id: 'cat_g', amountCents: 3000 });
  const theirs = add('2026-12', { date: '2026-12-04', author: 'Jo', logged_by: 'Sam', cat_id: 'cat_g', amountCents: 5000 });
  add('2026-12', { id: 'fixed-cat_r-2026-12', date: '2026-12-01', author: 'Sam', cat_id: 'cat_r', amountCents: 150000 });

  // logged_by is only written when it differs from the person the spending belongs to.
  assert.ok(!('logged_by' in mine));
  assert.ok(C.serializeEvent(theirs).includes('"author":"Jo","logged_by":"Sam"'));

  let v = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 20));
  assert.deepStrictEqual(v.people, ['Alex', 'Jo', 'Sam']); // this month and the two before; September is too old
  assert.deepStrictEqual(v.byPerson.map((p) => [p.name, p.spent, p.count]), [['Jo', 5000, 1], ['Sam', 3000, 1]]);
  assert.strictEqual(v.sharedBills, 150000); // the one-tap bill isn't pinned on whoever tapped it
  assert.strictEqual(v.transactions.find((t) => t.id === theirs.id).loggedBy, 'Sam');

  // Reassigning: an edit can change whose spending it is.
  repo.appendEvent(dir, 'linux-aaaa', '2026-12', C.makeEditEvent({ target_id: mine.id, device: 'linux-aaaa', author: 'Jo' }));
  v = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 20));
  assert.deepStrictEqual(v.byPerson.map((p) => [p.name, p.spent, p.count]), [['Jo', 8000, 2]]);
  assert.strictEqual(v.byPerson[0].categories[0].id, 'cat_g');
});

test('comparison with the same point last month', () => {
  const dir = tmpDir();
  fs.writeFileSync(path.join(dir, 'plan-2026-11.json'), C.serializePlan({
    month: '2026-11', incomeCents: 500000, updated_at: '2026-01-01T00:00:00.000Z',
    categories: [{ id: 'cat_g', name: 'Groceries', color: '#4CAF50', allocatedCents: 60000, rollover: false, fixed_recurring: false }]
  }));
  const add = (m, o) => repo.appendEvent(dir, 'linux-aaaa', m, C.makeAddEvent(Object.assign({ device: 'linux-aaaa', author: 'Me', cat_id: 'cat_g' }, o)));
  add('2026-11', { date: '2026-11-05', amountCents: 1000 });
  add('2026-11', { date: '2026-11-20', amountCents: 2000 });
  add('2026-11', { date: '2026-11-25', amountCents: 4000 });
  add('2026-11', { id: 'fixed-cat_r-2026-11', date: '2026-11-01', amountCents: 99999 });
  add('2026-12', { date: '2026-12-03', amountCents: 5000 });

  const mid = repo.loadMonthView(dir, '2026-12', new Date(2026, 11, 20));
  assert.deepStrictEqual(mid.compare, { has: true, current: 5000, previous: 3000, day: 20 }); // Nov 5 and 20, not 25 or the bill
  assert.strictEqual(mid.categories[0].prevSpent, 3000);
  const done = repo.loadMonthView(dir, '2026-12', new Date(2027, 0, 5));
  assert.strictEqual(done.compare.previous, 7000); // a finished month compares with all of the one before
  assert.strictEqual(repo.loadMonthView(dir, '2026-11', new Date(2026, 11, 20)).compare.has, false); // nothing in October
});

test('year view: months, category trends, people and averages', () => {
  const dir = tmpDir();
  fs.writeFileSync(path.join(dir, 'plan-2026-01.json'), C.serializePlan({
    month: '2026-01', incomeCents: 400000, updated_at: '2026-01-01T00:00:00.000Z',
    categories: [
      { id: 'cat_g', name: 'Groceries', color: '#4CAF50', allocatedCents: 50000, rollover: false, fixed_recurring: false },
      { id: 'cat_r', name: 'Rent', color: '#5C6BC0', allocatedCents: 150000, rollover: false, fixed_recurring: true }
    ]
  }));
  const add = (date, cat, cents, author, id) => repo.appendEvent(dir, 'linux-aaaa', date.slice(0, 7),
    C.makeAddEvent({ id: id, date: date, device: 'linux-aaaa', author: author, cat_id: cat, amountCents: cents }));
  // Groceries: 400 a month Jan–Mar, then 600 Apr–Jun; rent stamped every month; one stray category.
  ['01', '02', '03', '04', '05', '06'].forEach((mm, k) => {
    add('2026-' + mm + '-10', 'cat_g', k < 3 ? 40000 : 60000, k % 2 ? 'Alex' : 'Me');
    add('2026-' + mm + '-01', 'cat_r', 150000, 'Me', 'fixed-cat_r-2026-' + mm);
  });
  add('2026-07-03', 'cat_gone', 1234, 'Alex');
  const y = C.computeYearView(2026, repo.loaderFor(dir), new Date(2026, 6, 15));

  assert.strictEqual(y.months.length, 12);
  assert.deepStrictEqual(y.months.map((m) => m.state).slice(5, 8), ['past', 'current', 'future']);
  assert.strictEqual(y.months[0].spent, 190000);
  assert.strictEqual(y.months[0].budget, 200000);
  assert.strictEqual(y.months[6].spent, 1234); // July: plan carried forward, nothing but the stray spend
  assert.strictEqual(y.completeMonths, 6);
  assert.strictEqual(y.avgMonthly, 200000);
  assert.strictEqual(y.trendRecentMonths, 3);

  const g = y.categories.find((c) => c.id === 'cat_g');
  assert.deepStrictEqual(g.monthly.slice(0, 8), [40000, 40000, 40000, 60000, 60000, 60000, 0, null]);
  assert.strictEqual(g.total, 300000);
  assert.strictEqual(g.avg, 50000);
  assert.strictEqual(g.recentAvg, 60000);
  assert.strictEqual(g.earlierAvg, 40000);
  assert.strictEqual(g.trendPct, 50);
  assert.strictEqual(y.categories[0].id, 'cat_r');
  assert.strictEqual(y.categories.find((c) => c.id === 'cat_r').trendPct, 0);
  const u = y.categories.find((c) => c.id === C.UNCATEGORIZED_ID);
  assert.strictEqual(u.total, 1234);
  assert.strictEqual(u.trendPct, null);

  // Rent is one-tap and shared, so it isn't anyone's own spending.
  assert.deepStrictEqual(y.people.map((p) => [p.name, p.spent]), [['Alex', 161234], ['Me', 140000]]);
  assert.strictEqual(y.sharedBills, 900000);
  assert.strictEqual(y.totals.spent, 1201234);
  assert.strictEqual(y.totals.income, 400000 * 7);

  // A year with no data at all.
  const empty = C.computeYearView(2025, repo.loaderFor(dir), new Date(2026, 6, 15));
  assert.strictEqual(empty.completeMonths, 0);
  assert.strictEqual(empty.avgMonthly, null);
  assert.deepStrictEqual(empty.categories, []);
});

test('CSV export is spreadsheet-safe', () => {
  assert.strictEqual(C.csvAmount(-1205), '-12.05');
  assert.strictEqual(C.csvAmount(7), '0.07');
  assert.strictEqual(C.csvText('=HYPERLINK("x")'), '"\'=HYPERLINK(""x"")"');
  assert.strictEqual(C.csvText('Pho, tip'), '"Pho, tip"');
  assert.strictEqual(C.csvText('-refund'), "'-refund");
  const csv = C.transactionsCsv([
    { date: '2026-12-02', ts: '2026-12-02T10:00:00Z', id: 'b', catName: 'Dining Out', amountCents: 1550, note: 'Pho\nnight', author: 'Me', loggedBy: '' },
    { date: '2026-12-01', ts: '2026-12-01T10:00:00Z', id: 'a', catName: 'Groceries', amountCents: -400, note: '', author: 'Alex', loggedBy: 'Me' }
  ]);
  assert.ok(csv.startsWith('\uFEFFDate,Category,Amount,Note,Person,Logged by,ID,Income\r\n'));
  assert.ok(csv.includes('2026-12-02,Dining Out,15.50,"Pho\nnight",Me,,b,\r\n'));
  assert.ok(csv.includes('2026-12-01,Groceries,-4.00,,Alex,Me,a,\r\n'));
});

test('transactions for several months come out oldest first', () => {
  const dir = tmpDir();
  const add = (date, cents) => repo.appendEvent(dir, 'linux-aaaa', date.slice(0, 7),
    C.makeAddEvent({ date: date, device: 'linux-aaaa', author: 'Me', cat_id: 'x', amountCents: cents }));
  add('2026-12-05', 300); add('2026-11-20', 200); add('2026-12-01', 100);
  const txs = C.transactionsForMonths(['2026-11', '2026-12'], repo.loaderFor(dir), new Date(2026, 11, 20));
  assert.deepStrictEqual(txs.map((t) => t.amountCents), [200, 100, 300]);
  const y = C.computeYearView(2026, repo.loaderFor(dir), new Date(2026, 11, 20));
  const csv = C.yearCsv(y);
  const lines = csv.slice(1).split('\r\n');
  assert.strictEqual(lines[0].split(',').length, 16);
  assert.strictEqual(lines[1], 'Uncategorized,,,,,,,,,,,2.00,4.00,6.00,2.00,0.00');
  assert.ok(lines.includes('Total spent,,,,,,,,,,,2.00,4.00,6.00,2.00,'));
});

test('device summaries and moving an old device into this one', () => {
  const add = (o) => C.serializeEvent(C.makeAddEvent(Object.assign({ device: 'x', cat_id: 'c', amountCents: 100 }, o)));
  const logs = [
    { name: 'tx-android-old1-2026-10.jsonl', text: add({ id: 'a', ts: '2026-10-02T10:00:00.000Z', date: '2026-10-02', author: 'Wife' }) + '\n{"op":"add",broken\n' + add({ id: 'b', ts: '2026-10-05T10:00:00.000Z', date: '2026-10-05', author: 'Me' }) + '\n{"op":"del', mtime: 5 },
    { name: 'tx-android-old1-2026-11.jsonl', text: C.serializeEvent(C.makeDeleteEvent({ target_id: 'a', device: 'x', ts: '2026-11-01T08:00:00.000Z' })) + '\r\n', mtime: 6 },
    { name: 'tx-android-new2-2026-12.jsonl', text: add({ id: 'c', ts: '2026-12-01T10:00:00.000Z', date: '2026-12-01', author: 'Wife' }) + '\n', mtime: 7 },
    { name: 'tx-linux-empty-2026-12.jsonl', text: '', mtime: 1798000000000 },
    { name: 'tx-android-old1-2026-11.sync-conflict-20261101-1-ABC.jsonl', text: add({ id: 'z', ts: '2027-01-01T00:00:00.000Z', date: '2026-11-01', author: 'X' }) + '\n', mtime: 9 },
    { name: 'plan-2026-12.json', text: '{}', mtime: 1 }
  ];
  const ds = C.summarizeDevices(logs, 'android-me00');
  assert.deepStrictEqual(ds.map((d) => d.device), ['android-me00', 'linux-empty', 'android-new2', 'android-old1']);
  const old = ds.find((d) => d.device === 'android-old1');
  assert.deepStrictEqual(old.files, ['tx-android-old1-2026-10.jsonl', 'tx-android-old1-2026-11.jsonl']);
  assert.deepStrictEqual(old.months, ['2026-10', '2026-11']);
  assert.strictEqual(old.entries, 3);
  assert.strictEqual(old.adds, 2);
  assert.strictEqual(old.malformed, 2); // one garbled line, one torn tail
  assert.strictEqual(old.lastTs, '2026-11-01T08:00:00.000Z');
  assert.deepStrictEqual(old.authors, ['Me', 'Wife']);
  assert.strictEqual(ds[0].isThis, true);
  assert.strictEqual(ds[0].files.length, 0);
  assert.strictEqual(ds[1].lastMillis, 1798000000000); // no events: the file's date
  const moved = C.moveLines(logs[0].text);
  assert.strictEqual(moved.length, 2);
  assert.ok(moved[1].includes('"id":"b"'));
  assert.deepStrictEqual(C.moveLines(logs[1].text), [logs[1].text.trim()]);
});

test('undo: add, edit, move and delete are taken back with more events', () => {
  const dir = tmpDir();
  const L = () => repo.loaderFor(dir);
  const now = new Date(2026, 11, 20);
  const view = (m) => C.computeMonthView(m, L(), now);
  const put = (list) => list.forEach((x) => repo.appendEvent(dir, 'linux-aaaa', x.month, x.ev));
  const add = C.makeAddEvent({ id: 't1', ts: '2026-12-05T10:00:00.000Z', date: '2026-12-05', device: 'linux-aaaa', author: 'Wife', logged_by: 'Me', cat_id: 'c1', amountCents: 1250, note: 'Pho' });
  repo.appendEvent(dir, 'linux-aaaa', '2026-12', add);
  const original = view('2026-12').transactions[0];

  // add → undo removes it
  put(C.undoEvents({ kind: 'add', items: [{ id: 't1', month: '2026-12' }] }, 'linux-aaaa', new Set()));
  assert.strictEqual(view('2026-12').transactions.length, 0);

  // delete → undo puts it back under a new id, same details and time
  put(C.undoEvents({ kind: 'delete', before: original }, 'linux-aaaa', new Set()));
  let back = view('2026-12').transactions;
  assert.strictEqual(back.length, 1);
  assert.notStrictEqual(back[0].id, 't1');
  assert.deepStrictEqual([back[0].ts, back[0].date, back[0].author, back[0].loggedBy, back[0].cat_id, back[0].amountCents, back[0].note],
    ['2026-12-05T10:00:00.000Z', '2026-12-05', 'Wife', 'Me', 'c1', 1250, 'Pho']);

  // edit → undo restores every field
  const before = back[0];
  repo.appendEvent(dir, 'linux-aaaa', '2026-12', C.makeEditEvent({ target_id: before.id, device: 'linux-aaaa', date: '2026-12-09', cat_id: 'c2', amountCents: 9900, note: 'x', author: 'Me' }));
  assert.strictEqual(view('2026-12').transactions[0].amountCents, 9900);
  put(C.undoEvents({ kind: 'edit', before: before }, 'linux-aaaa', new Set()));
  back = view('2026-12').transactions;
  assert.deepStrictEqual([back[0].id, back[0].date, back[0].author, back[0].cat_id, back[0].amountCents, back[0].note], [before.id, '2026-12-05', 'Wife', 'c1', 1250, 'Pho']);

  // move to another month → undo deletes the copy and puts the original back
  repo.appendEvent(dir, 'linux-aaaa', '2026-12', C.makeDeleteEvent({ target_id: before.id, device: 'linux-aaaa' }));
  const moved = C.makeAddEvent({ id: 'm1', date: '2026-11-30', device: 'linux-aaaa', author: 'Wife', cat_id: 'c1', amountCents: 1250, note: 'Pho' });
  repo.appendEvent(dir, 'linux-aaaa', '2026-11', moved);
  put(C.undoEvents({ kind: 'move', newId: 'm1', newMonth: '2026-11', before: before }, 'linux-aaaa', new Set()));
  assert.strictEqual(view('2026-11').transactions.length, 0);
  assert.strictEqual(view('2026-12').transactions.length, 1);
  assert.strictEqual(view('2026-12').transactions[0].date, '2026-12-05');

  // a one-tap fixed bill that's deleted comes back as a fixed bill
  const fx = C.makeAddEvent({ id: 'fixed-c9-2026-12', date: '2026-12-01', device: 'linux-aaaa', author: 'Me', cat_id: 'c9', amountCents: 5000, note: 'Fixed: Rent' });
  const evs = C.undoEvents({ kind: 'delete', before: { id: fx.id, ts: fx.ts, date: fx.date, author: 'Me', cat_id: 'c9', amountCents: 5000, note: fx.note } }, 'linux-aaaa', new Set([fx.id]));
  assert.strictEqual(evs[0].ev.id, 'fixed-c9-2026-12-r2');
  assert.throws(() => C.undoEvents({ kind: 'nope' }, 'x', new Set()));
});

test('a month with its own plan offers last month\'s missing categories, but not ones removed on purpose', () => {
  const dir = tmpDir();
  const now = new Date(2027, 0, 1, 12);
  const cat = (id, name) => ({ id, name, color: '#5B8DEF', icon: '', allocatedCents: 5000, rollover: true, fixed_recurring: false });
  const A = cat('a', 'Groceries'), B = cat('b', 'Pets'), D = cat('d', 'Travel');
  const names = (m) => repo.loadMonthView(dir, m, now).missing.map((c) => c.id);
  repo.writePlan(dir, C.newPlan('2026-12', [A, B, D], 100));
  assert.deepStrictEqual(names('2027-01'), []); // runs on December's plan, so nothing is missing
  repo.writePlan(dir, C.newPlan('2027-01', [A], 100));
  assert.deepStrictEqual(names('2027-01'), ['b', 'd']);
  // Removed on purpose: remembered in the file. Added again by hand under the same name: not offered twice.
  repo.writePlan(dir, Object.assign(C.newPlan('2027-01', [A], 100), { removed: ['b'] }));
  assert.deepStrictEqual(names('2027-01'), ['d']);
  repo.writePlan(dir, C.newPlan('2027-01', [A, cat('p2', 'pets '), D], 100));
  assert.deepStrictEqual(names('2027-01'), []);
  // A removed id stops counting once the category is back, and old months never ask.
  assert.deepStrictEqual(C.normalizePlan({ categories: [{ id: 'b', name: 'Pets' }], removed: ['b', 'd'] }, '2027-01').removed, ['d']);
  repo.writePlan(dir, C.newPlan('2026-11', [A, cat('old', 'Camp')], 100));
  assert.deepStrictEqual(names('2026-12'), []);
});

test('extra income: no category, never spending, shown on its own', () => {
  const dir = tmpDir();
  const now = new Date(2026, 11, 16, 12);
  const plan = C.newPlan('2026-12', [{ id: 'cat_g', name: 'Groceries', color: '#5B8DEF', allocatedCents: 80000, rollover: false, fixed_recurring: false }], 500000);
  repo.writePlan(dir, plan);
  const put = (m, ev) => { repo.appendEvent(dir, 'linux-aaaa', m, ev); return ev; };
  put('2026-12', C.makeAddEvent({ date: '2026-12-02', device: 'linux-aaaa', author: 'Me', cat_id: 'cat_g', amountCents: 10000 }));
  const before = repo.loadMonthView(dir, '2026-12', now);
  const gift = put('2026-12', C.makeIncomeEvent({ date: '2026-12-05', device: 'linux-aaaa', author: 'Sam', logged_by: 'Me', amountCents: 5000, note: 'Gift' }));
  assert.ok(!('cat_id' in JSON.parse(C.serializeEvent(gift))));

  const v = repo.loadMonthView(dir, '2026-12', now);
  // Everything about spending and the plan is exactly as it was.
  ['spent', 'effective', 'income', 'allocated', 'unallocated'].forEach((k) => assert.strictEqual(v.totals[k], before.totals[k], k));
  assert.deepStrictEqual([v.categories, v.transactions, v.byPerson, v.forecast, v.compare, v.uncategorizedSpent],
    [before.categories, before.transactions, before.byPerson, before.forecast, before.compare, before.uncategorizedSpent]);
  assert.strictEqual(v.warnings.malformedLines, 0);
  assert.strictEqual(v.totals.extraIncome, 5000);
  assert.deepStrictEqual(v.income.map((t) => [t.id, t.catName, t.author, t.loggedBy, t.income]), [[gift.id, 'Income', 'Sam', 'Me', true]]);
  assert.deepStrictEqual([v.authors, v.people], [['Me', 'Sam'], ['Me', 'Sam']]);

  // Editing and undoing never give it a category.
  put('2026-12', C.makeEditEvent({ target_id: gift.id, device: 'linux-aaaa', amountCents: 7500, note: 'Birthday' }));
  assert.strictEqual(repo.loadMonthView(dir, '2026-12', now).totals.extraIncome, 7500);
  const [undoEdit] = C.undoEvents({ kind: 'edit', before: v.income[0] }, 'linux-aaaa');
  assert.ok(!('cat_id' in JSON.parse(C.serializeEvent(undoEdit.ev))));
  put(undoEdit.month, undoEdit.ev);
  put('2026-12', C.makeDeleteEvent({ target_id: gift.id, device: 'linux-aaaa' }));
  assert.strictEqual(repo.loadMonthView(dir, '2026-12', now).income.length, 0);
  const [undoDelete] = C.undoEvents({ kind: 'delete', before: v.income[0] }, 'linux-aaaa');
  assert.strictEqual(undoDelete.ev.op, 'income');
  put(undoDelete.month, undoDelete.ev);
  const back = repo.loadMonthView(dir, '2026-12', now);
  assert.deepStrictEqual(back.income.map((t) => [t.amountCents, t.note, t.author, t.loggedBy]), [[5000, 'Gift', 'Sam', 'Me']]);

  // The year adds it to what's left over. A month with only income shows up but doesn't drag averages down.
  put('2026-03', C.makeIncomeEvent({ date: '2026-03-05', device: 'linux-aaaa', author: 'Me', amountCents: 2000 }));
  const y = C.computeYearView(2026, repo.loaderFor(dir), now);
  assert.deepStrictEqual(y.totals, { spent: 10000, budget: 80000, income: 500000, extraIncome: 7000, saved: 497000 });
  assert.deepStrictEqual([y.months[2].hasData, y.months[2].extraIncome, y.completeMonths], [true, 2000, 0]);

  // In a spreadsheet it has its own column, so the Amount column still adds up to spending.
  const rows = C.transactionsCsv(C.transactionsForMonths(['2026-12'], repo.loaderFor(dir), now)).trim().split('\r\n').map((r) => r.split(','));
  assert.deepStrictEqual(rows.map((r) => [r[1], r[2], r[7]]), [['Category', 'Amount', 'Income'], ['Groceries', '100.00', ''], ['Income', '', '50.00']]);
});

test('restore only adds what the folder is missing', () => {
  const a = (id, date) => C.serializeEvent(C.makeAddEvent({ id: id, ts: date + 'T10:00:00.000Z', date: date, device: 'x', author: 'Me', cat_id: 'c', amountCents: 100 }));
  const backup = [
    { name: 'tx-android-old-2026-11.jsonl', text: a('n1', '2026-11-02') + '\n' + a('n2', '2026-11-03') + '\n{"torn' },
    { name: 'tx-linux-me-2026-12.jsonl', text: a('d1', '2026-12-01') + '\n' + a('d2', '2026-12-02') + '\n' },
    { name: 'plan-2026-11.json', text: '{"month":"2026-11"}' },
    { name: 'plan-2026-12.json', text: '{"month":"2026-12","old":true}' },
    { name: 'plan-2026-10.json', text: 'not json' },
    { name: 'tx-android-old-2026-11.sync-conflict-20261101-1-ABC.jsonl', text: a('zz', '2026-11-09') + '\n' },
    { name: 'README.txt', text: 'hello' }
  ];
  const current = [
    { name: 'tx-linux-me-2026-12.jsonl', text: a('d1', '2026-12-01') + '\n' + a('d3', '2026-12-03') + '\n' },
    { name: 'tx-tablet-zz-2026-11.jsonl', text: a('n2', '2026-11-03') + '\n' }, // n2 already moved into another device's log
    { name: 'plan-2026-12.json', text: '{"month":"2026-12","new":true}' }
  ];
  const r = C.planRestore(backup, current, 'linux-me');
  assert.strictEqual(r.entries, 2);
  assert.deepStrictEqual(r.appends.map((x) => [x.name, x.lines.length]), [['tx-linux-me-2026-11.jsonl', 1], ['tx-linux-me-2026-12.jsonl', 1]]);
  assert.ok(r.appends[0].lines[0].includes('"id":"n1"'));
  assert.ok(r.appends[1].lines[0].includes('"id":"d2"'));
  assert.deepStrictEqual(r.plans.map((p) => p.name), ['plan-2026-11.json']); // existing plan is left alone, bad one skipped
  // Restoring again finds nothing to do.
  const after = current.concat(r.appends.map((x) => ({ name: 'tx-other-' + x.name.slice(-13), text: x.lines.join('\n') })), r.plans);
  const again = C.planRestore(backup, after, 'linux-me');
  assert.strictEqual(again.entries, 0);
  assert.strictEqual(again.plans.length, 0);
  assert.ok(C.isBackupFile('plan-2026-12.json') && C.isBackupFile('tx-a-b-2026-12.jsonl') && C.isBackupFile('plan-2026-12.sync-conflict-1.json'));
  assert.ok(!C.isBackupFile('../plan-2026-12.json') && !C.isBackupFile('notes.txt') && !C.isBackupFile('.stfolder'));
});

test('zip: round trip, and reading a compressed zip made elsewhere', async () => {
  const files = [{ name: 'plan-2026-12.json', text: '{"a":"é ✓"}' }, { name: 'tx-a-b-2026-12.jsonl', text: 'line1\nline2\n' }, { name: 'empty.txt', text: '' }];
  const zip = C.zipFiles(files, new Date(2026, 11, 23, 15, 30, 10));
  assert.deepStrictEqual(await C.unzipFiles(zip), files);
  assert.strictEqual(C.crc32(new TextEncoder().encode('123456789')), 0xCBF43926);
  // The system's own tools can read it, and we can read theirs (deflate, in a subfolder).
  const { execFileSync } = require('child_process');
  const dir = tmpDir();
  fs.writeFileSync(path.join(dir, 'ours.zip'), zip);
  const listed = execFileSync('python3', ['-c', 'import zipfile,sys; z=zipfile.ZipFile(sys.argv[1]); assert z.testzip() is None; print(z.read("plan-2026-12.json").decode())', path.join(dir, 'ours.zip')]).toString().trim();
  assert.strictEqual(listed, '{"a":"é ✓"}');
  execFileSync('python3', ['-c', 'import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],"w",zipfile.ZIP_DEFLATED); z.writestr("Budget/tx-x-y-2026-01.jsonl","aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\\n"*50); z.writestr("Budget/","" ); z.close()', path.join(dir, 'theirs.zip')]);
  const theirs = await C.unzipFiles(new Uint8Array(fs.readFileSync(path.join(dir, 'theirs.zip'))));
  assert.deepStrictEqual(theirs.map((f) => [f.name, f.text.length]), [['tx-x-y-2026-01.jsonl', 33 * 50]]);
  await assert.rejects(C.unzipFiles(new Uint8Array([1, 2, 3])));
});

// The parity check: core.js must still produce exactly what's in test/golden/. The Android tests compare
// Ledger.kt with the same files, so the two cores can't drift apart. See test/parity.js for what to do
// when this fails.
const parity = require('./parity');
for (const c of parity.CASES) {
  test('parity with Android: ' + c.name, () => {
    const want = fs.readFileSync(parity.goldenPath(c), 'utf8').split('\n');
    const got = parity.run(c).split('\n');
    const at = got.findIndex((l, i) => l !== want[i]);
    if (at !== -1 || got.length !== want.length) {
      const i = at === -1 ? Math.min(got.length, want.length) : at;
      assert.fail(`core.js no longer matches test/golden/${c.name}.txt at line ${i + 1}:\n  golden:  ${want[i]}\n  core.js: ${got[i]}\n` +
        'If the change is intended, change Ledger.kt the same way and run `npm run golden`.');
    }
  });
}
