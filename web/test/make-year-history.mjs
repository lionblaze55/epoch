// Writes web/test/year-history/: January to November 2026 for the fixture household, so the Year view
// has real months to show (dining slowly creeping up, fun money easing off). Deterministic.
// Usage: node test/make-year-history.mjs   (then copy the folder to android/app/src/test/resources/)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const OUT = path.join(here, 'year-history');
fs.rmSync(OUT, { recursive: true, force: true });
fs.mkdirSync(OUT);

const nov = JSON.parse(fs.readFileSync(path.join(here, 'fixture', 'plan-2026-11.json'), 'utf8'));
const plan = { ...nov, month: '2026-01', updated_at: '2026-01-01T09:00:00.000Z',
  categories: nov.categories.map((c) => ({ ...c, rollover: false })) };
fs.writeFileSync(path.join(OUT, 'plan-2026-01.json'), JSON.stringify(plan, null, 2) + '\n');

let seed = 20260101;
const rnd = () => { seed = (seed * 1103515245 + 12345) % 2147483648; return seed / 2147483648; };
const NOTES = {
  cat_groceries: ['Costco', 'Trader Joe’s', 'Farmers market', 'Kroger', 'Aldi'],
  cat_transport: ['Gas', 'Gas', 'Car wash', 'Parking'],
  cat_dining: ['Pizza night', 'Pho', 'Brunch', 'Tacos', 'Coffee shop'],
  cat_household: ['Target', 'Hardware store', 'Cleaning stuff'],
  cat_kids: ['School supplies', 'Swim lessons', 'Shoes', 'Birthday present'],
  cat_fun: ['Movies', 'Concert tickets', 'Board game', 'Books'],
  cat_savings: ['Savings transfer']
};
// How each category moves over the year (a multiplier on its budget for month 1..11).
const SHAPE = {
  cat_groceries: (m) => 0.94 + 0.06 * Math.sin(m),
  cat_transport: (m) => 0.85 + (m === 7 ? 0.5 : 0) + 0.05 * Math.cos(m),
  cat_dining: (m) => 0.62 + m * 0.07,
  cat_household: (m) => 0.7 + 0.25 * Math.sin(m * 1.7),
  cat_kids: (m) => (m === 8 ? 1.6 : 0.8),
  cat_fun: (m) => 1.15 - m * 0.06,
  cat_savings: () => 1
};
const PEOPLE = ['Me', 'Wife'];
for (let m = 1; m <= 11; m++) {
  const mm = String(m).padStart(2, '0');
  const lines = [];
  let k = 0;
  const add = (id, day, cat, cents, author, note) => {
    k++;
    const date = '2026-' + mm + '-' + String(day).padStart(2, '0');
    lines.push(JSON.stringify({ op: 'add', id: id, ts: date + 'T' + String(9 + (k % 10)).padStart(2, '0') + ':15:00.000Z', date: date,
      device: 'tablet-c2d1', author: author, cat_id: cat, amount: cents / 100, note: note }));
  };
  for (const c of plan.categories) {
    if (c.fixed_recurring) {
      add('fixed-' + c.id + '-2026-' + mm, 1 + (c.id.length % 3), c.id, Math.round(c.allocated * 100 * (c.id === 'cat_utilities' ? 0.85 + 0.2 * rnd() : 1)), 'Me', '');
      continue;
    }
    const target = Math.round(c.allocated * 100 * SHAPE[c.id](m));
    const count = c.id === 'cat_savings' ? 1 : 2 + Math.floor(rnd() * 4);
    let left = target;
    for (let i = 0; i < count; i++) {
      const cents = i === count - 1 ? left : Math.round(target / count * (0.6 + 0.8 * rnd()));
      left -= cents;
      const day = Math.min(28, 2 + Math.floor((i + rnd()) * 26 / count));
      const notes = NOTES[c.id];
      add('h' + mm + '-' + c.id.slice(4, 8) + '-' + i, day, c.id, cents, PEOPLE[Math.floor(rnd() * 2)], notes[Math.floor(rnd() * notes.length)]);
    }
  }
  lines.sort();
  fs.writeFileSync(path.join(OUT, 'tx-tablet-c2d1-2026-' + mm + '.jsonl'), lines.join('\n') + '\n');
}
console.log('wrote', fs.readdirSync(OUT).length, 'files to', OUT);
