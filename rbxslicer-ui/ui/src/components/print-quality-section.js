import { LitElement, html, css, nothing } from 'lit';
import '../design-system/side-panel-section.js';
import { bridge } from '../bridge/java-bridge.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';

/** @typedef {import('../bridge/bridge-contract.js').PrintProfileState} PrintProfileState */

/** Why the picker is disabled, by `PrintProfileState#unavailable`. */
const UNAVAILABLE = {
  noPrinter: 'Select a printer to choose a profile',
  noProject: 'Open a project to choose a profile',
  noHead: 'Fit a print head to choose a profile',
  noProfiles: 'No profiles for the fitted print head',
};

/**
 * `<print-quality-section .state=${printProfiles}>` — the Prepare screen's "Quality" side-panel
 * section: a `Profile` row over the print profiles for the active printer's fitted head. Only the
 * profile picker is built; the design's layer-height slider is not.
 *
 * Reads `AppState#printProfiles` (passed in), never decides validity itself — Java keeps the
 * project's selected profile valid for the fitted head (same id if the new head has it, else
 * `normal`) and pushes the result. Nothing flips locally: choosing an option calls
 * `bridge.setPrintProfile()` and the `<select>` only ever shows `state.selectedId` as pushed back,
 * so a refusal snaps it back and shows under the row. A native `<select>` rather than the design's
 * `Select` — the documented value≠label exception (see rbxslicer-ui/CLAUDE.md's `Select.jsx` row).
 * With nothing to choose, the control is disabled and the reason is its title and a dim note
 * ("the app never hides an unavailable action", Rule L-9).
 */
class PrintQualitySection extends LitElement {
  static properties = {
    /** @type {?PrintProfileState} */
    state: { type: Object },
    _busy: { state: true },
    _error: { state: true },
  };

  static styles = css`
    .row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: var(--sp-5);
      padding: 6px 0;
    }

    label {
      font-size: var(--fs-12);
      color: var(--text-2);
    }

    select {
      ${nativeSelectBase}
      min-width: 0;
      max-width: 180px;
      padding: 4px 6px;
    }

    select:disabled {
      cursor: not-allowed;
      opacity: 0.6;
    }

    .note,
    .error {
      font-size: var(--fs-12);
    }

    .note {
      color: var(--text-3);
    }

    .error {
      color: var(--danger);
    }
  `;

  constructor() {
    super();
    this.state = null;
    this._busy = false;
    this._error = '';
  }

  async #onChange(e) {
    const select = e.target;
    this._error = '';
    this._busy = true;
    try {
      await bridge.setPrintProfile(select.value);
    } catch (err) {
      console.error('setPrintProfile failed:', err);
      this._error = err.message;
      select.value = this.state?.selectedId ?? '';
    } finally {
      this._busy = false;
    }
  }

  render() {
    const state = this.state;
    const reason = state ? (state.unavailable ? UNAVAILABLE[state.unavailable] : null) : UNAVAILABLE.noPrinter;
    const options = state?.options ?? [];
    return html`
      <side-panel-section title="Quality">
        <div class="row">
          <label for="profile">Profile</label>
          <select id="profile" ?disabled=${Boolean(reason) || this._busy} title=${reason ?? ''}
            @change=${this.#onChange}>
            ${options.map((o) => html`
              <option value=${o.id} ?selected=${o.id === state.selectedId}>${o.name}</option>`)}
          </select>
        </div>
        ${reason ? html`<div class="note">${reason}</div>` : nothing}
        ${this._error ? html`<div class="error">${this._error}</div>` : nothing}
      </side-panel-section>
    `;
  }
}

customElements.define('print-quality-section', PrintQualitySection);
