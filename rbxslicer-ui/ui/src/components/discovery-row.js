import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';

/**
 * `<discovery-row name=… meta=… action-label="Pair" ?added=… @action=…>` — one Root server or
 * printer found by discovery, inside the Add Printer modal. Ported from
 * `components/feedback/DiscoveryRow.jsx`.
 *
 * `action-label` defaults to "Pair" (used for Root rows); the printers section of
 * `add-printer-modal.js` passes `action-label="Add"`, matching the design source's own
 * `actionLabel` prop. `added` renders the terminal green "Already added" state and disables the
 * action button, for either row kind.
 */
class DiscoveryRow extends LitElement {
  static properties = {
    name: { type: String },
    meta: { type: String },
    actionLabel: { type: String, attribute: 'action-label' },
    added: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: 12px;
      padding: 12px 14px;
      background: var(--surface);
      border-radius: var(--r-md);
      margin-bottom: 6px;
      border: 0.5px solid var(--border);
    }
    :host(:hover) {
      border-color: var(--border-2);
    }

    .icon {
      width: 36px;
      height: 36px;
      background: var(--surface-2);
      border-radius: var(--r-sm);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-2);
      flex-shrink: 0;
    }

    .body {
      flex: 1;
      min-width: 0;
    }

    .name {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
    }

    .meta {
      font-size: var(--fs-11);
      color: var(--text-3);
      font-family: var(--font-mono);
      margin-top: 2px;
    }

    button {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      padding: 6px 14px;
      border-radius: var(--r-sm);
      cursor: pointer;
      flex-shrink: 0;
      font-family: inherit;
      color: var(--text);
      border: 0.5px solid var(--border-2);
      background: var(--surface-2);
    }
    button:hover {
      background: var(--surface-3);
    }
    :host([added]) button {
      cursor: default;
      color: var(--success-text);
      border-color: rgba(99, 153, 34, 0.3);
      background: var(--success-bg);
    }
    :host([added]) button:hover {
      background: var(--success-bg);
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.meta = '';
    this.actionLabel = 'Pair';
    this.added = false;
  }

  #onAction() {
    this.dispatchEvent(new CustomEvent('action', { bubbles: true, composed: true }));
  }

  render() {
    return html`
      <div class="icon"><rbx-icon name="printer" size="22"></rbx-icon></div>
      <div class="body">
        <div class="name">${this.name}</div>
        <div class="meta">${this.meta}</div>
      </div>
      <button type="button" ?disabled=${this.added} @click=${this.#onAction}>
        ${this.added ? 'Already added' : this.actionLabel}
      </button>
    `;
  }
}

customElements.define('discovery-row', DiscoveryRow);
