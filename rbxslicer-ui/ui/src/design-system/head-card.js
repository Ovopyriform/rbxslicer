import { LitElement, html, css } from 'lit';
import './rbx-icon.js';
import './eject-button.js';
import './swap-button.js';

/**
 * `<head-card name="Dual Material Head" model="RBX01-DM">` — the installed print head, as
 * reported by its EEPROM. Ported from `components/hardware/HeadCard.jsx`: `name` is the title and
 * `model` drops to a mono subtitle; with no `name`, `model` is the title. `detail` (string) or
 * the `detail` slot (nodes — e.g. Monitor's "Fan On") is the optional third line.
 *
 * `ejectable` renders the design's eject button; the design source's `onEject` prop is the
 * bubbling `eject` event it fires (see eject-button.js). `ejectDisabledReason`, when non-empty,
 * disables it and becomes its title (CLAUDE.md Rule L-9: the app never hides an unavailable
 * action).
 *
 * `swappable` (a virtual printer — its head is a library pick, not hardware) renders swap-button.js
 * instead of the eject button; it fires a bubbling `swap` event.
 */
class HeadCard extends LitElement {
  static properties = {
    name: { type: String },
    model: { type: String },
    detail: { type: String },
    icon: { type: String },
    ejectable: { type: Boolean },
    ejectDisabledReason: { type: String },
    swappable: { type: Boolean },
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

    .title {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .model {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 1px;
      font-family: var(--font-mono);
    }

    .detail {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 1px;
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.model = '';
    this.detail = '';
    this.icon = 'printHead';
    this.ejectable = false;
    this.ejectDisabledReason = '';
    this.swappable = false;
  }

  render() {
    return html`
      <div class="icon"><rbx-icon name=${this.icon} size="20"></rbx-icon></div>
      <div class="body">
        <div class="title">${this.name || this.model}</div>
        ${this.name && this.model ? html`<div class="model">${this.model}</div>` : ''}
        <div class="detail">${this.detail}<slot name="detail"></slot></div>
      </div>
      ${this.swappable ? html`<swap-button label="Change head"></swap-button>` : ''}
      ${this.ejectable
        ? html`<eject-button label="Eject head" .disabledReason=${this.ejectDisabledReason}></eject-button>`
        : ''}
    `;
  }
}

customElements.define('head-card', HeadCard);
