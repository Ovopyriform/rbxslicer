import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/head-card.js';
import '../design-system/slot-empty-card.js';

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
 * The eject button is shown (disabled) whenever a head is attached; see eject-button.js.
 */
class PrinterHeadSection extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} */
    printer: { type: Object },
    /** @type {boolean|undefined} */
    fanOn: { type: Boolean },
    last: { type: Boolean },
  };

  render() {
    if (!this.printer) return html``;
    const head = this.printer.head;
    return html`
      <side-panel-section title="Print head" ?last=${this.last}>
        ${head?.present
          ? html`<head-card .name=${head.name || head.typeCode} .model=${head.typeCode} ejectable
              .detail=${head.compatible ? '' : 'Not compatible with this printer'}>
              ${typeof this.fanOn === 'boolean' && head.compatible
                ? html`<span slot="detail">Fan <strong>${this.fanOn ? 'On' : 'Off'}</strong></span>`
                : ''}
            </head-card>`
          : html`<slot-empty-card shape="square" icon="printHead" heading="No head loaded"
              hint="Fit a print head to heat, jog and print"></slot-empty-card>`}
      </side-panel-section>
    `;
  }

  // Shadow DOM is kept (Rule L-1); the slotted <strong> styling comes from here.
  static styles = css`
    strong {
      color: var(--text);
      font-weight: var(--fw-medium);
    }
  `;
}

customElements.define('printer-head-section', PrinterHeadSection);
