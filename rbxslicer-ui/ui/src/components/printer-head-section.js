import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/head-card.js';
import '../design-system/slot-empty-card.js';
import '../design-system/eject-confirm.js';
import './library-picker-modal.js';
import { bridge } from '../bridge/java-bridge.js';
import { ejectBlockedReason, headPickerOptions, headStateIcon, isVirtual } from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */

/**
 * `<printer-head-section .printer=${summary}>` — the "Print head" side-panel section, shared by
 * the Monitor idle page and Prepare so both render the identical head card (the design's
 * `RbxHeadCard`, defined once in `Monitor.jsx` and reused by `Prepare.jsx`).
 *
 * Reads only `PrinterSummary#head`, which rides on every printers push — no detail subscription
 * needed, so it works in any view. `fanOn` is optional extra detail only the Monitor page has (it
 * comes from the detail push's `ambient.fanOn`); omit it and the line is simply absent.
 *
 * The eject button is shown whenever a head is attached, enabled only while the printer is idle
 * (`ejectBlockedReason` — otherwise disabled with the reason as its title). Clicking it asks first
 * (`eject-confirm`, the design's `EjectConfirm` copy); confirming calls `bridge.removeHead()`.
 * Nothing flips locally — the removal reports itself by push as a busy printer — and a failure
 * shows under the card.
 *
 * A *virtual* printer (`isVirtual`) has no hardware to remove, so its head is a library pick
 * instead (the design's virtual branch of `RbxHeadCard`): the card offers a swap button — and the
 * empty bay is itself clickable — that opens `library-picker-modal` over the printer's compatible
 * heads, and confirming calls `bridge.setVirtualHead()`. Same no-local-flip rule: the new head
 * arrives by push.
 */
class PrinterHeadSection extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    /** @type {boolean|undefined} */
    fanOn: { type: Boolean },
    last: { type: Boolean },
    _confirming: { state: true },
    _ejecting: { state: true },
    _ejectError: { state: true },
    /** @type {import('../bridge/bridge-contract.js').PrintHeadSummary[]} */
    _heads: { state: true },
    _picking: { state: true },
    _pickBusy: { state: true },
    _pickError: { state: true },
  };

  constructor() {
    super();
    this._confirming = false;
    this._ejecting = false;
    this._ejectError = '';
    this._heads = [];
    this._picking = false;
    this._pickBusy = false;
    this._pickError = '';
  }

  async #openPicker() {
    this._pickError = '';
    this._picking = true;
    try {
      this._heads = await bridge.getPrintHeads();
    } catch (err) {
      console.error('getPrintHeads failed:', err);
      this._pickError = err.message;
    }
  }

  async #onPick(e) {
    this._pickBusy = true;
    this._pickError = '';
    try {
      await bridge.setVirtualHead(e.detail.value);
      this._picking = false;
    } catch (err) {
      console.error('setVirtualHead failed:', err);
      this._pickError = err.message;
    } finally {
      this._pickBusy = false;
    }
  }

  /** @returns {string} why the eject can't be used right now, or '' if it can. */
  #ejectDisabledReason() {
    if (this._ejecting) return 'Ejecting…';
    return ejectBlockedReason(this.printer);
  }

  #onEject() {
    if (this.#ejectDisabledReason()) return;
    this._ejectError = '';
    this._confirming = true;
  }

  async #onConfirm() {
    this._ejecting = true;
    try {
      await bridge.removeHead();
    } catch (err) {
      console.error('removeHead failed:', err);
      this._ejectError = err.message;
    } finally {
      this._ejecting = false;
      this._confirming = false;
    }
  }

  #renderVirtual() {
    const head = this.printer.head;
    return html`
      <side-panel-section title="Print head" ?last=${this.last}>
        ${head?.present
          ? html`<head-card .name=${head.name || head.typeCode} .model=${head.typeCode} swappable
              .icon=${headStateIcon(head)}
              detail="From library" @swap=${this.#openPicker}></head-card>`
          : html`<slot-empty-card shape="square" icon="printHead" heading="No head loaded" clickable
              swappable swapLabel="Change head" hint="Choose a head from the library to slice"
              @choose=${this.#openPicker} @swap=${this.#openPicker}></slot-empty-card>`}
      </side-panel-section>
      <library-picker-modal ?open=${this._picking} ?busy=${this._pickBusy} width="460"
        heading="Change print head" confirmLabel="Use head"
        subtitle="${this.printer.name} is virtual, so any compatible head in the library can be used for slicing."
        .options=${headPickerOptions(this._heads, this.printer)} .current=${head?.typeCode ?? ''}
        .errorMessage=${this._pickError}
        @cancel=${() => { this._picking = false; }} @pick=${this.#onPick}></library-picker-modal>
    `;
  }

  render() {
    if (!this.printer) return html``;
    if (isVirtual(this.printer)) return this.#renderVirtual();
    const head = this.printer.head;
    return html`
      <side-panel-section title="Print head" ?last=${this.last}>
        ${head?.present
          ? html`<head-card .name=${head.name || head.typeCode} .model=${head.typeCode} ejectable
              .icon=${headStateIcon(head)}
              .ejectDisabledReason=${this.#ejectDisabledReason()} @eject=${this.#onEject}
              .detail=${head.compatible ? '' : 'Not compatible with this printer'}>
              ${typeof this.fanOn === 'boolean' && head.compatible
                ? html`<span slot="detail">Fan <strong>${this.fanOn ? 'On' : 'Off'}</strong></span>`
                : ''}
            </head-card>`
          : html`<slot-empty-card shape="square" icon="printHead" heading="No head loaded"
              hint="Fit a print head to heat, jog and print"></slot-empty-card>`}
        ${this._ejectError ? html`<div class="eject-error" role="alert">${this._ejectError}</div>` : ''}
      </side-panel-section>
      <eject-confirm ?open=${this._confirming} ?busy=${this._ejecting} heading="Eject print head?"
        @cancel=${() => { this._confirming = false; }} @confirm=${this.#onConfirm}>
        Remove <strong>${head?.name || head?.typeCode}</strong> from ${this.printer.name}. The printer
        can't print until a head is fitted.
      </eject-confirm>
    `;
  }

  // Shadow DOM is kept (Rule L-1); the slotted <strong> styling comes from here.
  static styles = css`
    strong {
      color: var(--text);
      font-weight: var(--fw-medium);
    }

    .eject-error {
      margin-top: var(--sp-3);
      font-size: var(--fs-11);
      color: var(--danger);
    }
  `;
}

customElements.define('printer-head-section', PrinterHeadSection);
