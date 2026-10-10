import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<swap-button label="Change head">` — the compact outlined "swap" control a *virtual* printer's
 * head-card.js / reel-card.js shows in place of eject (there is no hardware to remove — the head
 * or material is a library pick). In the design source this is the `onChange` prop's inline
 * `<Button variant="outlined">` with the `swap` glyph; the sibling of eject-button.js, which it
 * mirrors.
 *
 * A click re-dispatches as a bubbling, composed `swap` event; the host section owns the picker
 * and the bridge call (Rule B-5/L-7). It stops the native click first, so a card whose body is
 * itself clickable (a reel opens its material dialog) doesn't also react.
 */
class SwapButton extends LitElement {
  static properties = {
    label: { type: String },
  };

  static styles = css`
    :host {
      display: inline-flex;
      flex-shrink: 0;
    }

    button {
      display: inline-flex;
      padding: 5px;
      line-height: 0;
      border-radius: var(--r-sm);
      border: var(--hairline) solid var(--border-2);
      background: none;
      color: var(--text-3);
      cursor: pointer;
    }

    button:hover {
      background: var(--surface-3);
      color: var(--text);
    }
  `;

  constructor() {
    super();
    this.label = 'Change';
  }

  #onClick(e) {
    e.stopPropagation();
    this.dispatchEvent(new CustomEvent('swap', { bubbles: true, composed: true }));
  }

  render() {
    return html`
      <button type="button" aria-label=${this.label} title=${this.label} @click=${this.#onClick}>
        <rbx-icon name="swap" size="13"></rbx-icon>
      </button>
    `;
  }
}

customElements.define('swap-button', SwapButton);
