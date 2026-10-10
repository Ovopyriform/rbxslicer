import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<eject-button label="Eject head">` — the compact outlined eject control on head-card.js and
 * reel-card.js. In the design source this is an inline `<Button variant="outlined" padding: 5>`
 * with the `eject` glyph; shared here so both cards render the same one.
 *
 * A click re-dispatches as a bubbling, composed `eject` event; the host section owns the confirm
 * and the bridge call (Rule B-5/L-7). It stops the native click first, so a card whose body is
 * itself clickable (a reel opens its material dialog) doesn't also react.
 *
 * `disabledReason` is why the eject isn't available right now ("Printer is busy"); non-empty
 * disables the button and becomes its title. The app never hides an unavailable action (Rule
 * L-9), so a disabled eject renders at the design's 0.5 opacity rather than disappearing.
 */
class EjectButton extends LitElement {
  static properties = {
    label: { type: String },
    disabledReason: { type: String },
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

    button:hover:not(:disabled) {
      background: var(--surface-3);
      color: var(--text);
    }

    button:disabled {
      opacity: 0.5;
      cursor: default;
    }
  `;

  constructor() {
    super();
    this.label = 'Eject';
    this.disabledReason = '';
  }

  #onClick(e) {
    e.stopPropagation();
    this.dispatchEvent(new CustomEvent('eject', { bubbles: true, composed: true }));
  }

  render() {
    return html`
      <button type="button" ?disabled=${!!this.disabledReason} aria-label=${this.label}
        title=${this.disabledReason || this.label} @click=${this.#onClick}>
        <rbx-icon name="eject" size="13"></rbx-icon>
      </button>
    `;
  }
}

customElements.define('eject-button', EjectButton);
