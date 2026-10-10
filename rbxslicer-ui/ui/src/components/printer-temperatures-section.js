import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/temp-card.js';
import { nozzleHeaterCount, nozzleMaxTemperature } from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrinterStateDetail} PrinterStateDetail */
/** @typedef {import('../bridge/bridge-contract.js').HeaterStateSummary} HeaterStateSummary */

// Dial ceilings for the heaters with no per-printer definition behind them; a nozzle's ceiling is
// its head's own maximum (`HeadStateSummary#maxTemperatures`), which the host also enforces.
const BED_MAX_C = 150;
const CHAMBER_MAX_C = 60;

/**
 * `<printer-temperatures-section .printer=${summary} .live=${detail}>` — the "Temperatures"
 * side-panel section: Nozzle 1, Nozzle 2, Bed and Chamber `temp-card`s in the design's 2x2 grid.
 *
 * Needs the detail push (`live`, a `PrinterStateDetail` already matched to `printer` by the
 * caller) for readings, so today only the Monitor page uses it, as in the design. A single-heater
 * head dims Nozzle 2 as "not fitted"; the chamber is automatic (`AUTO` dial, target only).
 *
 * The dials are live unless `disabledReason` is set (then they render disabled with it as their
 * title). Gestures are re-emitted keyed by heater id and nothing is applied here — the owner makes
 * the bridge call and the result arrives back as `live`: `heater-target-change`
 * (`detail: { heater, target }`) and `heater-power-change` (`detail: { heater, on }`), `heater`
 * being `nozzle0`/`nozzle1`/`bed`/`ambient`. A failure is shown under the grid via `error`.
 * While a heater is in `FIRST_LAYER` mode its first-layer target is the one shown, matching which
 * target the host's write edits.
 *
 * A nozzle dial's ceiling is its head's own maximum (`HeadStateSummary#maxTemperatures`, by heater
 * index); with no resolved head the nozzle dials are disabled ("No known print head") rather than
 * guessing one. Bed and chamber ceilings are constants below.
 */
class PrinterTemperaturesSection extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    /** @type {?PrinterStateDetail} */
    live: { type: Object },
    last: { type: Boolean },
    /** @type {string} why the dials can't be used right now; '' when they can */
    disabledReason: { type: String },
    /** @type {string} a failed heater command's message, shown under the grid */
    error: { type: String },
  };

  static styles = css`
    .grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: var(--sp-3);
    }
    .error {
      margin-top: var(--sp-3);
      font-size: var(--fs-11);
      color: var(--danger);
    }
  `;

  constructor() {
    super();
    this.disabledReason = '';
    this.error = '';
  }

  /** @param {string} reason why this card's dial can't be used, '' if it can */
  #adjustable(reason) {
    return !reason && !!this.live;
  }

  /** @param {string} heater */
  #onTarget(heater, e) {
    e.stopPropagation();
    this.dispatchEvent(new CustomEvent('heater-target-change',
      { detail: { heater, target: e.detail.target }, bubbles: true, composed: true }));
  }

  /** @param {string} heater */
  #onPower(heater, e) {
    e.stopPropagation();
    this.dispatchEvent(new CustomEvent('heater-power-change',
      { detail: { heater, on: e.detail.on }, bubbles: true, composed: true }));
  }

  /** The target to show: the first-layer one while the heater holds it, else the normal one. */
  static #shownTarget(heater) {
    if (!heater) return undefined;
    return heater.mode === 'FIRST_LAYER' && heater.firstLayerTarget > 0 ? heater.firstLayerTarget : heater.target;
  }

  /** @param {string} name @param {string} id @param {?HeaterStateSummary} heater
   *  @param {?number} max the dial's ceiling in °C; `null` when unknown (a nozzle with no resolved head) */
  #heater(name, id, heater, max) {
    const reason = this.disabledReason || (max == null ? 'No known print head' : '');
    return html`<temp-card name=${name} .value=${heater ? heater.current : '—'}
      .targetTemp=${PrinterTemperaturesSection.#shownTarget(heater)}
      .heaterOn=${heater ? heater.mode !== 'OFF' : false}
      .adjustable=${this.#adjustable(reason)} .disabledReason=${reason}
      .toggleName=${name} .min=${0} .max=${max ?? 0}
      @target-change=${(e) => this.#onTarget(id, e)}
      @heater-toggle=${(e) => this.#onPower(id, e)}></temp-card>`;
  }

  render() {
    const live = this.live;
    const heaters = nozzleHeaterCount(this.printer?.head);
    const nozzle2Missing = heaters === 1;
    const chamberTarget = live && live.ambient.target > 0 ? live.ambient.target : undefined;
    return html`
      <side-panel-section title="Temperatures" ?last=${this.last}>
        <div class="grid">
          ${this.#heater('Nozzle 1', 'nozzle0', live?.nozzle0, nozzleMaxTemperature(this.printer?.head, 0))}
          ${nozzle2Missing
            ? html`<temp-card name="Nozzle 2" value="—" dimmed .heaterOn=${false}
                title="${this.printer.head.typeCode} has a single nozzle heater"></temp-card>`
            : this.#heater('Nozzle 2', 'nozzle1', live?.nozzle1, nozzleMaxTemperature(this.printer?.head, 1))}
          ${this.#heater('Bed', 'bed', live?.bed, BED_MAX_C)}
          <temp-card name="Chamber" .value=${live ? live.ambient.current : '—'}
            .targetTemp=${chamberTarget} toggleName="Chamber" .toggleable=${false}
            .adjustable=${this.#adjustable(this.disabledReason)} .disabledReason=${this.disabledReason}
            .min=${0} .max=${CHAMBER_MAX_C}
            @target-change=${(e) => this.#onTarget('ambient', e)}></temp-card>
        </div>
        ${this.error ? html`<div class="error" role="alert">${this.error}</div>` : ''}
      </side-panel-section>
    `;
  }
}

customElements.define('printer-temperatures-section', PrinterTemperaturesSection);
