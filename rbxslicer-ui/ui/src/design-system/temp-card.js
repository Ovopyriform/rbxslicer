import { LitElement, html, css, svg, nothing } from 'lit';

/**
 * `<temp-card name="Nozzle 1" .value=${215} .targetTemp=${215} adjustable>` — one heater's readout
 * plus its round target dial. Ported from `components/hardware/TempCard.jsx`, prop names matching
 * `TempCard.d.ts`.
 *
 * The dial is a spring-return knob: press and turn it (up to 140° either way) and the target ramps
 * from where it was — slowly just past the 8° dead zone, ~80°/s at the stop — then the knob springs
 * back. A press that never leaves the dead zone is a click and toggles the heater, as do Enter and
 * Space; Arrow keys step the target by 1 (10 with Shift). The pending value shows in the brand
 * colour with a "target" line and is committed 900 ms after the last input.
 *
 * Nothing here talks to the printer and nothing flips locally: it fires `target-change`
 * (`detail: { target }`) and `heater-toggle` (`detail: { on }`), both bubbling and composed, and
 * the owner round-trips them. The dial then just shows whatever `heaterOn`/`targetTemp` come back.
 * With `adjustable` false the dial renders as the design's disabled state (dashed ring, no needle)
 * and ignores every gesture — `disabledReason`, when given, becomes its title.
 *
 * - `target` is a pre-formatted fallback line (e.g. "standby"), used when `targetTemp` isn't a
 *   number. With a numeric `targetTemp` the line reads "215°" and disappears once the reading is
 *   within 2° of target, or while the heater is off.
 * - `toggleable=false` marks an automatically managed channel (chamber): the dial reads AUTO, a
 *   click does nothing, but the target can still be turned or stepped.
 * - `min`/`max` clamp the pending target.
 * - `dimmed` is the design's 0.5-opacity wrapper for a heater that isn't fitted.
 */
class TempCard extends LitElement {
  static properties = {
    name: { type: String },
    value: {}, // number, or '—' while unknown
    unit: { type: String },
    target: { type: String },
    targetTemp: { type: Number },
    adjustable: { type: Boolean },
    heaterOn: { type: Boolean },
    toggleName: { type: String },
    toggleable: { type: Boolean },
    dimmed: { type: Boolean, reflect: true },
    min: { type: Number },
    max: { type: Number },
    disabledReason: { type: String },
    _pending: { state: true },
    _angle: { state: true },
    _dragging: { state: true },
  };

