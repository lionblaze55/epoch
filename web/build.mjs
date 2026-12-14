// Builds dist/Epoch.html: one self-contained file (CSS + core + icons + store + app inlined).
// Inline scripts are pinned with sha256 hashes in the CSP, and connect-src 'none' blocks
// every network request from the page.
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { createHash } from 'node:crypto';

const src = (f) => readFileSync(new URL('./src/' + f, import.meta.url), 'utf8');
let html = src('index.html');
const css = src('styles.css');
const scripts = ['core.js', 'icons.js', 'store.js', 'app.js'].map((f) => src(f));
const hashes = scripts.map((code) => "'sha256-" + createHash('sha256').update(code, 'utf8').digest('base64') + "'");

html = html.replace('<link rel="stylesheet" href="styles.css" />', () => '<style>\n' + css + '\n</style>');
html = html.replace(/<script src="core\.js"><\/script>\s*<script src="icons\.js"><\/script>\s*<script src="store\.js"><\/script>\s*<script src="app\.js"><\/script>/,
  () => scripts.map((code) => '<script>' + code + '</script>').join('\n'));
html = html.replace("script-src 'self'", () => 'script-src ' + hashes.join(' '));
html = html.replace("style-src 'self' 'unsafe-inline'", () => "style-src 'unsafe-inline'");

if (html.includes('src="') && /<script src=/.test(html)) throw new Error('script tags were not inlined');
mkdirSync(new URL('./dist/', import.meta.url), { recursive: true });
writeFileSync(new URL('./dist/Epoch.html', import.meta.url), html);
console.log('dist/Epoch.html', (html.length / 1024).toFixed(1) + ' KB');
