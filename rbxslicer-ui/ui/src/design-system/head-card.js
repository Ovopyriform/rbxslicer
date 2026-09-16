import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<head-card model="RBX01-DM" detail="Dual Material 0.3mm 0.8mm">` — read-only display of the
 * installed print head, as reported by its EEPROM. Ported from `components/hardware/HeadCard.jsx`,
 * read-only variant only — the design source's own doc calls this out explicitly ("Omit
 * [`onEject`] for the read-only Monitor variant"), so no eject button is ported here at all; add
 * one back if a future increment gives this screen write access.
 */
class HeadCard extends LitElement {
  static properties = {
    model: { type: String },
    detail: { type: String },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: var(--sp-5);
      background: var(--surface-2);
      border-radius: var(--r-md);
      padding: var(--sp-5) var(--sp-6);
    }

    .icon {
      width: 36px;
      height: 36px;
      flex-shrink: 0;
      background: var(--surface);
      border-radius: var(--r-md);
      display: grid;
      place-items: center;
      color: var(--text-2);
    }

    .body {
      flex: 1;
      min-width: 0;
    }

    .model {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .detail {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 1px;
    }
  `;

  constructor() {
    super();
    this.model = '';
    this.detail = '';
  }

  render() {
    return html`
      <div class="icon"><rbx-icon name="printHead" size="20"></rbx-icon></div>
      <div class="body">
        <div class="model">${this.model}</div>
        ${this.detail ? html`<div class="detail">${this.detail}</div>` : ''}
      </div>
    `;
  }
}

customElements.define('head-card', HeadCard);