  static styles = css`
    :host {
      display: block;
      background: var(--surface-2);
      border-radius: var(--r-md);
      padding: var(--sp-5) var(--sp-5) var(--sp-5) var(--sp-6);
    }
    :host([dimmed]) {
      opacity: 0.5;
    }

    .row {
      display: flex;
      align-items: center;
      gap: var(--sp-3);
    }

    .readout {
      min-width: 0;
      flex: 1;
    }

    .name {
      font-size: var(--fs-10);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      white-space: nowrap;
    }

    .value {
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      line-height: 1.2;
      margin-top: var(--sp-2);
      color: var(--text);
    }

    .unit {
      font-size: var(--fs-12);
      color: var(--text-3);
      font-weight: 400;
    }

    .target {
      font-size: var(--fs-10);
      color: var(--text-3);
      margin-top: var(--sp-1);
      white-space: nowrap;
      min-height: 13px;
    }

    .dial {
      width: 48px;
      height: 48px;
      flex-shrink: 0;
      border-radius: 50%;
      user-select: none;
      outline: none;
      touch-action: none;
    }
    .dial.live {
      cursor: grab;
    }
    .dial.live.dragging {
      cursor: grabbing;
    }
    .dial:focus-visible {
      box-shadow: 0 0 0 2px var(--brand-bg);
    }
    .arc {
      fill: none;
      stroke-width: 2;
      stroke-linecap: round;
    }
    .arc.up {
      stroke: var(--danger);
    }
    .arc.down {
      stroke: var(--info);
    }
    .value.pending,
    .value.pending .unit,
    .target.pending {
      color: var(--brand);
    }
    svg {
      display: block;
      overflow: visible;
    }
    .face-live {
      fill: var(--surface);
    }
    .face-off {
      fill: transparent;
    }
    .ring {
      stroke: var(--border-2);
      stroke-width: 1;
    }
    .needle {
      stroke: var(--text-2);
      stroke-width: 2;
      stroke-linecap: round;
    }
    text {
      font-family: inherit;
      font-size: 7.5px;
      font-weight: 600;
      letter-spacing: 0.06em;
      text-anchor: middle;
      fill: var(--text-3);
    }
    text.on {
      fill: var(--text);
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.value = '—';
    this.unit = '°C';
    this.target = '';
    this.targetTemp = undefined;
    this.adjustable = false;
    this.heaterOn = true;
    this.toggleName = 'Heater';
    this.toggleable = true;
    this.dimmed = false;
    this.min = 0;
    this.max = 300;
    this.disabledReason = '';
    this._pending = null;
    this._angle = 0;
    this._dragging = false;
  }

  /** Gesture bookkeeping that must not trigger a render. `angle`/`pending` here are the
   *  authoritative values; `_angle`/`_pending` mirror them for rendering. */
  #r = { angle: 0, pending: null, down: false, moved: false, engaged: false };
  #commitTimer = 0;

  disconnectedCallback() {
    super.disconnectedCallback();
    clearTimeout(this.#commitTimer);
    cancelAnimationFrame(this.#r.raf);
    cancelAnimationFrame(this.#r.spring);
  }

  static #LIMIT = 140;
  static #DEAD = 8;

  #clamp(v) {
    return Math.max(this.min, Math.min(this.max, v));
  }

  /** What the next step/turn starts from: the pending value, else the target, else the reading. */
  #base() {
    const r = this.#r;
    if (r.pending !== null) return r.pending;
    const t = this.#targetNumber();
    if (Number.isFinite(t)) return t;
    return typeof this.value === 'number' ? this.value : 0;
  }

  #setPending(v) {
    this.#r.pending = v;
    this._pending = v;
  }

  #commitLater() {
    clearTimeout(this.#commitTimer);
    this.#commitTimer = setTimeout(() => {
      const v = this.#r.pending;
      this.#r.pending = null;
      this._pending = null;
      if (v !== null) this.#fire('target-change', { target: v });
    }, 900);
  }

  #fire(type, detail) {
    this.dispatchEvent(new CustomEvent(type, { detail, bubbles: true, composed: true }));
  }

  #toggle() {
    if (!this.toggleable) return;
    this.#fire('heater-toggle', { on: !this.heaterOn });
  }

  /** The turn ramps the pending target: ~1.5°/s just past the dead zone, ~80°/s at the stop. */
  #loop = (t) => {
    const r = this.#r;
    const dt = r.last == null ? 0 : Math.min(0.05, (t - r.last) / 1000);
    r.last = t;
    const mag = Math.abs(r.angle);
    if (mag > TempCard.#DEAD) {
      const s = Math.sign(r.angle);
      if (!r.engaged || r.dir !== s) {
        r.engaged = true;
        r.dir = s;
        r.origin = this.#base();
        r.acc = s;
      } else {
        const k = (mag - TempCard.#DEAD) / (TempCard.#LIMIT - TempCard.#DEAD);
        r.acc += s * (1.5 + 78 * k * k) * dt;
      }
      const next = this.#clamp(Math.round(r.origin + Math.trunc(r.acc)));
      if (next !== r.pending) this.#setPending(next);
    } else {
      r.engaged = false;
    }
    r.raf = requestAnimationFrame(this.#loop);
  };

  #pointAngle(e) {
    const b = this.#r.el.getBoundingClientRect();
    const x = e.clientX - (b.left + b.width / 2);
    const y = e.clientY - (b.top + b.height / 2);
    return { a: (Math.atan2(x, -y) * 180) / Math.PI, d: Math.hypot(x, y) };
  }

  #onPointerDown(e) {
    if (!this.adjustable || e.button > 0) return;
    e.preventDefault();
    const r = this.#r;
    r.el = e.currentTarget;
    try {
      r.el.setPointerCapture(e.pointerId);
    } catch {
      // not an active pointer (a synthetic event) — the gesture still works without capture
    }
    r.el.focus();
    cancelAnimationFrame(r.spring);
    clearTimeout(this.#commitTimer);
    r.down = true;
    r.moved = false;
    r.prev = this.#pointAngle(e).a;
    r.sx = e.clientX;
    r.sy = e.clientY;
    r.last = null;
    r.engaged = false;
    this._dragging = true;
    r.raf = requestAnimationFrame(this.#loop);
  }

  #onPointerMove(e) {
    const r = this.#r;
    if (!r.down) return;
    if (Math.hypot(e.clientX - r.sx, e.clientY - r.sy) > 4) r.moved = true;
    const p = this.#pointAngle(e);
    if (p.d < 5) return;
    let d = p.a - r.prev;
    if (d > 180) d -= 360;
    if (d < -180) d += 360;
    r.prev = p.a;
    r.angle = Math.max(-TempCard.#LIMIT, Math.min(TempCard.#LIMIT, r.angle + d));
    this._angle = r.angle;
  }

  #onPointerUp() {
    const r = this.#r;
    if (!r.down) return;
    r.down = false;
    cancelAnimationFrame(r.raf);
    this._dragging = false;
    if (!r.moved && Math.abs(r.angle) < TempCard.#DEAD) this.#toggle();
    const from = r.angle;
    const t0 = performance.now();
    const spring = (t) => {
      const p = Math.min(1, (t - t0) / 220);
      const ease = 1 - Math.pow(1 - p, 3);
      r.angle = from * (1 - ease);
      this._angle = r.angle;
      if (p < 1) r.spring = requestAnimationFrame(spring);
    };
    r.spring = requestAnimationFrame(spring);
    if (r.pending !== null) this.#commitLater();
  }

  #onKeyDown(e) {
    if (!this.adjustable) return;
    const k = e.key;
    if (k === 'Enter' || k === ' ') {
      e.preventDefault();
      this.#toggle();
      return;
    }
    const d = k === 'ArrowUp' || k === 'ArrowRight' ? 1 : k === 'ArrowDown' || k === 'ArrowLeft' ? -1 : 0;
    if (!d) return;
    e.preventDefault();
    this.#setPending(this.#clamp(this.#base() + d * (e.shiftKey ? 10 : 1)));
    this.#commitLater();
  }

  #targetNumber() {
    if (typeof this.targetTemp === 'number') return this.targetTemp;
    const m = /-?\d+(\.\d+)?/.exec(this.target || '');
    return m ? parseFloat(m[0]) : NaN;
  }

  #targetLine() {
    if (this._pending !== null) return 'target';
    if (!this.heaterOn) return null;
    const t = this.#targetNumber();
    const met = typeof this.value === 'number' && Number.isFinite(t) && Math.abs(this.value - t) < 2;
    if (met) return null;
    return Number.isFinite(t) ? `${t}°` : this.target;
  }

  #dialTitle() {
    const state = this.heaterOn ? 'on' : 'off';
    if (!this.adjustable) {
      if (this.disabledReason) return this.disabledReason;
      return this.toggleable ? `${this.toggleName} ${state}` : `${this.toggleName} is automatic`;
    }
    const lname = this.toggleName.toLowerCase();
    return this.toggleable
      ? `Turn to set target · click to turn ${lname} ${this.heaterOn ? 'off' : 'on'}`
      : `${this.toggleName} is automatic · turn to set target`;
  }

  /** An SVG arc along the dial's ring from angle `a1` to `a2` degrees (0 = 12 o'clock, clockwise). */
  static #arc(a1, a2) {
    const c = 24;
    const K = 21;
    const pt = (a) => [c + K * Math.sin((a * Math.PI) / 180), c - K * Math.cos((a * Math.PI) / 180)];
    const [x1, y1] = pt(a1);
    const [x2, y2] = pt(a2);
    return `M${x1} ${y1}A${K} ${K} 0 ${a2 - a1 > 180 ? 1 : 0} 1 ${x2} ${y2}`;
  }

  render() {
    const label = !this.toggleable ? 'AUTO' : this.heaterOn ? 'ON' : 'OFF';
    const lname = this.toggleName.toLowerCase();
    const line = this.#targetLine();
    const setting = this._pending !== null;
    const shown = setting ? this._pending : this.value;
    const turned = Math.abs(this._angle) > 0.5;
    const live = this.adjustable;

    return html`
      <div class="row">
        <div class="readout">
          <div class="name">${this.name}</div>
          <div class="value ${setting ? 'pending' : ''}">${shown}<span class="unit">${this.unit}</span></div>
          <div class="target ${setting ? 'pending' : ''}">${line || ' '}</div>
        </div>
        <div class="dial ${live ? 'live' : ''} ${this._dragging ? 'dragging' : ''}"
          role="button" tabindex=${live ? 0 : -1}
          aria-pressed=${this.toggleable ? String(this.heaterOn) : nothing} aria-disabled=${!live}
          aria-label="${this.name} ${lname} ${this.toggleable ? (this.heaterOn ? 'on' : 'off') : 'automatic'}"
          title=${this.#dialTitle()}
          @pointerdown=${this.#onPointerDown} @pointermove=${this.#onPointerMove}
          @pointerup=${this.#onPointerUp} @pointercancel=${this.#onPointerUp}
          @keydown=${this.#onKeyDown}>
          <svg width="48" height="48" viewBox="0 0 48 48">
            <circle class="ring ${live ? 'face-live' : 'face-off'}" cx="24" cy="24" r="21"
              stroke-dasharray=${live ? nothing : '2 2'}></circle>
            ${turned
              ? svg`<path class="arc ${this._angle > 0 ? 'up' : 'down'}"
                  d=${this._angle > 0 ? TempCard.#arc(0, this._angle) : TempCard.#arc(this._angle, 0)}></path>`
              : ''}
            ${live
              ? svg`<line class="needle" x1="24" y1="5.5" x2="24" y2="10"
                  transform="rotate(${this._angle} 24 24)"></line>`
              : ''}
            <text class=${this.heaterOn && this.toggleable ? 'on' : ''} x="24" y="27">${label}</text>
          </svg>
        </div>
      </div>
    `;
  }
}

customElements.define('temp-card', TempCard);
