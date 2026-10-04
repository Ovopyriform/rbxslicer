import { LitElement, html, css, svg, nothing } from 'lit';

/**
 * `<temp-card name="Nozzle 1" .value=${215} .targetTemp=${215}>` — one heater's readout plus its
 * round target dial. Ported from `components/hardware/TempCard.jsx`.
 *
 * What's ported: the whole visual — uppercase name, big value + unit, the small target line, and
 * the 48px dial with its ON / OFF / AUTO label (dashed outline when `adjustable` is false, solid
 * with a needle when true). The prop names match `TempCard.d.ts` so wiring later is additive.
 *
 * What is deliberately inert: the dial's spring-return turn-to-set-target gesture, click-to-toggle
 * and arrow-key stepping, and the pending-target readout that goes with them. No heater write
 * path exists yet, so `onTargetChange`/`onHeaterToggle` are not accepted and consumers pass
 * `adjustable=false` — the dial renders as the design's own disabled state instead of pretending
 * to respond. When a command lands, this is where the pointer/keyboard handlers go (the design
 * source is the reference), firing `target-change`/`heater-toggle` events.
 *
 * - `target` is a pre-formatted fallback line (e.g. "standby"), used when `targetTemp` isn't a
 *   number. With a numeric `targetTemp` the line reads "215°" and disappears once the reading is
 *   within 2° of target, or while the heater is off.
 * - `toggleable=false` marks an automatically managed channel (chamber): the dial reads AUTO.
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
  }

  #targetNumber() {
    if (typeof this.targetTemp === 'number') return this.targetTemp;
    const m = /-?\d+(\.\d+)?/.exec(this.target || '');
    return m ? parseFloat(m[0]) : NaN;
  }

  #targetLine() {
    if (!this.heaterOn) return null;
    const t = this.#targetNumber();
    const met = typeof this.value === 'number' && Number.isFinite(t) && Math.abs(this.value - t) < 2;
    if (met) return null;
    return Number.isFinite(t) ? `${t}°` : this.target;
  }

  #dialTitle() {
    const state = this.heaterOn ? 'on' : 'off';
    if (!this.toggleable) return `${this.toggleName} is automatic`;
    return `${this.toggleName} ${state}`;
  }

  render() {
    const label = !this.toggleable ? 'AUTO' : (this.heaterOn ? 'ON' : 'OFF');
    const lname = this.toggleName.toLowerCase();
    const line = this.#targetLine();

    return html`
      <div class="row">
        <div class="readout">
          <div class="name">${this.name}</div>
          <div class="value">${this.value}<span class="unit">${this.unit}</span></div>
          <div class="target">${line || ' '}</div>
        </div>
        <div class="dial" role="img" aria-disabled=${!this.adjustable}
          aria-label="${this.name} ${lname} ${label.toLowerCase()}" title=${this.#dialTitle()}>
          <svg width="48" height="48" viewBox="0 0 48 48">
            <circle class="ring ${this.adjustable ? 'face-live' : 'face-off'}" cx="24" cy="24" r="21"
              stroke-dasharray=${this.adjustable ? nothing : '2 2'}></circle>
            ${this.adjustable ? svg`<line class="needle" x1="24" y1="5.5" x2="24" y2="10"></line>` : ''}
            <text class=${this.heaterOn && this.toggleable ? 'on' : ''} x="24" y="27">${label}</text>
          </svg>
        </div>
      </div>
    `;
  }
}

customElements.define('temp-card', TempCard);
