import { LitElement, html, css, svg } from 'lit';

/**
 * Geometry of the jog dial, from `Monitor.jsx`'s `RBX_DIAL`: a 240px square, a centre home button
 * of radius `r0 - 3.2`, and three wedges between radius `r0` and `r1`.
 */
const DIAL = { size: 240, c: 120, r0: 24, r1: 42.4 };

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
 * The three axis wedges are still **inert**: the design's click-to-home-one-axis, drag-out-to-jog
 * and arrow-key stepping are not ported because no per-axis motion command exists yet, so they
 * render in the design's disabled look (dim glyphs, no hover) with an explanatory title, rather
 * than pretending to respond. When jog lands, the pointer/keyboard handlers from the design
 * source go on the wedge `<g>` elements below and fire `jog`/`home` events.
 */
class AxisGizmo extends LitElement {
  static properties = {
    /** Whether the home button can be activated right now. */
    disabled: { type: Boolean, reflect: true },
    /** Shown as the home button's title while `disabled`. */
    disabledReason: { type: String, attribute: 'disabled-reason' },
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

  connectedCallback() {
    super.connectedCallback();
    this.#resize.observe(this);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#resize.disconnect();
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

  render() {
    return html`
      <div class="dial">
        <svg viewBox="0 0 ${DIAL.size} ${DIAL.size}" width=${DIAL.size} height=${DIAL.size}>
          ${ARMS.map((arm) => {
            const [lx, ly] = point(arm.deg, (DIAL.r0 + DIAL.r1) / 2);
            return svg`
              <g role="img" aria-disabled="true" aria-label="Jog ${arm.axis.toUpperCase()} (not available yet)">
                <title>Jog ${arm.axis.toUpperCase()} isn't wired up yet</title>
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
        </svg>
      </div>
    `;
  }
}

customElements.define('axis-gizmo', AxisGizmo);
