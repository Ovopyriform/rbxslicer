import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';
import './printer-head-section.js';
import './printer-materials-section.js';
import './print-quality-section.js';
import './bed-viewport.js';
import { bridge } from '../bridge/java-bridge.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrintProfileState} PrintProfileState */

/**
 * `<prepare-view>` — the Prepare screen's shell: a viewport stage on the left, a 320px settings
 * panel on the right. Ported from `ui_kits/rbxslicer/Prepare.jsx`'s layout. The stage is a real
 * `<bed-viewport>` (the active printer's bed plus its print volume as a dashed outline — see
 * `BED_MODELS.md`); a model can be selected there and edited through its floating toolbar — see
 * "Model edits" below. There is still no slicer settings write path behind the rest.
 *
 * The Print head and Materials sections are real and identical to the Monitor idle page's
 * (`printer-head-section.js`/`printer-materials-section.js`, fed by the active printer's
 * `PrinterSummary`). Deliberately absent, because the pieces they'd show don't exist yet:
 * - No tool strip (move/rotate/scale…), orient gizmo, or `ViewportInfo` overlay (a selected model's
 *   move/rotate grab handles and Move/Rotate details panel are real, in `bed-viewport.js`) — `Viewport.jsx` is
 *   itself a static SVG mock in the design source, not a real renderer to port.
 * - Quality is the real `print-quality-section` (the print profile picker for the fitted head,
 *   fed by `printProfiles`) — but only the picker; the layer-height `Slider` isn't built.
 * - No `Slider`/`Toggle`/`Select` in Strength/Build — there is no write path behind any of them.
 *
 * **Model edits.** `<bed-viewport>` re-emits `model-extruder-change` `{index, extruder}`,
 * `model-scale-change` `{index, scale}` (from its toolbar) and `model-placement-change`
 * `{index, x, y, z, turn, lean, twist}` (from its grab handles / details panel) and
 * `model-delete` `{index}` (toolbar trash button, or Delete/Backspace on the canvas — no confirm,
 * not undoable); this view makes the bridge round trip under one
 * in-flight lock (passed back down as `busy`, with a failure as `error`). Nothing changes locally —
 * the new value arrives by the `projectModels` push, like every other project edit.
 *
 * Those halves instead name themselves honestly rather than hiding — "the app never hides an
 * unavailable action" (Rule L-9's source guidance), extended here to an unavailable screen.
 */
class PrepareView extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} the active printer, for the Print head / Materials sections */
    printer: { type: Object },
    /** @type {?PrintProfileState} the Quality picker's state, from `AppState#printProfiles` */
    printProfiles: { type: Object },
    /** @type {import('../bridge/bridge-contract.js').ProjectModel[]} the active project's models */
    models: { type: Array },
    _busy: { state: true },
    _error: { state: true },
  };

  static styles = css`
    :host {
      display: grid;
      grid-template-columns: 1fr var(--w-side-panel);
      height: 100%;
      min-height: 0;
      overflow: hidden;
    }

    .stage {
      background: var(--surface);
      padding: 0 var(--sp-2) var(--sp-5) var(--sp-5);
      min-width: 0;
      min-height: 0;
    }

    .canvas {
      height: 100%;
      overflow: hidden;
      border-radius: var(--r-lg);
      border: var(--hairline) solid var(--border);
      background: linear-gradient(180deg, var(--canvas-from) 0%, var(--canvas-to) 100%);
    }

    .side {
      border-left: var(--hairline) solid var(--border);
      background: var(--surface);
      overflow-y: auto;
    }

    .note {
      font-size: var(--fs-12);
      color: var(--text-3);
    }
  `;

  constructor() {
    super();
    this.printer = null;
    this.printProfiles = null;
    this.models = [];
    this._busy = false;
    this._error = '';
  }

  /** One write at a time; a failure is shown under the toolbar until the next attempt. */
  async #editModel(label, write) {
    if (this._busy) return;
    this._error = '';
    this._busy = true;
    try {
      await write();
    } catch (err) {
      console.error(`${label} failed:`, err);
      this._error = err.message;
    } finally {
      this._busy = false;
    }
  }

  #onExtruderChange(e) {
    const { index, part, extruder } = e.detail;
    return this.#editModel('setProjectModelExtruder', () => bridge.setProjectModelExtruder(index, extruder, part));
  }

  #onScaleChange(e) {
    const { index, scale } = e.detail;
    return this.#editModel('setProjectModelScale', () => bridge.setProjectModelScale(index, scale));
  }

  #onPlacementChange(e) {
    const { index, ...placement } = e.detail;
    return this.#editModel('setProjectModelPlacement', () => bridge.setProjectModelPlacement(index, placement));
  }

  #onDelete(e) {
    const { index, part } = e.detail;
    return this.#editModel('removeProjectModel', () => bridge.removeProjectModel(index, part));
  }

  render() {
    return html`
      <div class="stage">
        <div class="canvas">
          <bed-viewport .printer=${this.printer} .models=${this.models ?? []}
            .busy=${this._busy} .error=${this._error}
            @model-extruder-change=${this.#onExtruderChange}
            @model-scale-change=${this.#onScaleChange}
            @model-placement-change=${this.#onPlacementChange}
            @model-delete=${this.#onDelete}></bed-viewport>
        </div>
      </div>
      <div class="side">
        <printer-head-section .printer=${this.printer}></printer-head-section>
        <printer-materials-section .printer=${this.printer}></printer-materials-section>
        <print-quality-section .state=${this.printProfiles}></print-quality-section>
        <side-panel-section title="Strength"><div class="note">Not built yet.</div></side-panel-section>
        <side-panel-section title="Build" last><div class="note">Not built yet.</div></side-panel-section>
      </div>
    `;
  }
}

customElements.define('prepare-view', PrepareView);
