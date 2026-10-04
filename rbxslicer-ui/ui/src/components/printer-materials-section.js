import { LitElement, html } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/reel-card.js';
import '../design-system/slot-empty-card.js';
import './material-detail-dialog.js';
import { bridge } from '../bridge/java-bridge.js';
import { cssColour } from '../design-system/css-colour.js';
import { nozzleHeaterCount, reelSlotCount } from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */

/**
 * `<printer-materials-section .printer=${summary}>` — the "Materials" side-panel section, shared
 * by the Monitor idle page and Prepare (the design's `MaterialReels`).
 *
 * One row per reel bay the printer has (`reelSlotCount`): a filled `reel-card` when a reel's
 * EEPROM is present, otherwise a dashed empty-bay card. On a single-heater head the second reel
 * is dimmed and marked "Not used" — it has no nozzle to feed. "Not loaded" (extruder not indexed
 * / filament switch open) isn't reported by the bridge, so it isn't shown. Reads only
 * `PrinterSummary#reels`/`#head`, which ride on every printers push.
 *
 * Clicking a filled reel opens the Materials library's `material-detail-dialog` for the reel's
 * library material (`ReelStateSummary#materialId`), fetched on demand; writes go through the
 * same bridge calls materials-mode makes. A reel whose id isn't in the library does nothing.
 */
class PrinterMaterialsSection extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    last: { type: Boolean },
    /** @type {?import('../bridge/bridge-contract.js').MaterialSummary} */
    _selected: { state: true },
    _saving: { state: true },
    _writeError: { state: true },
  };

  async #open(reel) {
    if (!reel.materialId) return;
    try {
      const materials = await bridge.getMaterials();
      this._writeError = '';
      this._selected = materials.find((m) => m.id === reel.materialId) ?? null;
    } catch (err) {
      console.error('getMaterials failed:', err);
    }
  }

  /** Runs one material write, re-pointing the dialog at the refreshed row (null once deleted). */
  async #write(id, fn) {
    this._saving = true;
    this._writeError = '';
    try {
      const materials = await fn();
      this._selected = materials.find((m) => m.id === id) ?? null;
      window.dispatchEvent(new CustomEvent('materials-changed'));
    } catch (err) {
      console.error('material write failed:', err);
      this._writeError = err.message;
    } finally {
      this._saving = false;
    }
  }

  #renderReel(slot, heaters) {
    const r = this.printer?.reels?.find((x) => x.reel === slot);
    if (!r?.present) {
      return html`<slot-empty-card shape="round" icon="plus" heading="Reel ${slot + 1} · Empty"
        hint="Insert a SmartReel to load filament"></slot-empty-card>`;
    }
    const unused = slot > 0 && heaters === 1;
    const headName = this.printer?.head?.typeCode;
    return html`
      <reel-card .color=${cssColour(r.colourHex, '#888780')}
        .name=${r.name || r.materialName || 'Unknown material'}
        .material=${r.materialName || ''}
        .remainingPct=${r.remainingPct ?? undefined}
        .status=${unused ? 'Not used' : ''}
        ?dimmed=${unused} ejectable
        style="cursor: pointer" @click=${() => this.#open(r)}
        title=${unused ? `${headName} has one nozzle heater — this reel is not used` : ''}></reel-card>
    `;
  }

  render() {
    if (!this.printer) return html``;
    const heaters = nozzleHeaterCount(this.printer?.head);
    const slots = Array.from({ length: reelSlotCount(this.printer) }, (_, i) => i);
    return html`
      <side-panel-section title="Materials" ?last=${this.last}>
        ${slots.map((slot) => this.#renderReel(slot, heaters))}
      </side-panel-section>
      <material-detail-dialog
        .material=${this._selected}
        ?saving=${this._saving}
        .errorMessage=${this._writeError}
        @close=${() => { this._selected = null; }}
        @material-save=${(e) => this.#write(e.detail.id, () => bridge.saveMaterial(e.detail.id, e.detail.patch))}
        @material-delete=${(e) => this.#write(e.detail.id, () => bridge.deleteMaterial(e.detail.id))}
      ></material-detail-dialog>
    `;
  }
}

customElements.define('printer-materials-section', PrinterMaterialsSection);
