/**
 * The one place a bare wire colour becomes a CSS colour. Everything crossing the bridge — and
 * everything held in component state — is a bare "RRGGBB" (see `bridge-contract.js`); a "#" is
 * added here, at the render edge, and nowhere else.
 *
 * @param {?string} hex — bare "RRGGBB", or empty/null/undefined when unknown
 * @param {?string} [fallback=''] — returned verbatim when `hex` is empty (e.g. `'var(--text-4)'`)
 * @returns {?string} `#RRGGBB`, or `fallback`
 */
export function cssColour(hex, fallback = '') {
  return hex ? `#${hex}` : fallback;
}

/**
 * Bare "RRGGBB" to HSB/HSV: `h` in degrees 0-360, `s` and `b` in 0-1.
 *
 * @param {string} hex — bare "RRGGBB"
 * @returns {{h: number, s: number, b: number}}
 */
export function hexToHsb(hex) {
  const n = parseInt(hex, 16);
  const r = ((n >> 16) & 255) / 255;
  const g = ((n >> 8) & 255) / 255;
  const b = (n & 255) / 255;
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  let h = 0;
  if (d) {
    if (max === r) h = ((g - b) / d) % 6;
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    h = (h * 60 + 360) % 360;
  }
  return { h, s: max ? d / max : 0, b: max };
}
