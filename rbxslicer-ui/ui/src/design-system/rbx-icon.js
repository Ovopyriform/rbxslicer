import { LitElement, html } from 'lit';
import { unsafeSVG } from 'lit/directives/unsafe-svg.js';

/**
 * rbxslicer icon set — hand-drawn 16x16 line glyphs, stroke 1.3, currentColor,
 * round caps/joins. Ported verbatim from the design project's
 * `components/icons/Icon.jsx`. No icon font, no CDN library.
 *
 * Seeded with only the glyphs used so far; add more entries as later
 * increments need them — do not invent new glyphs here.
 *
 * @type {Record<string, string>}
 */
const PATHS = {
  bell: '<path d="M4 7a4 4 0 118 0v3l1 2H3l1-2V7z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path d="M6.5 13.5a1.5 1.5 0 003 0" stroke="currentColor" stroke-width="1.3"/>',
  warningTriangle: '<path d="M8 2l7 12H1L8 2z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round"/><path d="M8 6v4M8 12.5v.5" stroke="currentColor" stroke-width="1.2" stroke-linecap="round"/>',
  travel: '<path d="M2 13L7 5l3 5 4-7" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round" stroke-dasharray="2 2"/>',
  layers: '<path d="M2 4l6-3 6 3-6 3-6-3z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path d="M2 8l6 3 6-3M2 12l6 3 6-3" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/>',
  grid: '<rect x="2" y="2" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/><rect x="9" y="2" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/><rect x="2" y="9" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/><rect x="9" y="9" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/>',
  reelSpokes: '<circle cx="8" cy="8" r="6" stroke="currentColor" stroke-width="1.3"/><circle cx="8" cy="8" r="2" stroke="currentColor" stroke-width="1.3"/><path d="M8 2v2.5M8 11.5V14M2 8h2.5M11.5 8H14" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  gear: '<circle cx="8" cy="8" r="2" stroke="currentColor" stroke-width="1.3"/><path d="M8 1.6v1.6M8 12.8v1.6M14.4 8h-1.6M3.2 8H1.6M12.4 3.6l-1.1 1.1M4.7 11.3l-1.1 1.1M12.4 12.4l-1.1-1.1M4.7 4.7L3.6 3.6" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  search: '<circle cx="7" cy="7" r="4.5" stroke="currentColor" stroke-width="1.3"/><path d="M10.5 10.5l3 3" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  reel: '<circle cx="8" cy="8" r="6" stroke="currentColor" stroke-width="1.3"/><circle cx="8" cy="8" r="2.5" stroke="currentColor" stroke-width="1.3"/>',
  close: '<path d="M3 3l10 10M13 3L3 13" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/>',
  pencil: '<path d="M3 13h2.2l7-7-2.2-2.2-7 7V13z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path d="M10.3 2.6l1.4-1.4 2.2 2.2-1.4 1.4" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/>',
  check: '<path d="M3 8.5l3.2 3.2L13 5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"/>',
  plus: '<path d="M8 3v10M3 8h10" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  minus: '<path d="M3 8h10" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  scale: '<path d="M3 13L13 3M9 3h4v4M7 13H3v-4" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  reset: '<path d="M13 8a5 5 0 11-9-3" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/><path d="M7 2v3H4" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  refresh: '<path d="M2.8 9.9A5.5 5.5 0 0 1 9.9 2.8M13.2 6.1A5.5 5.5 0 0 1 6.1 13.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/><path d="M7.8 3.8L9.9 2.8 8.9 0.8M8.2 12.2L6.1 13.2 7.1 15.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  trash: '<path d="M2.5 4h11M6 4V2.5h4V4M4 4l.7 9.5h6.6L12 4M6.8 6.8v4M9.2 6.8v4" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  chevronDown: '<path d="M4 6l4 4 4-4" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  // starFilled is deliberately fill-based (design-sourced, assets/icons/star-filled.svg) — every
  // other glyph here is stroke-only, but the <svg> wrapper's fill="none" doesn't apply to a path
  // that sets its own fill, so it renders correctly as-is. Not a bug to "fix" into a stroke glyph.
  star: '<path d="M8 1.5l1.8 4.2 4.5.4-3.4 3 1 4.4L8 11.3l-3.9 2.2 1-4.4L1.7 6.1l4.5-.4L8 1.5z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/>',
  starFilled: '<path d="M8 1.5l1.8 4.2 4.5.4-3.4 3 1 4.4L8 11.3l-3.9 2.2 1-4.4L1.7 6.1l4.5-.4L8 1.5z" fill="currentColor"/>',
  modelCube: '<path d="M8 2l5.3 2.7v6.6L8 14l-5.3-2.7V4.7L8 2z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round"/><path d="M2.7 4.7L8 7.3l5.3-2.6M8 7.3V14" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round"/>',
  list: '<path d="M3 4h10M3 8h10M3 12h10" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  folder: '<path d="M2 6c0-1 .9-2 2-2h2.5l1.5 2H12c1.1 0 2 .9 2 2v4c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/>',
  swap: '<path d="M3 5.5h9.5M10 3l2.5 2.5L10 8M13 10.5H3.5M6 8l-2.5 2.5L6 13" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  eject: '<path d="M8 3l5 6H3l5-6z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path d="M3 12h10" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  infoCircle: '<circle cx="8" cy="8" r="6" stroke="currentColor" stroke-width="1.3"/><path d="M8 11v.5M7 6.5a1 1 0 112 0c0 .8-1 1-1 2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  activity: '<path d="M1.5 8h3l2-4.5 3 9 2-4.5h3" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  chevronLeft: '<path d="M10 4L6 8l4 4" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  chevronRight: '<path d="M6 4l4 4-4 4" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  printer: '<rect x="2" y="4" width="12" height="9" rx="1" stroke="currentColor" stroke-width="1.3"/><rect x="5" y="6" width="6" height="4" stroke="currentColor" stroke-width="1.2"/><circle cx="6" cy="11.5" r="0.5" fill="currentColor"/><path d="M6 4V3h4v1" stroke="currentColor" stroke-width="1.3"/>',
  printHead: '<path d="M4 2.5h8v4.8l-1.6 3.2H5.6L4 7.3V2.5z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round"/><path d="M6.4 10.5v2.4M9.6 10.5v2.4" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/>',
  printHeadSingle: '<path d="M4 2.5h8v4.8l-1.6 3.2H5.6L4 7.3V2.5z" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round"/><path d="M8 10.5v2.4" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/>',
  lock: '<rect x="2" y="6" width="12" height="8" rx="1" stroke="currentColor" stroke-width="1.3"/><path d="M5 6V4a3 3 0 016 0v2" stroke="currentColor" stroke-width="1.3"/>',
  // padlock / padlockOpen: design-sourced (assets/icons/padlock.svg, padlock-open.svg), the pair
  // for a toggled lock; `lock` above is the older single glyph the Print heads screen uses.
  padlock: '<rect x="3.5" y="7" width="9" height="7" rx="1.5" stroke="currentColor" stroke-width="1.3"/><circle cx="8" cy="10.2" r=".9" fill="currentColor"/><path d="M8 10.8v1.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/><path d="M5.5 7V5a2.5 2.5 0 0 1 5 0v2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  padlockOpen: '<rect x="3.5" y="7" width="9" height="7" rx="1.5" stroke="currentColor" stroke-width="1.3"/><circle cx="8" cy="10.2" r=".9" fill="currentColor"/><path d="M8 10.8v1.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/><path d="M5.5 7V4.5a2.5 2.5 0 0 1 4.85-.85" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  move: '<path d="M8 2v12M2 8h12M5 5l-3 3 3 3M11 5l3 3-3 3M5 5l3-3 3 3M5 11l3 3 3-3" stroke="currentColor" stroke-width="1.2" stroke-linecap="round" stroke-linejoin="round"/>',
  arrange: '<rect x="2" y="2" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/><rect x="9" y="2" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/><rect x="2" y="9" width="5" height="5" rx="1" stroke="currentColor" stroke-width="1.3"/>',
  fullscreen: '<path d="M2 5V2h3M14 5V2h-3M2 11v3h3M14 11v3h-3" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/>',
  play: '<path d="M4 2.5l8 5.5-8 5.5V2.5z" fill="currentColor"/>',
  pause: '<rect x="4" y="3" width="2.5" height="10" fill="currentColor"/><rect x="9.5" y="3" width="2.5" height="10" fill="currentColor"/>',
  stop: '<rect x="4" y="4" width="8" height="8" fill="currentColor"/>',
  download: '<path d="M8 2v9M5 8l3 3 3-3" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/><path d="M3 13h10" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  camera: '<path d="M2 5.7c0-.9.7-1.6 1.6-1.6h1.6l.8-1.3c.1-.2.4-.4.6-.4h2.8c.2 0 .5.2.6.4l.8 1.3h1.6c.9 0 1.6.7 1.6 1.6v6c0 .9-.7 1.6-1.6 1.6H3.6C2.7 13.3 2 12.6 2 11.7v-6z" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><circle cx="8" cy="8.7" r="2.3" stroke="currentColor" stroke-width="1.3"/>',
  contrast: '<circle cx="8" cy="8" r="6" stroke="currentColor" stroke-width="1.3"/><path d="M8 2a6 6 0 010 12" fill="currentColor"/>',
  bulb: '<path d="M5 11h6M6 9c-1-.5-2-2-2-3a4 4 0 018 0c0 1-1 2.5-2 3v3a1 1 0 01-1 1h-2a1 1 0 01-1-1v-3z" stroke="currentColor" stroke-width="1.2" stroke-linejoin="round"/>',
  // spiral: design-sourced (assets/icons/spiral.svg in the migrated design artifact) — the Advanced
  // settings dialog's spiralize-mode marker.
  spiral: '<path d="M8.00 7.45C8.14 7.33 8.39 7.28 8.64 7.36C8.89 7.44 9.14 7.67 9.26 8.00C9.38 8.33 9.36 8.76 9.14 9.14C8.93 9.52 8.52 9.85 8.00 9.97C7.48 10.09 6.87 9.99 6.36 9.64C5.84 9.30 5.44 8.70 5.32 8.00C5.21 7.30 5.38 6.50 5.86 5.86C6.33 5.21 7.11 4.73 8.00 4.61C8.89 4.50 9.87 4.75 10.64 5.36C11.42 5.96 11.98 6.93 12.09 8.00C12.21 9.07 11.89 10.24 11.15 11.15C10.41 12.05 9.26 12.69 8.00 12.80C6.74 12.92 5.39 12.52 4.35 11.65C3.31 10.78 2.61 9.44 2.49 8.00C2.37 6.56 2.85 5.02 3.85 3.85C4.85 2.68 6.37 1.90 8.00 1.78C9.63 1.66 11.35 2.22 12.65 3.35C13.95 4.48 14.81 6.19 14.93 8.00" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/>',
  // brandMark is the rbxslicer mark, not a line glyph — fill-based currentColor, ported verbatim
  // from the design project's assets/brand/mark-mono.svg (same one-off as starFilled/play). The
  // outer transform fits its 100-unit viewBox into this registry's 16x16 one.
  brandMark: '<g transform="translate(1.92,1.92) scale(0.1216)"><g transform="translate(-2,1)">'
    + '<path d="M18,60 L48,45 L78,60 L78,70 L48,85 L18,70 Z" fill="currentColor"/>'
    + '<path d="M18,44 L48,29 L78,44 L78,54 L48,69 L18,54 Z" fill="currentColor"/>'
    + '<path d="M26,28 L56,13 L86,28 L86,38 L56,53 L26,38 Z" fill="currentColor"/></g></g>',
};

/**
 * `<rbx-icon name="gear" size="18">` — a single 16x16-viewBox glyph from the
 * shared icon set above.
 *
 * Rules honoured:
 * - L-1: Shadow DOM on by default
 * - L-2: name/size are bridge-settable properties, not internal state
 */
class RbxIcon extends LitElement {
  static properties = {
    name: { type: String },
    size: { type: Number },
  };

  constructor() {
    super();
    this.size = 14;
  }

  render() {
    const body = PATHS[this.name];
    if (!body) return html``;
    return html`
      <svg width=${this.size} height=${this.size} viewBox="0 0 16 16" fill="none" aria-hidden="true"
        style="display:block">${unsafeSVG(body)}</svg>
    `;
  }
}

customElements.define('rbx-icon', RbxIcon);
