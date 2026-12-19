// One-time tool: rasterises the design's app + file-type icon SVGs into the per-OS icon files
// rbxslicer's jpackage build consumes (.icns / .ico / .png). Not run at build time — the outputs
// are committed under rbxslicer/src/packaging/icons/{macos,windows,linux}/.
//
//   node scripts/render-app-icons.mjs [--svg <dir>] [--out <dir>]
//   node scripts/render-app-icons.mjs --dmg     only the .dmg window background (macOS host only):
//                                               src/packaging/macos/dmg/background.svg -> .tiff
//
// Sources (rbxslicer/src/packaging/icons/svg, copied from the `rbxslicer Design system`):
//   icon-macos-1024 / icon-windows-256 / icon-windows-16 / icon-linux-512   the app icon, per OS
//   <type>-256 / <type>-32                                                 the six file-type icons
// Per the design's guideline (guidelines/brand-filetype-icons), the -32 (glyph only) cut is used for
// rendered sizes <= 32 and the -256 cut (mark + badge) above that; the Windows app icon likewise
// uses icon-windows-16 for its 16px entry ("drops fold lines").
//
// Outputs, per name (`rbxslicer` plus each file type):
//   macos/<name>.icns     iconutil, 16-512 @1x/@2x            (macOS host only — needs iconutil)
//   windows/<name>.ico    PNG-embedded, 16/24/32/48/64/128/256
//   linux/<name>.png      256 (file types) / 512 (app)
import { chromium } from 'playwright';
import { execFileSync } from 'node:child_process';
import { mkdir, mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const { values } = parseArgs({ options: { svg: { type: 'string' }, out: { type: 'string' }, dmg: { type: 'boolean' } } });
const icons = resolve(repoRoot, 'rbxslicer', 'src', 'packaging', 'icons');
const svgDir = values.svg ?? join(icons, 'svg');
const outDir = values.out ?? icons;

const FILE_TYPES = ['rbxproj', 'rbxmlib', 'rbxmaterial', 'rbxprinthead', 'rbxprintprofile', 'rbxprinter'];
const ICO_SIZES = [16, 24, 32, 48, 64, 128, 256];
// [pixel size, iconset file name] — iconutil's required set.
const ICONSET = [
  [16, 'icon_16x16.png'], [32, 'icon_16x16@2x.png'], [32, 'icon_32x32.png'], [64, 'icon_32x32@2x.png'],
  [128, 'icon_128x128.png'], [256, 'icon_128x128@2x.png'], [256, 'icon_256x256.png'],
  [512, 'icon_256x256@2x.png'], [512, 'icon_512x512.png'], [1024, 'icon_512x512@2x.png'],
];

// size -> svg file name, for each icon family and platform.
const familyOf = {
  macos: {
    rbxslicer: () => 'icon-macos-1024',
    type: (t) => (px) => (px <= 32 ? `${t}-32` : `${t}-256`),
  },
  windows: {
    rbxslicer: (px) => (px <= 16 ? 'icon-windows-16' : 'icon-windows-256'),
    type: (t) => (px) => (px <= 32 ? `${t}-32` : `${t}-256`),
  },
  linux: {
    rbxslicer: () => 'icon-linux-512',
    type: (t) => (px) => (px <= 32 ? `${t}-32` : `${t}-256`),
  },
};
const svgFor = (os, name, px) => {
  const f = name === 'rbxslicer' ? familyOf[os].rbxslicer : familyOf[os].type(name);
  return typeof f === 'function' ? f(px) : f;
};

const browser = await chromium.launch();

/** The .dmg window background as one Retina .tiff holding the 1x and 2x renders. */
async function renderDmgBackground() {
  const dir = resolve(repoRoot, 'rbxslicer', 'src', 'packaging', 'macos', 'dmg');
  const svg = (await readFile(join(dir, 'background.svg'))).toString('base64');
  const work = await mkdtemp(join(tmpdir(), 'rbxdmg-'));
  const pngs = [];
  for (const scale of [1, 2]) {
    const p = await browser.newPage({ deviceScaleFactor: scale, viewport: { width: 660, height: 400 } });
    await p.setContent(`<style>html,body{margin:0}img{display:block}</style>` +
      `<img width="660" height="400" src="data:image/svg+xml;base64,${svg}">`);
    await p.evaluate(() => document.images[0].decode());
    pngs.push(join(work, `background@${scale}x.png`));
    await p.screenshot({ path: pngs.at(-1) });
    await p.close();
  }
  execFileSync('tiffutil', ['-cathidpicheck', ...pngs, '-out', join(dir, 'background.tiff')]);
  await rm(work, { recursive: true, force: true });
  console.log('ok   dmg background');
}

if (values.dmg) {
  await renderDmgBackground();
  await browser.close();
  process.exit(0);
}

const page = await browser.newPage({ deviceScaleFactor: 1 });
const svgCache = new Map();

/** Renders one SVG at px x px to a transparent PNG buffer. */
async function render(svgName, px) {
  if (!svgCache.has(svgName)) {
    svgCache.set(svgName, (await readFile(join(svgDir, `${svgName}.svg`))).toString('base64'));
  }
  await page.setViewportSize({ width: px, height: px });
  await page.setContent(
    `<style>html,body{margin:0;background:transparent}img{display:block}</style>` +
    `<img width="${px}" height="${px}" src="data:image/svg+xml;base64,${svgCache.get(svgName)}">`);
  await page.evaluate(() => document.images[0].decode());
  return page.screenshot({ omitBackground: true, clip: { x: 0, y: 0, width: px, height: px } });
}

/** PNG-embedded .ico (Vista+). A 256px entry is stored as width/height 0. */
function ico(entries) {
  const header = Buffer.alloc(6);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(entries.length, 4);
  let offset = 6 + 16 * entries.length;
  const dirents = entries.map(({ px, png }) => {
    const e = Buffer.alloc(16);
    e.writeUInt8(px === 256 ? 0 : px, 0);
    e.writeUInt8(px === 256 ? 0 : px, 1);
    e.writeUInt16LE(1, 4);   // colour planes
    e.writeUInt16LE(32, 6);  // bits per pixel
    e.writeUInt32LE(png.length, 8);
    e.writeUInt32LE(offset, 12);
    offset += png.length;
    return e;
  });
  return Buffer.concat([header, ...dirents, ...entries.map(e => e.png)]);
}

const haveIconutil = process.platform === 'darwin';
if (!haveIconutil) console.warn('not macOS: skipping .icns (iconutil unavailable); the committed ones are kept');

try {
  for (const os of ['macos', 'windows', 'linux']) await mkdir(join(outDir, os), { recursive: true });

  for (const name of ['rbxslicer', ...FILE_TYPES]) {
    // Windows .ico
    const entries = [];
    for (const px of ICO_SIZES) entries.push({ px, png: await render(svgFor('windows', name, px), px) });
    await writeFile(join(outDir, 'windows', `${name}.ico`), ico(entries));

    // Linux .png
    const linuxPx = name === 'rbxslicer' ? 512 : 256;
    await writeFile(join(outDir, 'linux', `${name}.png`), await render(svgFor('linux', name, linuxPx), linuxPx));

    // macOS .icns via an .iconset
    if (haveIconutil) {
      const iconset = join(await mkdtemp(join(tmpdir(), 'rbxicons-')), `${name}.iconset`);
      await mkdir(iconset);
      for (const [px, file] of ICONSET) {
        await writeFile(join(iconset, file), await render(svgFor('macos', name, px), px));
      }
      execFileSync('iconutil', ['-c', 'icns', iconset, '-o', join(outDir, 'macos', `${name}.icns`)]);
      await rm(dirname(iconset), { recursive: true, force: true });
    }
    console.log(`ok   ${name}`);
  }
} finally {
  await browser.close();
}
