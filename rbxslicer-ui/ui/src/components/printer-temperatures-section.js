import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/temp-card.js';
import { nozzleHeaterCount } from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrinterStateDetail} PrinterStateDetail */
/** @typedef {import('../bridge/bridge-contract.js').HeaterStateSummary} HeaterStateSummary */

/**
 * `<printer-temperatures-section .printer=${summary} .live=${detail}>` — the "Temperatures"
 * side-panel section: Nozzle 1, Nozzle 2, Bed and Chamber `temp-card`s in the design's 2x2 grid.
 *
 * Needs the detail push (`live`, a `PrinterStateDetail` already matched to `printer` by the
 * caller) for readings, so today only the Monitor page uses it, as in the design. A single-heater
 * head dims Nozzle 2 as "not fitted"; the chamber is automatic (`AUTO` dial). The dials are
 * rendered in their disabled state (`adjustable` false) because no heater command exists yet.
 */
class PrinterTemperaturesSection extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    /** @type {?PrinterStateDetail} */
    live: { type: Object },
    last: { type: Boolean },
  };

  static styles = css`
    .grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: var(--sp-3);
    }
  `;

  /** @param {string} name @param {?HeaterStateSummary} heater */
  #heater(name, heater) {
    return html`<temp-card name=${name} .value=${heater ? heater.current : '—'}
      .targetTemp=${heater ? heater.target : undefined}
      .heaterOn=${heater ? heater.mode !== 'OFF' : false}></temp-card>`;
  }

  render() {
    const live = this.live;
    const heaters = nozzleHeaterCount(this.printer?.head);
    const nozzle2Missing = heaters === 1;
    return html`
      <side-panel-section title="Temperatures" ?last=${this.last}>
        <div class="grid">
          ${this.#heater('Nozzle 1', live?.nozzle0)}
          ${nozzle2Missing
            ? html`<temp-card name="Nozzle 2" value="—" dimmed .heaterOn=${false}
                title="${this.printer.head.typeCode} has a single nozzle heater"></temp-card>`
            : this.#heater('Nozzle 2', live?.nozzle1)}
          ${this.#heater('Bed', live?.bed)}
          <temp-card name="Chamber" .value=${live ? live.ambient.current : '—'}
            toggleName="Chamber" .toggleable=${false}></temp-card>
        </div>
      </side-panel-section>
    `;
  }
}

customElements.define('printer-temperatures-section', PrinterTemperaturesSection);
