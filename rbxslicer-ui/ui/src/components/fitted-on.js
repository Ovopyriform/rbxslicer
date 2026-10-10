import { LitElement, html, css } from 'lit';
import { cssColour } from '../design-system/css-colour.js';

/**
 * `<fitted-on .printers=${[...]}>` — `Heads.jsx`'s `FittedOn`: a coloured dot + name per printer
 * carrying a head, or a muted "Not fitted". Shared by the print head grid, list and detail dialog.
 * Takes the already-filtered printers (see `printersFittedWith`) so it stays presentational.
 */
class FittedOn extends LitElement {
  static properties = {
    /** @type {Array<{identity: string, name: string, colourHex?: string|null}>} */
    printers: { type: Array },
  };

  static styles = css`
    :host {
      display: inline-flex;
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .none {
      color: var(--text-4);
    }
    .list {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }
    .printer {
      display: inline-flex;
      align-items: center;
      gap: 5px;
      white-space: nowrap;
    }
    .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      flex-shrink: 0;
    }
  `;

  constructor() {
    super();
    this.printers = [];
  }

  render() {
    if (!this.printers.length) return html`<span class="none">Not fitted</span>`;
    return html`
      <span class="list">
        ${this.printers.map((p) => html`
          <span class="printer">
            <span class="dot" style="background:${cssColour(p.colourHex, 'var(--text-3)')}"></span>${p.name}
          </span>
        `)}
      </span>
    `;
  }
}

customElements.define('fitted-on', FittedOn);
