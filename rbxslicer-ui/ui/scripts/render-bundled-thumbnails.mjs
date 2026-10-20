// One-time tool: renders a PNG thumbnail for every bundled library model through the real
// <model-preview> (the model dialog's initial render), headless. Not run at build time.
//
//   node scripts/render-bundled-thumbnails.mjs --index <index.json> --out <dir>
//
// <index.json>: [{ "libraryId": "...", "modelId": "...", "file": "/abs/path/model.stl", "archive": "..." }]
// Output: <dir>/<archive>/<modelId>.png (archive falls back to libraryId). The PNGs are then baked
// into the bundled .rbxmlib archives by rbxslicer-model's BundledThumbnailWriter.
import { createServer } from 'vite';
import { chromium } from 'playwright';
import { readFile, writeFile, mkdir } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

const { values } = parseArgs({ options: { index: { type: 'string' }, out: { type: 'string' } } });
if (!values.index || !values.out) {
  console.error('usage: render-bundled-thumbnails.mjs --index <index.json> --out <dir>');
  process.exit(2);
}

const uiRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const entries = JSON.parse(await readFile(values.index, 'utf8'));

const server = await createServer({ root: uiRoot, server: { port: 0 }, logLevel: 'error' });
await server.listen();
const base = server.resolvedUrls.local[0];

// Vite's first-load dependency optimisation can reload the page once; wait for the harness again.
async function renderWithRetry(page, e, stl) {
  for (let attempt = 0; ; attempt++) {
    try {
      return await page.evaluate(
        ([lib, id, b64]) => window.renderThumbnail(lib, id, b64), [e.libraryId, e.modelId, stl]);
    } catch (err) {
      if (attempt >= 2 || !/context was destroyed/.test(err.message)) throw err;
      await page.waitForFunction(() => window.harnessReady === true);
    }
  }
}

const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
let failed = 0;
try {
  const page = await browser.newPage({ viewport: { width: 512, height: 512 }, deviceScaleFactor: 1 });
  page.on('console', m => { if (m.type() === 'error') console.error('[page]', m.text()); });
  await page.goto(`${base}scripts/thumbnail-harness.html`);
  await page.waitForFunction(() => window.harnessReady === true);

  for (const e of entries) {
    try {
      const stl = (await readFile(e.file)).toString('base64');
      const dataUrl = await renderWithRetry(page, e, stl);
      const png = Buffer.from(dataUrl.replace(/^data:image\/png;base64,/, ''), 'base64');
      const dir = join(values.out, e.archive ?? e.libraryId);
      await mkdir(dir, { recursive: true });
      await writeFile(join(dir, `${e.modelId}.png`), png);
      console.log(`ok   ${e.modelId} (${png.length} bytes)`);
    } catch (err) {
      failed++;
      console.error(`FAIL ${e.modelId}: ${err.message}`);
    }
  }
} finally {
  await browser.close();
  await server.close();
}
if (failed) {
  console.error(`${failed} model(s) failed`);
  process.exit(1);
}
