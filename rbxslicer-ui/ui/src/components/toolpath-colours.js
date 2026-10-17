/**
 * Colouring for the Preview toolpath — pure functions, no three.js, so the rules are testable
 * without a GL context and shared by the viewport (per-segment colours) and the side panel's legend.
 *
 * Colours are `[r, g, b]` byte triples in sRGB, as written in the design tokens. A segment is a row
 * of the extrusion buffer (`toolpath-viewport.js`): `… speed(mm/s) type extruder` at offsets 8-10.
 */

/** Floats per extrusion segment in the buffer served by `app://slice-preview/extrusions`. */
export const EXTRUSION_STRIDE = 11;

/** Design token for each feature type index (the order of the buffer's `type` column). */
export const TYPE_TOKENS = [
  '--feature-outer-wall',
  '--feature-inner-wall',
  '--feature-infill',
  '--feature-top-bottom',
  '--feature-skirt',
  '--feature-support',
];

/** Legend labels, in the same order as {@link TYPE_TOKENS}. */
export const TYPE_LABELS = ['Outer wall', 'Inner wall', 'Infill', 'Top / bottom', 'Skirt / brim', 'Support'];

/** Slow to fast, as design tokens. */
export const SPEED_TOKENS = ['--feature-top-bottom', '--feature-infill', '--feature-inner-wall', '--feature-outer-wall'];

/**
 * Parses a computed CSS colour — `#rgb`, `#rrggbb`, or `rgb()`/`rgba()` — into `{rgb, alpha}`.
 *
 * @param {?string} css
 * @returns {?{rgb: number[], alpha: number}} `null` when `css` is empty or not a colour
 */
export function parseCssColour(css) {
  const value = (css ?? '').trim();
  if (value.startsWith('#')) {
    const hex = value.slice(1);
    const full = hex.length === 3 ? [...hex].map((c) => c + c).join('') : hex;
    if (!/^[0-9a-fA-F]{6}$/.test(full)) return null;
    return { rgb: [0, 2, 4].map((i) => parseInt(full.slice(i, i + 2), 16)), alpha: 1 };
  }
  const match = /^rgba?\(([^)]*)\)$/.exec(value);
  if (!match) return null;
  const parts = match[1].split(/[\s,/]+/).filter(Boolean).map(Number);
  if (parts.length < 3 || parts.slice(0, 3).some(Number.isNaN)) return null;
  return { rgb: parts.slice(0, 3).map((n) => Math.round(n)), alpha: parts.length > 3 && !Number.isNaN(parts[3]) ? parts[3] : 1 };
}

/** `[r, g, b]` as a CSS `rgb()` string. */
export function rgbCss(rgb) {
  return `rgb(${rgb[0]}, ${rgb[1]}, ${rgb[2]})`;
}

/**
 * The colour at `t` (0 slow … 1 fast) along evenly spaced `stops`, linearly interpolated.
 *
 * @param {number} t — clamped to 0…1
 * @param {number[][]} stops — at least one colour
 * @returns {number[]}
 */
export function speedColour(t, stops) {
  if (stops.length === 1) return stops[0];
  const position = Math.min(Math.max(t, 0), 1) * (stops.length - 1);
  const lower = Math.min(Math.floor(position), stops.length - 2);
  const f = position - lower;
  return stops[lower].map((c, i) => Math.round(c + (stops[lower + 1][i] - c) * f));
}

/**
 * @typedef {Object} ToolpathPalette
 * @property {number[][]} types — one colour per {@link TYPE_TOKENS} entry
 * @property {number[][]} reels — one colour per extruder (index 0 is E, 1 is D)
 * @property {number[][]} speed — slow-to-fast stops
 */

/**
 * Per-segment RGBA bytes for the extrusion buffer, by colour mode.
 *
 * @param {Float32Array} data — the extrusion buffer
 * @param {number} count — how many segments to colour (`data.length / EXTRUSION_STRIDE`)
 * @param {'type'|'reel'|'speed'} mode
 * @param {ToolpathPalette} palette
 * @param {{min: number, max: number}} speedRange — mm/s, for `speed` mode
 * @param {Uint8Array} [out] — reused when given (length `count * 4`), else allocated
 * @returns {Uint8Array}
 */
export function colourExtrusions(data, count, mode, palette, speedRange, out = new Uint8Array(count * 4)) {
  const span = speedRange.max - speedRange.min;
  // a toolpath has up to millions of segments: look speeds up in a 256-step ramp rather than interpolating each
  const ramp = mode === 'speed' ? Array.from({ length: 256 }, (_, step) => speedColour(step / 255, palette.speed)) : null;
  for (let i = 0; i < count; i++) {
    const o = i * EXTRUSION_STRIDE;
    let rgb;
    if (mode === 'reel') rgb = palette.reels[data[o + 10]] ?? palette.reels[0];
    else if (mode === 'speed') rgb = ramp[span > 0 ? Math.round(Math.min(Math.max((data[o + 8] - speedRange.min) / span, 0), 1) * 255) : 0];
    else rgb = palette.types[data[o + 9]] ?? palette.types[4];
    out[i * 4] = rgb[0];
    out[i * 4 + 1] = rgb[1];
    out[i * 4 + 2] = rgb[2];
    out[i * 4 + 3] = 255;
  }
  return out;
}
