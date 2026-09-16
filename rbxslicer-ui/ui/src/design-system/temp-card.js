import { LitElement, html, css } from 'lit';

/**
 * `<temp-card name="Nozzle 1" value="215" target="target 215°">` — a live temperature readout.
 * Ported from `components/hardware/TempCard.jsx`, read-only variant only: the design source's
 * `adjustable`/`targetTemp`/`min`/`max`/`onTargetChange` ±1/±10 target steppers aren't ported —
 * no heater-target write path exists yet (Monitor idle status page is read-only end to end, see
 * monitor-idle-mode.js's own note). Add them back when a real write command lands.
 */
class TempCard extends LitElement {
  static properties = {
    name: { type: String },
    value: {}, // number, or '—' while unknown — see monitor-idle-mode.js
    unit: { type: String },
    target: { type: String }, // e.g. "target 215°" or "standby"; already formatted by the caller
  };

  static styles = css`
    :host {
      display: block;
      background: var(--surface-2);
      border-radius: var(--r-md);
      padding: var(--sp-5) var(--sp-6);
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
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.value = '—';
    this.unit = '°C';
    this.target = '';
  }

  render() {
    return html`
      <div class="name">${this.name}</div>
      <div class="value">${this.value}<span class="unit">${this.unit}</span></div>
      ${this.target ? html`<div class="target">${this.target}</div>` : ''}
    `;
  }
}

customElements.define('temp-card', TempCard);
