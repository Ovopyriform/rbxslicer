import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<eject-button label="Eject head">` — the compact outlined eject control on head-card.js and
 * reel-card.js. In the design source this is an inline `<Button variant="outlined" padding: 5>`
 * with the `eject` glyph; shared here so both cards render the same one.
 *
 * Always disabled today: no eject command exists, and the app never hides an unavailable action
 * (Rule L-9), so the control renders at the design's 0.5 disabled opacity with an explanatory
 * title. A future increment enables it and re-dispatches a click as an `eject` event.
 */
class EjectButton extends LitElement {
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
      opacity: 0.5;
      cursor: default;
    }
  `;

  constructor() {
    super();
    this.label = 'Eject';
  }

  render() {
    return html`
      <button type="button" disabled aria-label=${this.label} title="${this.label} isn't wired up yet">
        <rbx-icon name="eject" size="13"></rbx-icon>
      </button>
    `;
  }
}

customElements.define('eject-button', EjectButton);
