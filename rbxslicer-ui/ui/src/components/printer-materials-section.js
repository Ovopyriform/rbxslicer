import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/reel-card.js';
import '../design-system/slot-empty-card.js';
import '../design-system/eject-confirm.js';
import './material-detail-dialog.js';
import './library-picker-modal.js';
import { bridge } from '../bridge/java-bridge.js';
import { cssColour } from '../design-system/css-colour.js';
import {
  ejectBlockedReason, isVirtual, materialPickerOptions, materialTypes, nozzleHeaterCount, reelSlotCount,
} from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */

/**
 * `<printer-materials-section .printer=${summary}>` — the "Materials" side-panel section, shared
 * by the Monitor idle page and Prepare (the design's `MaterialReels`).
 *
 * One row per reel bay the printer has (`reelSlotCount`): a filled `reel-card` when a reel's
 * EEPROM is present, otherwise a dashed empty-bay card. On a single-heater head the second reel
 * is dimmed and marked "Not used" — it has no nozzle to feed. A reel whose filament isn't fed
 * (`ReelStateSummary#loaded` false — extruder not fitted / filament switch open) is dimmed and
 * marked "Not loaded". Reads only `PrinterSummary#reels`/`#head`, which ride on every printers push.
 *
 * Each reel's eject button is enabled only while the printer is idle *and* that reel is loaded
 * (otherwise disabled, the reason as its title). Clicking it asks first (`eject-confirm`, the
 * design's `EjectConfirm` copy); confirming calls `bridge.ejectFilament(slot)`. Nothing flips
 * locally — the eject reports itself by push as a busy printer — and a failure shows under the
 * reels.
 *
 * Clicking a filled reel opens the Materials library's `material-detail-dialog` for the reel's
 * library material (`ReelStateSummary#materialId`), fetched on demand; writes go through the
 * same bridge calls materials-mode makes. A reel whose id isn't in the library does nothing.
 *
 * A *virtual* printer (`isVirtual`) has no reels to eject, so each reel is a library pick instead
 * (the design's virtual branch of `MaterialReels`): a swap button on a filled reel, a clickable
 * empty bay, both opening `library-picker-modal` over the material library with a type filter.
 * A filled (abrasive) material is disabled unless the head is hardened, while the Settings >
 * Printing preference is on (the backend enforces the same rule). Confirming calls
 * `bridge.setVirtualReel()`; the new reel arrives by push. No remaining-length bar — a virtual
 * reel has no spool to deplete.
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
    /** @type {?{slot: number, name: string}} the reel awaiting eject confirmation */
    _ejectAsk: { state: true },
    _ejecting: { state: true },
    _ejectError: { state: true },
    /** @type {?number} the virtual reel slot whose picker is open */
    _pickSlot: { state: true },
    /** @type {import('../bridge/bridge-contract.js').MaterialSummary[]} */
    _materials: { state: true },
    /** @type {import('../bridge/bridge-contract.js').PrintHeadSummary[]} */
    _heads: { state: true },
    _enforceHardened: { state: true },
    _pickBusy: { state: true },
    _pickError: { state: true },
  };

  static styles = css`
    .eject-error {
      font-size: var(--fs-11);
      color: var(--danger);
    }
  `;

  constructor() {
    super();
    this._ejecting = false;
    this._ejectError = '';
    this._pickSlot = null;
    this._materials = [];
    this._heads = [];
    this._enforceHardened = true;
    this._pickBusy = false;
    this._pickError = '';
  }

  async #openPicker(slot) {
    this._pickError = '';
    this._pickSlot = slot;
    try {
      const [materials, heads, prefs] = await Promise.all([
        bridge.getMaterials(), bridge.getPrintHeads(), bridge.getPrintingPreferences(),
      ]);
      this._materials = materials;
      this._heads = heads;
      this._enforceHardened = prefs.enforceHardenedHeadForFilled;
    } catch (err) {
      console.error('loading the material picker failed:', err);
      this._pickError = err.message;
    }
  }

  async #onPick(e) {
    this._pickBusy = true;
    this._pickError = '';
    try {
      await bridge.setVirtualReel(this._pickSlot, e.detail.value);
      this._pickSlot = null;
    } catch (err) {
      console.error('setVirtualReel failed:', err);
      this._pickError = err.message;
    } finally {
      this._pickBusy = false;
    }
  }

  /** @returns {string} why `reel`'s eject can't be used right now, or '' if it can. */
  #ejectDisabledReason(reel) {
    if (this._ejecting) return 'Ejecting…';
    return ejectBlockedReason(this.printer) || (reel.loaded ? '' : 'Filament not loaded');
  }

  #onEject(reel) {
    if (this.#ejectDisabledReason(reel)) return;
    this._ejectError = '';
    this._ejectAsk = { slot: reel.reel, name: reel.name || reel.materialName || 'Unknown material' };
  }

  async #onEjectConfirm() {
    this._ejecting = true;
    try {
      await bridge.ejectFilament(this._ejectAsk.slot);
    } catch (err) {
      console.error('ejectFilament failed:', err);
      this._ejectError = err.message;
    } finally {
      this._ejecting = false;
      this._ejectAsk = null;
    }
  }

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
    if (isVirtual(this.printer)) return this.#renderVirtualReel(slot, heaters, r);
    if (!r?.present) {
      return html`<slot-empty-card shape="round" icon="plus" heading="Reel ${slot + 1} · Empty"
        hint="Insert a SmartReel to load filament"></slot-empty-card>`;
    }
    const unused = slot > 0 && heaters === 1;
    const notLoaded = !r.loaded;
    const headName = this.printer?.head?.typeCode;
    return html`
      <reel-card .color=${cssColour(r.colourHex, '#888780')}
        .name=${r.name || r.materialName || 'Unknown material'}
        .material=${r.materialName || ''}
        .remainingPct=${r.remainingPct ?? undefined}
        .status=${unused ? 'Not used' : notLoaded ? 'Not loaded' : ''}
        ?dimmed=${unused || notLoaded} ejectable
        .ejectDisabledReason=${this.#ejectDisabledReason(r)} @eject=${() => this.#onEject(r)}
        style="cursor: pointer" @click=${() => this.#open(r)}
        title=${unused ? `${headName} has one nozzle heater — this reel is not used` : ''}></reel-card>
    `;
  }

  #renderVirtualReel(slot, heaters, r) {
    if (!r?.present) {
      return html`<slot-empty-card shape="round" icon="plus" heading="Reel ${slot + 1} · Empty" clickable
        swappable swapLabel="Change material" hint="Choose a material from the library"
        @choose=${() => this.#openPicker(slot)} @swap=${() => this.#openPicker(slot)}></slot-empty-card>`;
    }
    const unused = slot > 0 && heaters === 1;
    return html`
      <reel-card .color=${cssColour(r.colourHex, '#888780')}
        .name=${r.name || r.materialName || 'Unknown material'}
        .material=${`${r.materialName || ''} · Reel ${slot + 1}`}
        .status=${unused ? 'Not used' : ''} ?dimmed=${unused} swappable
        @swap=${() => this.#openPicker(slot)}
        style="cursor: pointer" @click=${() => this.#open(r)}
        title=${unused ? `${this.printer?.head?.typeCode} has one nozzle heater — this reel is not used` : ''}></reel-card>
    `;
  }

  #renderPicker() {
    const slot = this._pickSlot;
    const headCode = this.printer?.head?.typeCode;
    const head = this._heads.find((h) => h.id === headCode) ?? null;
    const current = slot === null ? '' : this.printer?.reels?.find((x) => x.reel === slot)?.materialId ?? '';
    return html`
      <library-picker-modal ?open=${slot !== null} ?busy=${this._pickBusy} width="480"
        heading=${`Change material · Reel ${(slot ?? 0) + 1}`} confirmLabel="Use material"
        subtitle="Any material in the library can be used on a virtual printer."
        .options=${materialPickerOptions(this._materials, head ?? (headCode ? { id: headCode } : null), this._enforceHardened)}
        .filters=${materialTypes(this._materials)} .current=${current}
        .errorMessage=${this._pickError}
        @cancel=${() => { this._pickSlot = null; }} @pick=${this.#onPick}></library-picker-modal>
    `;
  }

  render() {
    if (!this.printer) return html``;
    const heaters = nozzleHeaterCount(this.printer?.head);
    const slots = Array.from({ length: reelSlotCount(this.printer) }, (_, i) => i);
    return html`
      <side-panel-section title="Materials" ?last=${this.last}>
        ${slots.map((slot) => this.#renderReel(slot, heaters))}
        ${this._ejectError ? html`<div class="eject-error" role="alert">${this._ejectError}</div>` : ''}
      </side-panel-section>
      ${isVirtual(this.printer) ? this.#renderPicker() : ''}
      <eject-confirm ?open=${!!this._ejectAsk} ?busy=${this._ejecting} heading="Eject material?"
        @cancel=${() => { this._ejectAsk = null; }} @confirm=${this.#onEjectConfirm}>
        Unload <strong>${this._ejectAsk?.name}</strong> from reel ${(this._ejectAsk?.slot ?? 0) + 1} on
        ${this.printer.name}. Filament will be retracted.
      </eject-confirm>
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
