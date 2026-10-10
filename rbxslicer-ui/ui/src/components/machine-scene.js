import { LitElement, html, css } from 'lit';
import { unsafeSVG } from 'lit/directives/unsafe-svg.js';
import { styleMap } from 'lit/directives/style-map.js';
import { isProModel } from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */

/**
 * Per-machine line art and scene geometry, ported verbatim from `ui_kits/rbxslicer/Monitor.jsx`'s
 * `RBX_MACHINES`. `art` is the printer's own silhouette (drawn over the canvas, so the frame
 * occludes the bed where it passes in front); `scene` fits a small projective 3D frame to that
 * drawing — origin at the bed's front-left corner, X and Y along its front and left edges, Z
 * straight up. `limits` sizes the drawn scene; the real print area (travel) comes from the printer's own
 * definition (`PrinterSummary.printVolume`), not from here.
 */
const MACHINES = {
  Robox: {
    label: 'Robox', vb: '0 0 120 92.39',
    art: `<path d="M17,65.63S6.11,61.35,5.69,61.08,3,59.65,2.15,55.31c0,0-.16-.92-.22-1.61L0,29.4A23,23,0,0,1,2.84,18c3.16-5.63,6.35-6.49,9.49-7.64L39.58.39A5.32,5.32,0,0,1,42.46.08l7.93,1.41L53.27,2a3,3,0,0,0-1.56.22L22.86,14.11s-10,3.1-10.05,19.82L14.07,57.8C14.41,63.78,17,65.63,17,65.63Z"></path><path d="M55,2.24l52.5,9.48a3.6,3.6,0,0,0-.94.49L102.46,15,48.07,4.65l5.07-2.16A4.2,4.2,0,0,1,55,2.24Z"></path><path d="M16.16,62.66a8.51,8.51,0,0,0,2.29,3.52l55.36,22s-.93-.89-1.3-3.63Z"></path><path d="M119.95,17.47a3.87,3.87,0,0,0-1.73-3.54l-8.37-1.61a1.46,1.46,0,0,0-1.23.26c-.76.46-6.56,4.78-6.56,4.78L85.76,29.54s-3.85,2.57-7.16,11.93a55.29,55.29,0,0,0-2.74,13.78L74,80.1s-.38,7.55,1.94,8.62c3.08,1.42,9.55,3.63,9.51,3.59a5.66,5.66,0,0,0,.66.08,4.1,4.1,0,0,0,2.64-1.17c.2-.26,20.44-26.11,21.57-27.57A19,19,0,0,1,113.95,60l.15-.1,0-.18c.28-2.32.71-5.41.71-5.41,0-.23,3.51-22.61,4.76-30.08A30.61,30.61,0,0,0,119.95,17.47Zm-1.16,6.63C117.53,31.56,114.06,54,114,54.19c0,0-.41,3-.69,5.26a20.25,20.25,0,0,0-3.67,3.71c-1.13,1.46-21.36,27.31-21.54,27.53a3.19,3.19,0,0,1-2.1.9,2.48,2.48,0,0,1-1.77-.94,7.2,7.2,0,0,1-.38-3.29c.44-5,3-29.47,3-29.47s.85-15,8.44-25l21.93-18.35.63.1a3.19,3.19,0,0,1,1.26,2.83A30.58,30.58,0,0,1,118.79,24.09Z"></path>`,
    limits: { x: 210, y: 150, z: 100 },
    scene: {
      o: [28.6, 55.4], x: [52.7, 19.9], y: [16.5, -10.8], z: 30,
      vp: { x: [-528.6, -154.9], y: [213.4, -65.5], z: null },
    },
  },
  RoboxPro: {
    label: 'RoboxPro', vb: '0 0 105.35 120',
    art: `<path d="M32.85,0h-.22l-.28,0-.29.09-.29.14L30.53.89,4.52,15.8,4.2,16l-.31.24-.3.28-.3.32-.3.37-.29.4-.28.44-.27.47-.26.5-.25.53-.23.56-.22.59-.2.61L.81,22l-.17.64-.15.66-.13.67-.11.68-.09.68L.09,26,0,26.66l0,.68v1.34L.1,31,2.53,98.31v0l.08,2.11,0,.67.06.63.09.6.11.57.14.53.16.49.18.45.2.41.22.36.24.31.26.26.27.2.28.15.3.1.07,0,10.33,1.94L15,107.8l-.27-.2-.26-.26-.24-.31-.22-.36-.2-.41-.18-.45-.16-.49-.14-.53-.11-.57-.09-.6-.06-.63,0-.67-.08-2.11L12.74,93v-.54l7.75-38.11v-.57L20.1,33.71,20,30.84v-1l0-.49,0-.5,0-.5.06-.5.07-.5.07-.49.08-.49.09-.49.1-.48.11-.48.12-.47L21,24l.14-.45.14-.44.15-.43.16-.41.16-.4.17-.39.18-.37.18-.35.19-.34.19-.32.2-.3.2-.28.2-.26.2-.24L37.61,3.76,42.17,1ZM9.63,95.22l0,.18,0,.17-.07.16-.09.15L9.29,96l-.09.08,0,0-.14.1-.15.08-.16.05-.17,0H8.18l-.19,0-.18-.05-.18-.08-.18-.1L7.28,96l-.16-.13L7,95.72l-.13-.16-.11-.17-.1-.18L6.55,95l-.06-.19,0-.19,0-.19v-.19l0-.18,0-.17.07-.16.09-.15.11-.13.1-.09,0,0,.14-.1.15-.08.16-.05.17,0h.36l.19,0,.18.05.18.08.18.1.17.11.16.13.15.15.13.16.12.17.1.18.08.19.06.19,0,.19,0,.2ZM8.15,51.93,7.65,34.84l10,1.36L18,53.4Z"></path><g id="LINE"><polygon points="94.91 7.92 96.19 6.86 43.2 1.13 41.58 2.1 94.91 7.92"></polygon></g><path d="M105.33,12.84l0-.62,0-.6-.06-.56-.08-.53L105,10l-.11-.45-.12-.41-.13-.37-.15-.32-.16-.27L104.18,8,104,7.84l-.19-.11-.2-.06h0L97.17,7,75.46,24.47l-.25.22L75,25l-.24.31-.24.35-.24.39-.24.43-.23.47-.23.51-.22.54-.21.57-.2.6-.19.62-.18.64-.17.67-.15.68-.14.7-.13.71-.11.71-.1.72-.08.72-.07.72,0,.71,0,.7,0,.7-.07,2.66-.91,69.92,0,2.31v.69l0,.66,0,.62.06.59.08.55.09.5.11.46.13.41.15.36.16.31.18.25.19.2.2.14.22.08h.05L78.43,120h0l.17,0,.23,0,.24-.09.25-.14.25-.2.25-.25.26-.31,22.5-28.79,2.74-75.37,0-.69v-.66Zm-.76,1.3,0,.67-2.73,75.11L79.47,118.51l-.22.26-.2.2-.17.13-.14.08-.1,0h-.06l-.06,0-.07,0-.09-.1-.12-.17-.12-.23-.12-.29L77.9,118l-.11-.43-.09-.46-.07-.52-.05-.56,0-.59,0-.63v-.67l0-2.32,1.23-70.16.1-3.36,0-.69.05-.69.07-.7.08-.71.1-.71.11-.7.12-.7.14-.68.15-.67.16-.65.17-.63.18-.61.19-.58.2-.55.21-.52L81,28l.21-.45.22-.4.22-.36.2-.3.21-.27.2-.22.22-.2L102.33,9.27l.9-.67.15-.11.08,0h0l0,0,.07.07.1.13.11.19.12.25.12.31.11.38.1.41.09.46.07.5.06.53,0,.57,0,.6v1.26Z"></path><g id="LINE-2" data-name="LINE"><polygon points="70.88 118.6 16.66 108.16 16.1 107.83 15.72 107.58 15.32 107.27 15 106.91 14.73 106.51 14.52 106.06 14.35 105.57 14.2 105.03 14.07 104.47 13.96 103.87 13.91 103.24 13.86 102.57 13.79 100.46 69.66 110.57 69.68 112.88 69.68 113.58 69.69 114.23 69.74 114.86 69.79 115.44 69.86 115.99 69.95 116.5 70.03 116.96 70.15 117.37 70.28 117.73 70.44 118.04 70.62 118.33 70.88 118.6"></polygon></g>`,
    limits: { x: 210, y: 150, z: 300 },
    scene: {
      o: [23.5, 82.1], x: [53.9, 8.8], y: [11.9, -10.1], z: 50,
      vp: { x: [-625.1, -24.3], y: [241.2, -103.8], z: null },
      headRot: 90,
      drop: 'head',
    },
  },
};

