import { LitElement, html, css, svg } from 'lit';

/**
 * Geometry of the jog dial, from `Monitor.jsx`'s `RBX_DIAL`: a 240px square, a centre home button
 * of radius `r0 - 3.2`, and three wedges between radius `r0` and `r1`.
 */
const DIAL = {
  size: 240, c: 120, r0: 24, r1: 42.4,
  /** Drag distance (dial px) under which a release still counts as a plain click → home. */
  grab: 16,
  /** Drag distance at which each jog step starts, and the step (mm) each band jogs. */
  bands: [16, 36, 56, 76, 96],
  steps: [10, 20, 30, 40, 50],
};

/** The three axis wedges. Their angles sit in the axis directions of the machine drawing under
 *  the dial (Z up, Y down-left, X down-right). */
const ARMS = [
  { axis: 'z', deg: -90 },
  { axis: 'y', deg: 150 },
  { axis: 'x', deg: 30 },
];

function point(deg, r) {
  const t = (deg * Math.PI) / 180;
  return [DIAL.c + r * Math.cos(t), DIAL.c + r * Math.sin(t)];
}

/**
 * Maps how far a wedge has been dragged out along its own ray to a jog step in mm — 0 inside the
 * grab zone (a release there homes the axis), negative when dragged back through the centre.
 *
 * @param {number} d signed drag distance in dial px
 */
export function dialStep(d) {
  const a = Math.abs(d);
  if (a < DIAL.grab) return 0;
  let i = 0;
  while (i + 1 < DIAL.bands.length && a >= DIAL.bands[i + 1]) i++;
  return (d < 0 ? -1 : 1) * DIAL.steps[i];
}

function wedge(deg, half) {
  const p0 = point(deg - half, DIAL.r1);
  const p1 = point(deg + half, DIAL.r1);
  const p2 = point(deg + half, DIAL.r0);
  const p3 = point(deg - half, DIAL.r0);
  return `M${p0} A${DIAL.r1},${DIAL.r1} 0 0 1 ${p1} L${p2} A${DIAL.r0},${DIAL.r0} 0 0 0 ${p3} Z`;
}

/**
 * `<axis-gizmo>` — the round jog/homing dial in the Monitor canvas's bottom-right corner. Ported
 * from `Monitor.jsx`'s `AxisGizmo`: X/Y/Z wedges around a home-all button, scaled down to fit a
 * small canvas.
 *
 * The centre home-all button is **live**: click, Enter or Space fires a bubbling, composed
 * `home-all` event (the host makes the bridge round trip — this component never calls the bridge,
 * Rule B-5/L-7). `disabled` renders it in the design's offline look (dim glyph, no pointer cursor)
 * and swallows activation; `disabledReason` becomes its title so the control says why.
 *
 * The three axis wedges are **live**, as in the design: press one and drag out along its own ray
 * to jog — 10 mm per band up to 50 mm, negative if dragged back through the centre — and a
 * release inside the grab zone (a plain click) homes that axis. Both are bubbling, composed events
 * (`jog` with `detail: { axis, distance }`, `home` with `detail: { axis }`); the host makes the
 * bridge round trip. Enter/Space home the focused wedge, ArrowUp/ArrowRight jog +10 mm and
 * ArrowDown/ArrowLeft −10 mm. A cancelled pointer (`pointercancel`) or Escape mid-drag does
 * nothing. The wedges share the centre button's `disabled`/`disabledReason`.
 */
class AxisGizmo extends LitElement {
  static properties = {
    /** Whether the home button can be activated right now. */
    disabled: { type: Boolean, reflect: true },
    /** Shown as the home button's title while `disabled`. */
    disabledReason: { type: String, attribute: 'disabled-reason' },
    /** The drag in progress, or null — `{ axis, deg, base, d }` (see `#startDrag`). */
    _drag: { state: true },
  };

