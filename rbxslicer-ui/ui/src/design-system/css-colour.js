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
