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