  static styles = css`
    :host {
      position: absolute;
      inset: 0;
      pointer-events: none;
    }

    .dial {
      position: absolute;
      right: 2px;
      bottom: 2px;
      width: 240px;
      height: 240px;
      transform-origin: right bottom;
    }

    svg {
      position: absolute;
      inset: 0;
      overflow: visible;
      pointer-events: auto;
    }

    .wedge {
      fill: var(--surface);
      stroke: var(--border-2);
      stroke-width: 0.5;
    }
    .arm {
      cursor: grab;
      outline: none;
      touch-action: none;
    }
    :host([disabled]) .arm {
      cursor: default;
    }
    :host(:not([disabled])) .arm:hover .wedge,
    :host(:not([disabled])) .arm:focus-visible .wedge {
      fill: var(--surface-3);
    }
    .arm:focus-visible .wedge {
      stroke: var(--info);
      stroke-width: 1.5;
    }
    .guide {
      pointer-events: none;
    }
    .guide line {
      stroke: var(--brand);
      stroke-width: 1.5;
    }
    .guide .tip {
      fill: var(--brand);
    }
    .guide .dot {
      fill: var(--text-4);
    }
    .guide .dot.on {
      fill: var(--brand);
    }
    .readout {
      position: absolute;
      transform: translate(-50%, -100%);
      background: var(--text);
      color: var(--surface);
      border-radius: var(--r-sm);
      padding: 3px 8px 4px;
      font-family: var(--font-mono);
      font-size: var(--fs-11);
      white-space: nowrap;
      pointer-events: none;
    }
    .home-disc {
      fill: var(--surface);
      stroke: var(--border-2);
      stroke-width: 0.5;
    }
    text {
      font-size: 11px;
      font-weight: 600;
      fill: var(--text-4);
      text-anchor: middle;
      dominant-baseline: central;
      user-select: none;
      pointer-events: none;
    }
    .arm text {
      fill: var(--text);
    }
    :host([disabled]) .arm text {
      fill: var(--text-4);
    }
    .home {
      cursor: pointer;
      outline: none;
    }
    :host([disabled]) .home {
      cursor: default;
    }
    .home:focus-visible .home-disc {
      stroke: var(--info);
      stroke-width: 1.5;
    }
    .home-icon {
      fill: none;
      stroke: var(--brand);
      stroke-width: 2.2;
      stroke-linecap: round;
      stroke-linejoin: round;
      pointer-events: none;
    }
    :host([disabled]) .home-icon {
      stroke: var(--text-4);
    }
  `;

  #resize = new ResizeObserver(() => this.#fit());

  constructor() {
    super();
    this.disabled = false;
    this.disabledReason = '';
    this._drag = null;
  }

