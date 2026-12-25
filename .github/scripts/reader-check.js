// Loads book pages in Chromium the way the reader's WebView gets them and checks that Readium still works.
//
//   ./gradlew :app:testDebugUnitTest --tests '*ReaderPageTest' -PreaderDump=/tmp/pages
//   unzip -o readium-navigator-*.aar 'assets/*' -d /tmp/readium
//   node .github/scripts/reader-check.js /tmp/pages /tmp/readium/assets
//
// For every page: Readium's script and stylesheets load under the page's security policy, font size and
// the dark theme still change the page, nothing is fetched from outside the book, and the policy blocks
// only what a hostile book tried to load.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const [dumpDir, assetsDir] = process.argv.slice(2);
if (!dumpDir || !assetsDir) { console.error('usage: reader-check.js DUMP_DIR READIUM_ASSETS_DIR'); process.exit(2); }

const types = { '.xhtml': 'application/xhtml+xml', '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.gif': 'image/gif', '.svg': 'image/svg+xml', '.otf': 'font/otf', '.ttf': 'font/ttf', '.woff2': 'font/woff2' };
const type = (f) => types[path.extname(f).toLowerCase()] || 'application/octet-stream';

(async () => {
  const browser = await chromium.launch();
  let failures = 0;
  const fail = (where, what) => { failures++; console.log(`FAIL ${where}: ${what}`); };
  for (const book of fs.readdirSync(dumpDir).sort()) {
    const pages = fs.readFileSync(path.join(dumpDir, book, 'pages.txt'), 'utf8').split('\n').filter(Boolean);
    for (const page of pages) {
      const where = `${book}/${page}`;
      const ctx = await browser.newContext({ viewport: { width: 412, height: 860 } });
      const outside = [];
      await ctx.route('**/*', async (route) => {
        const url = new URL(route.request().url());
        let file = null;
        if (url.hostname === 'book.test') file = path.join(dumpDir, decodeURIComponent(url.pathname));
        else if (url.hostname === 'readium_assets') file = path.join(assetsDir, decodeURIComponent(url.pathname));
        else { outside.push(url.href); return route.abort(); }
        if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: '' });
        return route.fulfill({ status: 200, contentType: type(file), body: fs.readFileSync(file) });
      });
      const p = await ctx.newPage();
      // The WebView's bridge to the app; Readium calls it on taps and selection.
      await p.addInitScript(() => {
        window.__taps = 0;
        window.Android = new Proxy({}, { get: (_, k) => (...a) => { if (k === 'onTap') window.__taps++; return k === 'onTap' ? true : null; } });
        window.__violations = [];
        document.addEventListener('securitypolicyviolation', (e) => window.__violations.push(`${e.violatedDirective} ${e.blockedURI}`));
      });
      const errors = [];
      p.on('pageerror', (e) => errors.push(e.message));
      await p.goto(`https://book.test/${book}/${page}`);
      await p.waitForLoadState('load');
      await p.waitForTimeout(300);
      const r = await p.evaluate(async () => {
        const size = () => parseFloat(getComputedStyle(document.body).fontSize);
        const bg = () => getComputedStyle(document.documentElement).backgroundColor;
        const out = { readium: typeof window.readium === 'object' && typeof window.readium.setCSSProperties === 'function' };
        const css = [...document.styleSheets].map((s) => s.href || '').filter((h) => h.includes('ReadiumCSS'));
        out.readiumCss = css.length;
        if (out.readium) {
          const before = size(), bgBefore = bg();
          window.readium.setCSSProperties({ '--USER__fontSize': '160%' });
          window.readium.setCSSProperties({ '--USER__fontSize': '160%', '--USER__appearance': 'readium-night-on' });
          await new Promise((r) => setTimeout(r, 100));
          out.fontGrew = size() > before * 1.3;
          out.darkens = bg() !== bgBefore;
        }
        out.violations = window.__violations;
        return out;
      });
      await p.mouse.click(400, 430);
      await p.waitForTimeout(100);
      const taps = await p.evaluate(() => window.__taps);
      const hostile = book === 'hostile';
      if (!r.readium) fail(where, 'readium-reflowable.js did not load');
      if (r.readiumCss < 2) fail(where, `only ${r.readiumCss} Readium stylesheets loaded`);
      if (r.readium && !r.fontGrew) fail(where, 'font size setting has no effect');
      if (r.readium && !r.darkens) fail(where, 'dark theme has no effect');
      if (taps < 1) fail(where, 'taps do not reach the app');
      if (errors.length) fail(where, `script errors: ${errors.join(' | ')}`);
      const bad = r.violations.filter((v) => !(hostile && v.includes('inline')));
      if (bad.length) fail(where, `blocked by the policy: ${bad.join(', ')}`);
      if (outside.length) fail(where, `requests outside the book: ${outside.join(', ')}`);
      console.log(`${where}: readium ${r.readium}, css ${r.readiumCss}, font ${r.fontGrew}, dark ${r.darkens}, taps ${taps}, outside ${outside.length}, policy ${r.violations.length}`);
      await ctx.close();
    }
  }
  await browser.close();
  console.log(failures ? `${failures} problem(s)` : 'All pages passed');
  process.exit(failures ? 1 : 0);
})();
