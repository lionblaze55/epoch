'use strict';
/**
 * The parity check: proof that the browser's core.js and Android's Ledger.kt give the same answers.
 *
 * dump() runs everything the two cores share (month views, year views, CSV, device summaries, restore
 * planning, serializers, the keypad calculator, icon guessing, timestamp parsing) over a folder of budget
 * files and prints the results as plain text. The same dump is written in Kotlin in
 * android/app/src/test/java/app/epoch/budget/ParityTest.kt.
 *
 * Both are compared with the text files in test/golden/:
 *   - `npm test` fails if core.js no longer matches them,
 *   - `./gradlew testDebugUnitTest` fails if Ledger.kt no longer matches them.
 * So if both pass, the two cores agree.
 *
 * When you change the shared logic on purpose:
 *   1. change core.js and Ledger.kt the same way,
 *   2. run `npm run golden` to rewrite test/golden/ from core.js,
 *   3. read the diff of test/golden/ (it should show exactly the change you meant),
 *   4. run the Android tests; ParityTest tells you the first line where Ledger.kt differs.
 * If you add something new to the cores, add a line for it to dump() here AND in ParityTest.kt.
 *
 * Usage: node test/parity.js --write    rewrite the golden files
 *        node test/parity.js            print which cases match
 */
const fs = require('fs');
const os = require('os');
const path = require('path');
const C = require('../src/core');
const repo = require('./node-repo');

const GOLDEN = path.join(__dirname, 'golden');

/**
 * Each case is a folder of budget files, "today", and the months to work out.
 * `dirs` are copied on top of each other into one folder first (later ones win).
 * Keep this list identical to CASES in ParityTest.kt.
 */
const CASES = [
  { name: 'fixture', dirs: ['fixture'], today: '2026-12-16', months: ['2026-11', '2026-12'] },
  { name: 'fixture-month-end', dirs: ['fixture'], today: '2026-12-31', months: ['2026-12', '2027-01'] },
  { name: 'gap-in-plans', dirs: ['parity/gap-in-plans'], today: '2026-12-16', months: ['2026-09', '2026-12'] },
  { name: 'people', dirs: ['parity/people'], today: '2026-12-16', months: ['2026-10', '2026-11', '2026-12'] },
  { name: 'income', dirs: ['parity/people', 'parity/income'], today: '2026-12-16', months: ['2026-08', '2026-11', '2026-12'] },
  { name: 'missing-categories', dirs: ['fixture', 'parity/missing'], today: '2027-01-01', months: ['2026-12', '2027-01', '2027-02'] },
  { name: 'full-year', dirs: ['parity/full-year'], today: '2026-12-16', months: ['2025-12', '2026-01', '2026-06', '2026-12'] },
  { name: 'full-year-in-march', dirs: ['parity/full-year'], today: '2026-03-02', months: ['2026-01', '2026-03'] },
  { name: 'full-year-next-january', dirs: ['parity/full-year'], today: '2027-01-05', months: ['2026-12', '2027-01'] },
  { name: 'fixture-with-history', dirs: ['year-history', 'fixture'], today: '2026-12-16', months: ['2026-11', '2026-12'] }
];

/** Copies a case's folders into one temporary folder and returns its path. */
function caseDir(c) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'epoch-parity-'));
  c.dirs.forEach((d) => {
    const from = path.join(__dirname, d);
    fs.readdirSync(from).forEach((n) => fs.copyFileSync(path.join(from, n), path.join(dir, n)));
  });
  return dir;
}

