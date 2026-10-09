import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import '../design-system/rbx-toggle.js';

/** @typedef {import('../bridge/bridge-contract.js').LightStateSummary} LightStateSummary */

const WHITE = '#FFFFFF';

/**
 * `<printer-lights .lights=${state} colour="#534AB7">` — the lights strip in the Monitor canvas's
 * top-right corner. Ported from `Monitor.jsx`'s `PrinterLights`: a Daylight pill (sets the chamber
 * light to white and on, pressed again returns it to the printer's colour), a Chamber light
 * toggle carrying a colour swatch, and a Head light toggle.
 *
 * Presentational: it renders `lights` and fires events, it never calls the bridge (Rule B-5) —
 * `monitor-idle-mode.js` owns the round trip. Nothing flips locally; a toggle only changes once
 * the printer acknowledged and the new `lights` arrive by push, so what's shown is what was sent.
 *
 * `lights` is `null` when the host hasn't commanded the lights since the printer connected. The
 * printer never reports light state, so that is *unknown*: the chamber light is assumed on (the
 * host sets the printer's colour on connect) and the head light off, the strip says so in its
 * title, and the controls stay usable.
 *
 * Events (both `bubbles` + `composed`):
 * - `chamber-light-change` — `detail: { on: boolean, daylight: boolean }`
 * - `head-light-change` — `detail: { on: boolean }`
 *
 * `disabled` (printer offline/not connected) and `busy` (a command is in flight) both lock every
 * control; `error` shows the last failed command's message under the rows.
 */
class PrinterLights extends LitElement {
  static properties = {
    /** @type {?LightStateSummary} */
    lights: { type: Object },
    /** The printer's own colour as `#RRGGBB`, the chamber swatch's colour when not Daylight. */
    colour: { type: String },
    disabled: { type: Boolean, reflect: true },
    busy: { type: Boolean },
    error: { type: String },
  };

  static styles = css`
    :host {
      position: absolute;
      top: 12px;
      right: 12px;
      z-index: 3;
      background: var(--surface);
      box-shadow: var(--ring-hairline);
      border-radius: var(--r-md);
      padding: var(--sp-4) var(--sp-5);
    }

    .rows {
      display: flex;
      flex-direction: column;
      align-items: flex-end;
      gap: var(--sp-3);
    }

    .row {
      display: flex;
      align-items: center;
      gap: var(--sp-4);
    }

    .label {
      font-size: var(--fs-11);
      color: var(--text-2);
      white-space: nowrap;
    }
    :host([disabled]) .label {
      color: var(--text-4);
    }

    .group {
      display: flex;
      align-items: center;
      gap: var(--sp-3);
    }

    .swatch {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      flex-shrink: 0;
      box-shadow: inset 0 0 0 0.5px var(--border-2);
    }
    .swatch.lit {
      box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.25);
    }

    .daylight {
      display: flex;
      align-items: center;
      gap: 5px;
      height: 20px;
      padding: 0 var(--sp-4);
      border-radius: 10px;
      border: none;
      font: inherit;
      font-size: var(--fs-11);
      color: var(--text-2);
      background: var(--surface-2);
      box-shadow: var(--ring-hairline);
      cursor: pointer;
    }
    .daylight:hover:not(:disabled) {
      background: var(--surface-3);
    }
    .daylight[aria-pressed='true'] {
      color: var(--text);
      background: var(--surface);
      box-shadow: var(--ring-hairline), 0 0 0 2px var(--surface-3);
    }
    .daylight:disabled {
      opacity: 0.5;
      cursor: default;
    }
    .daylight:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .daylight .swatch {
      background: #fff; /* the light colour sent to the printer, not a theme colour */
      box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.25);
    }

    .error {
      max-width: 220px;
      margin-top: var(--sp-3);
      font-size: var(--fs-11);
      color: var(--danger);
      text-align: right;
    }
  `;

  constructor() {
    super();
    this.lights = null;
    this.colour = '';
    this.disabled = false;
    this.busy = false;
    this.error = '';
  }

  #emit(name, detail) {
    this.dispatchEvent(new CustomEvent(name, { detail, bubbles: true, composed: true }));
  }

  render() {
    const locked = this.disabled || this.busy;
    const chamber = !this.disabled && (this.lights ? !!this.lights.chamber : true);
    const daylight = chamber && !!this.lights?.daylight;
    const head = !this.disabled && !!this.lights?.head;
    const swatch = daylight ? WHITE : (this.colour || 'transparent');
    const title = this.lights ? '' : "The printer doesn't report its light state, so the chamber light is assumed on and the head light off until changed";

    return html`
      <div class="rows" title=${title}>
        <div class="row">
          <button type="button" class="daylight" ?disabled=${locked} aria-pressed=${daylight}
            title=${daylight ? 'Switch chamber light back to the printer colour' : 'Set chamber light to white and switch it on'}
            @click=${() => this.#emit('chamber-light-change', { on: true, daylight: !daylight })}>
            <span class="swatch" aria-hidden="true"></span>Daylight
          </button>
          <span class="group">
            <span class="swatch ${chamber ? 'lit' : ''}" aria-hidden="true"
              style=${styleMap({ background: chamber ? swatch : 'transparent' })}></span>
            <span class="label">Chamber light</span>
          </span>
          <rbx-toggle label="Chamber light" ?checked=${chamber} ?disabled=${locked}
            @toggle-change=${(e) => this.#emit('chamber-light-change', { on: e.detail.checked, daylight: false })}></rbx-toggle>
        </div>
        <div class="row">
          <span class="label">Head light</span>
          <rbx-toggle label="Print head light" ?checked=${head} ?disabled=${locked}
            @toggle-change=${(e) => this.#emit('head-light-change', { on: e.detail.checked })}></rbx-toggle>
        </div>
      </div>
      ${this.error ? html`<div class="error" role="alert">${this.error}</div>` : ''}
    `;
  }
}

customElements.define('printer-lights', PrinterLights);