  #homeAll() {
    if (this.disabled) return;
    this.dispatchEvent(new CustomEvent('home-all', { bubbles: true, composed: true }));
  }

  #onHomeKey(e) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault();
    this.#homeAll();
  }

  #homeAxis(axis) {
    if (this.disabled) return;
    this.dispatchEvent(new CustomEvent('home', { detail: { axis }, bubbles: true, composed: true }));
  }

  #jog(axis, distance) {
    if (this.disabled) return;
    this.dispatchEvent(new CustomEvent('jog', { detail: { axis, distance }, bubbles: true, composed: true }));
  }

  #onArmKey(e, axis) {
    if (e.key === 'Escape' && this._drag) {
      this.#endDrag();
      return;
    }
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      this.#homeAxis(axis);
    } else if (e.key === 'ArrowUp' || e.key === 'ArrowRight') {
      e.preventDefault();
      this.#jog(axis, 10);
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowLeft') {
      e.preventDefault();
      this.#jog(axis, -10);
    }
  }

  /** Detaches whatever window listeners the drag in progress holds; always safe to call. */
  #stopDragListeners = () => {};

  #endDrag() {
    this.#stopDragListeners();
    this.#stopDragListeners = () => {};
    this._drag = null;
  }

  /**
   * Starts a drag on one wedge. `base` is where along the ray the press landed (dial px from the
   * centre) so the guide line starts under the pointer; `d` is the pointer's signed travel along
   * the ray since the press. Listeners go on `window` so the drag follows the pointer off the
   * wedge, and are removed on release, cancel, Escape or disconnect.
   */
  #startDrag(e, axis, deg) {
    if (this.disabled || e.button > 0) return;
    e.preventDefault();
    this.#endDrag();

    const box = this.shadowRoot.querySelector('svg').getBoundingClientRect();
    const sc = box.width / DIAL.size || 1;
    const t = (deg * Math.PI) / 180;
    const ux = Math.cos(t);
    const uy = Math.sin(t);
    const x0 = e.clientX;
    const y0 = e.clientY;
    const base = ((x0 - (box.left + DIAL.c * sc)) * ux + (y0 - (box.top + DIAL.c * sc)) * uy) / sc;
    const proj = (ev) => ((ev.clientX - x0) * ux + (ev.clientY - y0) * uy) / sc;

    const move = (ev) => { this._drag = { axis, deg, base, d: proj(ev) }; };
    const up = (ev) => {
      const step = dialStep(proj(ev));
      this.#endDrag();
      if (step) this.#jog(axis, step);
      else this.#homeAxis(axis);
    };
    const cancel = () => this.#endDrag();

    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', cancel);
    this.#stopDragListeners = () => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', cancel);
    };
    this._drag = { axis, deg, base, d: 0 };
  }

  connectedCallback() {
    super.connectedCallback();
    this.#resize.observe(this);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#resize.disconnect();
    this.#endDrag();
  }

  /** Scales the 240px dial down (never up) so it always fits the canvas with a margin. */
  #fit() {
    const dial = this.shadowRoot?.querySelector('.dial');
    if (!dial) return;
    const r = this.getBoundingClientRect();
    if (!r.width || !r.height) return;
    const k = Math.min(1, (r.width - 16) / DIAL.size, (r.height - 16) / DIAL.size);
    dial.style.transform = `scale(${k})`;
  }

  firstUpdated() {
    this.#fit();
  }

  /** The drag's guide: a line from the press point to the pointer, a dot per band and an arrowhead. */
  #renderGuide() {
    const drag = this._drag;
    if (!drag) return '';
    const step = dialStep(drag.d);
    const cap = DIAL.bands[DIAL.bands.length - 1] + 14; // the line stops once 50 mm is reached
    const reach = Math.max(-cap, Math.min(cap, drag.d));
    const dir = reach < 0 ? -1 : 1;
    const [fx, fy] = point(drag.deg, drag.base);
    const [tx, ty] = point(drag.deg, drag.base + reach);
    return svg`
      <g class="guide">
        <line x1=${fx} y1=${fy} x2=${tx} y2=${ty}></line>
        ${DIAL.bands.map((band, i) => {
          const on = Math.abs(step) === DIAL.steps[i];
          const [px, py] = point(drag.deg, drag.base + dir * band);
          return svg`<circle class="dot ${on ? 'on' : ''}" cx=${px} cy=${py} r=${on ? 3 : 1.6}></circle>`;
        })}
        <path class="tip" d="M 0 -5 L 10 0 L 0 5 Z"
          transform="translate(${tx},${ty}) rotate(${drag.deg + (dir < 0 ? 180 : 0)})"></path>
      </g>`;
  }

  /** The "N mm" / "release to home X" label riding just past the arrowhead. */
  #renderReadout() {
    const drag = this._drag;
    if (!drag) return '';
    const step = dialStep(drag.d);
    const cap = DIAL.bands[DIAL.bands.length - 1] + 14;
    const reach = Math.max(-cap, Math.min(cap, drag.d));
    const dir = reach < 0 ? -1 : 1;
    const [hx, hy] = point(drag.deg, drag.base + reach + dir * 9);
    return html`<div class="readout" style="left:${hx}px;top:${hy - 14}px">${
      step ? `${Math.abs(step)} mm` : `release to home ${drag.axis.toUpperCase()}`}</div>`;
  }

  render() {
    return html`
      <div class="dial">
        <svg viewBox="0 0 ${DIAL.size} ${DIAL.size}" width=${DIAL.size} height=${DIAL.size}>
          ${ARMS.map((arm) => {
            const [lx, ly] = point(arm.deg, (DIAL.r0 + DIAL.r1) / 2);
            return svg`
              <g class="arm" role="button" tabindex=${this.disabled ? -1 : 0} data-axis=${arm.axis}
                aria-label="Home ${arm.axis.toUpperCase()} — or drag out to jog, arrow keys step 10 mm"
                aria-disabled=${this.disabled ? 'true' : 'false'}
                @pointerdown=${(e) => this.#startDrag(e, arm.axis, arm.deg)}
                @keydown=${(e) => this.#onArmKey(e, arm.axis)}>
                <title>${this.disabled && this.disabledReason ? this.disabledReason : `Jog ${arm.axis.toUpperCase()} — click to home, drag out to move`}</title>
                <path class="wedge" d=${wedge(arm.deg, 57.2)}></path>
                <text x=${lx} y=${ly}>${arm.axis.toUpperCase()}</text>
              </g>`;
          })}
          <g class="home" role="button" tabindex=${this.disabled ? -1 : 0}
            aria-label="Home all axes" aria-disabled=${this.disabled ? 'true' : 'false'}
            @click=${this.#homeAll} @keydown=${this.#onHomeKey}>
            <title>${this.disabled && this.disabledReason ? this.disabledReason : 'Home all axes'}</title>
            <circle class="home-disc" cx=${DIAL.c} cy=${DIAL.c} r=${DIAL.r0 - 3.2}></circle>
            <g class="home-icon" transform="translate(${DIAL.c - 7},${DIAL.c - 7}) scale(0.5833)">
              <path d="M3 10.5 12 3l9 7.5"></path>
              <path d="M5 9v11h14V9"></path>
              <path d="M10 20v-6h4v6"></path>
            </g>
          </g>
          ${this.#renderGuide()}
        </svg>
        ${this.#renderReadout()}
      </div>
    `;
  }
}

customElements.define('axis-gizmo', AxisGizmo);