/** Everything the two cores share, worked out for one folder, as text. Mirrors dump() in ParityTest.kt. */
function dump(dir, todayStr, months) {
  const [y, mo, d] = todayStr.split('-').map(Number);
  const now = new Date(y, mo - 1, d, 12);
  const J = (s) => JSON.stringify(s);
  let out = '';
  const line = (s) => { out += s + '\n'; };

  // Month views.
  for (const m of months) {
    const v = repo.loadMonthView(dir, m, now);
    line(`month=${v.month} elapsed=${v.elapsed.toFixed(6)} malformed=${v.warnings.malformedLines} partial=${v.warnings.partialTail} jot=${v.jotSourceMonth} inh=${v.planInherited} src=${v.planSourceMonth} fc=${v.forecast.state}/${v.forecast.projected}/${v.forecast.budget}/${v.forecast.diff}`);
    if (v.missing.length) line(`missing ${v.missing.map((c) => c.id + ':' + c.name + ':' + c.allocatedCents).join('|')}`);
    const t = v.totals;
    line(`totals=${t.income},${t.allocated},${t.unallocated},${t.effective},${t.spent} uncat=${v.uncategorizedSpent} extra=${t.extraIncome}`);
    v.categories.forEach((c) => line(`cat ${c.id} a=${c.allocated} c=${c.carry} e=${c.effective} s=${c.spent} st=${c.status} fx=${c.fixedStamped} ic=${c.icon} pj=${c.projected}`));
    v.transactions.forEach((x) => line(`tx ${x.id} ${x.date} ${x.cat_id} ${x.amountCents} ${x.author} lb=${x.loggedBy} ${x.edited} ${x.catIcon} ${J(x.note)}`));
    v.income.forEach((x) => line(`in ${x.id} ${x.date} ${x.cat_id} ${x.amountCents} ${x.author} lb=${x.loggedBy} ${x.edited} ${x.catName} ${x.catIcon} ${J(x.note)}`));
    if (v.income.length) line(`entries ${C.monthEntries(v).map((x) => x.id).join(',')}`);
    line(`people ${v.people.join('|')} bills=${v.sharedBills} cmp=${v.compare.has}/${v.compare.current}/${v.compare.previous}/${v.compare.day} prev=${v.categories.map((c) => c.prevSpent).join(',')}`);
    v.byPerson.forEach((p) => line(`person ${p.name} ${p.spent} ${p.count} ${p.categories.map((c) => `${c.id}:${c.name}:${c.icon}:${c.spent}:${c.count}`).join(',')}`));
  }

  // Year views and both CSV exports.
  const loader = repo.loaderFor(dir);
  const years = Array.from(new Set(months.map((m) => Number(m.slice(0, 4))).concat([y]))).sort();
  for (const yr of years) {
    const v = C.computeYearView(yr, loader, now);
    line(`year ${v.year} cur=${v.isCurrentYear} n=${v.completeMonths} avg=${v.avgMonthly} tr=${v.trendRecentMonths}/${v.trendEarlierMonths} tot=${v.totals.spent},${v.totals.budget},${v.totals.income},${v.totals.extraIncome},${v.totals.saved} bills=${v.sharedBills}`);
    v.months.forEach((m) => line(`ym ${m.month} ${m.short} ${m.state} ${m.hasData} ${m.hasPlan} ${m.spent} ${m.budget} ${m.income} ${m.extraIncome}`));
    v.categories.forEach((c) => line(`yc ${c.id} ${c.name} ${c.color} ${c.icon} ${c.fixed} ${c.monthly.map((x) => (x === null ? 'n' : x)).join(',')} ${c.total} ${c.budget} ${c.avg} ${c.recentAvg} ${c.earlierAvg} ${c.trendPct}`));
    v.people.forEach((p) => line(`yp ${p.name} ${p.spent} ${p.count}`));
    out += C.yearCsv(v);
  }
  out += C.transactionsCsv(C.transactionsForMonths(months, loader, now));

  // Devices, restore planning and moving lines between logs.
  const names = fs.readdirSync(dir).sort();
  const read = (n) => fs.readFileSync(path.join(dir, n), 'utf8');
  const logs = names.filter((n) => n.startsWith('tx-')).map((n) => ({ name: n, text: read(n), mtime: 0 }));
  C.summarizeDevices(logs, 'android-a8f3').forEach((dv) => line(`dev ${dv.device} this=${dv.isThis} files=${dv.files.join('|')} months=${dv.months.join('|')} e=${dv.entries} a=${dv.adds} bad=${dv.malformed} last=${dv.lastTs}/${dv.lastMillis} by=${dv.authors.join('|')}`));
  const all = names.map((n) => ({ name: n, text: read(n) }));
  const r = C.planRestore(all, all.filter((f, i) => i % 3 === 0), 'android-a8f3'); // pretend two thirds of the folder was lost
  line(`restore e=${r.entries} plans=${r.plans.map((p) => p.name).join('|')} ` + r.appends.map((x) => x.name + ':' + x.lines.length + ':' + J(x.lines.slice(-1))).join(' '));
  line('backupfiles ' + all.filter((f) => C.isBackupFile(f.name)).length);
  logs.forEach((l) => line(`move ${l.name} ${C.moveLines(l.text).length} ${J(C.moveLines(l.text).slice(-1))}`));

  // Writing files: events and plans must come out byte for byte the same.
  line(C.serializeEvent(C.makeAddEvent({ id: 'ID', ts: '2026-12-01T00:00:00.000Z', date: '2026-12-01', device: 'linux-x', author: 'Me "q"', cat_id: 'cat_g', amountCents: 8450, note: 'a\nb\u0001é' })));
  line(C.serializeEvent(C.makeIncomeEvent({ id: 'ID', ts: '2026-12-01T00:00:00.000Z', date: '2026-12-01', device: 'linux-x', author: 'Sam', logged_by: 'Me', amountCents: 5000, note: 'Gift' })));
  line(C.serializeEvent(C.makeEditEvent({ target_id: 'T', device: 'dev', amountCents: 90000, note: 'n', ts: '2026-12-01T00:00:00.000Z' })).replace(/"id":"[^"]+"/, '"id":"X"'));
  out += C.serializePlan(C.normalizePlan(JSON.parse(read('plan-2026-12.json')), '2026-12'));
  out += C.serializePlan(C.normalizePlan({ month: '2027-01', income: 1, categories: [{ id: 'a', name: 'A', allocated: 2 }], removed: ['x', 'a', 'x', 5, '', 'y"'] }, '2027-01'));
  out += C.serializePlan(Object.assign(C.newPlan('2027-02', C.starterCategories(), 650000), { updated_at: 'X' }));

  // The keypad calculator, icon guessing and timestamp parsing.
  ['45.20 + 12.80', '3×4.99', '(20+5)÷2', '10+', '−5+2', '1..2', '5/0', '', '.5', '12.', '2*(3+4', '0.1+0.2'].forEach((e) => {
    const v = C.evalExpression(e);
    line(`expr '${e}' = ${v === null ? 'null' : C.centsToJson(C.toCents(v))}`);
  });
  ['Groceries', 'Mortgage', 'Household', 'Credit card', 'Education', 'Holiday gifts', 'Car insurance', 'Personal care', 'Pets', 'Kids', 'Student loan', 'Textbooks', 'Classic car', 'Car loan', 'Random', 'HOA fees', 'Cell phone']
    .forEach((n) => line(`icon ${n} ${C.guessIcon(n)}`));
  ['2026-12-14T14:22:00Z', '2026-12-14T14:22:00.5+02:00', 'nope', '2026-12-14T24:00:00Z'].forEach((s) => line(`ts ${s} ${C.tsMillis(s)}`));
  return out;
}

/** Runs one case and returns its dump. */
function run(c) {
  const dir = caseDir(c);
  try { return dump(dir, c.today, c.months); } finally { fs.rmSync(dir, { recursive: true, force: true }); }
}

const goldenPath = (c) => path.join(GOLDEN, c.name + '.txt');

module.exports = { CASES, run, dump, goldenPath };

if (require.main === module) {
  const write = process.argv.includes('--write');
  let bad = 0;
  for (const c of CASES) {
    const text = run(c);
    if (write) {
      fs.mkdirSync(GOLDEN, { recursive: true });
      fs.writeFileSync(goldenPath(c), text);
      console.log('wrote', path.relative(process.cwd(), goldenPath(c)), text.split('\n').length + ' lines');
    } else {
      const ok = fs.existsSync(goldenPath(c)) && fs.readFileSync(goldenPath(c), 'utf8') === text;
      console.log(ok ? 'ok  ' : 'DIFF', c.name);
      if (!ok) bad++;
    }
  }
  if (bad) { console.log('\nRun `npm run golden` if the change is intended, then check `git diff test/golden`.'); process.exit(1); }
}