/** The head's pose, in mm along the real travel, until the printer has reported one — the
 *  design's own default. */
const IDLE_POS = { x: 105, y: 75, z: 20 };

/** Keeps a reported position inside the travel, so a stray reading can't draw the head off the bed. */
function clamp(v, max) {
  return Math.max(0, Math.min(max, v));
}

/** @returns {number} how far the whole scene is lowered by one head height ('head') or a fixed amount. */
function sceneDrop(scene) {
  return scene.drop === 'head' ? scene.z * 0.22 : (scene.drop || 0);
}

/**
 * Draws the bed + print head into `canvas`, ported from `Monitor.jsx`'s `drawMachineScene`
 * (the optional vanishing-point/guides/geometry overrides the design uses for tuning aren't
 * carried). Colours are read off the canvas's computed style so light/dark follow the theme.
 */
function drawMachineScene(canvas, machine, offline, position, travel) {
  const sc = machine.scene;
  const box = canvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  canvas.width = Math.round(box.width * dpr);
  canvas.height = Math.round(box.height * dpr);
  const ctx = canvas.getContext('2d');
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, box.width, box.height);

  const vb = machine.vb.split(' ').map(Number);
  const k = Math.min(box.width / vb[2], box.height / vb[3]);
  const ox = (box.width - vb[2] * k) / 2;
  const oy = (box.height - vb[3] * k) / 2;
  const L = machine.limits;
  const T = travel || L;
  // limits sizes the drawn scene; travel is the real print area. Map the position across the same
  // drawn span so nothing is resized.
  const at = position ?? IDLE_POS;
  const pos = {
    x: clamp(at.x, T.x) * L.x / T.x,
    y: clamp(at.y, T.y) * L.y / T.y,
    z: clamp(at.z, T.z) * L.z / T.z,
  };
  // Head block half-width/depth, height and nozzle length — fixed mm, the same head on every printer.
  const w = 9, d = 9, h = 18, nz = 6;
  const dy = sceneDrop(sc);

  // Projective camera from the origin, each axis's full-travel endpoint and an optional vanishing
  // point per axis (viewBox units). An axis with no vanishing point stays parallel.
  const vp = sc.vp || {};
  const O = [sc.o[0], sc.o[1] + dy];
  const col = (end, V, len) => {
    if (!V) return [(end[0] - O[0]) / len, (end[1] - O[1]) / len, 0];
    V = [V[0], V[1] + dy];
    const i = Math.abs(V[0] - end[0]) > Math.abs(V[1] - end[1]) ? 0 : 1;
    const a = (end[i] - O[i]) / (len * (V[i] - end[i]));
    return [a * V[0], a * V[1], a];
  };
  const cx = col([O[0] + sc.x[0], O[1] + sc.x[1]], vp.x, L.x);
  const cy = col([O[0] + sc.y[0], O[1] + sc.y[1]], vp.y, L.y);
  const cz = col([O[0], O[1] - sc.z], vp.z, L.z);
  const P = (x, y, z) => {
    const wd = cx[2] * x + cy[2] * y + cz[2] * z + 1;
    return [
      ox + k * (cx[0] * x + cy[0] * y + cz[0] * z + O[0]) / wd,
      oy + k * (cx[1] * x + cy[1] * y + cz[1] * z + O[1]) / wd,
    ];
  };

  const css = getComputedStyle(canvas);
  const v = (n) => css.getPropertyValue(n).trim();
  const poly = (pts, fill, stroke) => {
    ctx.beginPath();
    pts.forEach((p, i) => (i ? ctx.lineTo(p[0], p[1]) : ctx.moveTo(p[0], p[1])));
    ctx.closePath();
    if (fill) { ctx.fillStyle = fill; ctx.fill(); }
    if (stroke) { ctx.strokeStyle = stroke; ctx.lineWidth = 0.75; ctx.stroke(); }
  };
  const line = (a, b) => { ctx.beginPath(); ctx.moveTo(a[0], a[1]); ctx.lineTo(b[0], b[1]); ctx.stroke(); };
  const brand = offline ? v('--text-4') : v('--brand');

  // Y is carried by the bed: the head stays at mid-depth and the bed slides under it.
  const hy = L.y / 2;
  const by = hy - pos.y;

  // Bed — unclipped so it stays whole at either end of Y travel; the line drawing sits on top and
  // occludes it where the frame passes in front.
  poly([P(0, by, 0), P(L.x, by, 0), P(L.x, by + L.y, 0), P(0, by + L.y, 0)], v('--surface-3'), v('--border-2'));
  ctx.strokeStyle = v('--border-2');
  ctx.lineWidth = 0.5;
  for (let x = 30; x < L.x; x += 30) line(P(x, by, 0), P(x, by + L.y, 0));
  for (let y = 30; y < L.y; y += 30) line(P(0, by + y, 0), P(L.x, by + y, 0));

  // Head footprint on the bed.
  const f = P(pos.x, hy, 0);
  ctx.fillStyle = brand;
  ctx.globalAlpha = 0.35;
  ctx.beginPath();
  ctx.ellipse(f[0], f[1], 3.2 * k / 4, 1.6 * k / 4, 0, 0, Math.PI * 2);
  ctx.fill();
  ctx.globalAlpha = 1;

  // Print head: nozzle + carriage block, built in head-local coords and turned about Z by headRot.
  const rot = (sc.headRot || 0) * Math.PI / 180;
  const rc = Math.cos(rot), rs = Math.sin(rot);
  const H = (u, w2, z) => P(pos.x + u * rc - w2 * rs, hy + u * rs + w2 * rc, z);
  const x0 = -w, x1 = w, y0 = -d, y1 = d;
  const zb = pos.z + nz, zt = zb + h;
  const tipP = P(pos.x, hy, pos.z);
  ctx.setLineDash([2, 2]);
  ctx.strokeStyle = brand;
  ctx.lineWidth = 0.75;
  line(tipP, f);
  ctx.setLineDash([]);

  // Every face is wound counter-clockwise seen from outside, so a face points at the viewer when
  // its screen polygon winds negative (y-down); only those are drawn. Shade by world-facing
  // direction so rotation keeps the lighting.
  const facing = (pts) => {
    let A = 0;
    pts.forEach((p, i) => { const q = pts[(i + 1) % pts.length]; A += p[0] * q[1] - q[0] * p[1]; });
    return A < 0;
  };
  const edge = v('--border-2');
  const shade = (nx, ny, nzn) => (nzn ? v('--surface')
    : Math.abs(nx * rc - ny * rs) > Math.abs(nx * rs + ny * rc) ? v('--surface-4') : v('--surface-3'));
  [
    [[H(x0, y0, zt), H(x1, y0, zt), H(x1, y1, zt), H(x0, y1, zt)], 0, 0, 1], // top
    [[H(x0, y0, zb), H(x0, y1, zb), H(x1, y1, zb), H(x1, y0, zb)], 0, 0, -1], // bottom
    [[H(x0, y0, zb), H(x1, y0, zb), H(x1, y0, zt), H(x0, y0, zt)], 0, -1, 0], // front
    [[H(x0, y1, zb), H(x0, y1, zt), H(x1, y1, zt), H(x1, y1, zb)], 0, 1, 0], // back
    [[H(x1, y0, zb), H(x1, y1, zb), H(x1, y1, zt), H(x1, y0, zt)], 1, 0, 0], // right
    [[H(x0, y0, zb), H(x0, y0, zt), H(x0, y1, zt), H(x0, y1, zb)], -1, 0, 0], // left
  ].forEach(([pts, nx, ny, nzn]) => { if (facing(pts)) poly(pts, shade(nx, ny, nzn), edge); });

  // Nozzle: four-sided cone under the block.
  const cb = [[-4, -4], [4, -4], [4, 4], [-4, 4]];
  cb.forEach((c0, i) => {
    const c1 = cb[(i + 1) % 4];
    const tri = [H(c1[0], c1[1], zb), H(c0[0], c0[1], zb), tipP];
    if (facing(tri)) poly(tri, i % 2 ? v('--text-2') : v('--text-3'), null);
  });
}

