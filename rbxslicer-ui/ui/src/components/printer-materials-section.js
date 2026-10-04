import { LitElement, html } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/reel-card.js';
import '../design-system/slot-empty-card.js';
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
 */
class PrinterMaterialsSection extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    last: { type: Boolean },
  };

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
    `;
  }
}

customElements.define('printer-materials-section', PrinterMaterialsSection);