/**
 * `<machine-scene .printer=${summary}>` — the Monitor idle page's centrepiece: the printer's own
 * line drawing, centred and as large as the canvas allows, with a canvas-drawn bed and print head
 * behind it. Ported from `Monitor.jsx`'s `MachineArt`.
 *
 * The head is drawn at `position` (mm, the printer's last reported head position — see
 * `PrinterStateDetail`), or at the design's idle pose while none is known. It repaints on resize,
 * on a new position and when the light/dark theme flips. RoboxPRO gets its
 * own drawing and rotated head; every other model uses the Robox drawing.
 */
class MachineScene extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    offline: { type: Boolean, reflect: true },
    /** @type {?{x: number, y: number, z: number}} */
    position: { type: Object },
  };

  static styles = css`
    :host {
      position: absolute;
      inset: 0;
      display: grid;
      place-items: center;
      padding: 28px;
      pointer-events: none;
    }

    .frame {
      position: relative;
      width: 70%;
      height: 70%;
    }

    canvas,
    svg {
      position: absolute;
      inset: 0;
      width: 100%;
      height: 100%;
    }

    svg {
      fill: var(--model-mid);
    }
    :host([offline]) svg {
      fill: var(--surface-3);
    }
  `;

  #resize = new ResizeObserver(() => this.#draw());
  #theme = new MutationObserver(() => this.#draw());
  #scheme = window.matchMedia('(prefers-color-scheme: dark)');
  #onScheme = () => this.#draw();

  constructor() {
    super();
    this.printer = null;
    this.offline = false;
    this.position = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this.#theme.observe(document.body, { attributes: true, attributeFilter: ['class'] });
    this.#scheme.addEventListener('change', this.#onScheme);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#resize.disconnect();
    this.#theme.disconnect();
    this.#scheme.removeEventListener('change', this.#onScheme);
  }

  #machine() {
    return isProModel(this.printer) ? MACHINES.RoboxPro : MACHINES.Robox;
  }

  firstUpdated() {
    this.#resize.observe(this.shadowRoot.querySelector('canvas'));
  }

  updated() {
    this.#draw();
  }

  #draw() {
    const canvas = this.shadowRoot?.querySelector('canvas');
    if (!canvas || !canvas.getBoundingClientRect().width) return;
    drawMachineScene(canvas, this.#machine(), this.offline, this.position, this.printer?.printVolume);
  }

  render() {
    const machine = this.#machine();
    const [, , vw, vh] = machine.vb.split(' ').map(Number);
    return html`
      <div class="frame" style=${styleMap({ maxWidth: '574px', maxHeight: `${(574 * vh) / vw}px` })}>
        <canvas aria-hidden="true"></canvas>
        <svg viewBox=${machine.vb} preserveAspectRatio="xMidYMid meet" aria-hidden="true">${unsafeSVG(machine.art)}</svg>
      </div>
    `;
  }
}

customElements.define('machine-scene', MachineScene);
