import { LitElement, html, css } from 'lit';
import './rbx-icon.js';
import './swap-button.js';

/**
 * `<slot-empty-card shape="square" icon="printHead" heading="No head loaded" hint="…">` — the
 * dashed placeholder for an empty hardware slot: the print head bay (`shape="square"`) or a
 * SmartReel bay (`shape="round"`). Ported from `Monitor.jsx`'s `HeadSlotEmpty`/`ReelSlotEmpty`,
 * which the design source defines inline in the screen rather than as a `components/` entry —
 * lifted here so Monitor and Prepare share one implementation (head-card.js/reel-card.js are the
 * filled counterparts).
 *
 * `clickable` (a virtual printer's bay — the head/material is chosen from the library) makes the
 * whole card a keyboard-reachable button (Rule A-4) that fires a bubbling `choose` event.
 * `swappable` additionally renders swap-button.js (firing `swap`) so the empty bay carries the
 * same control as its filled counterpart.
 */
class SlotEmptyCard extends LitElement {
  static properties = {
    shape: { type: String, reflect: true },
    icon: { type: String },
    heading: { type: String },
    hint: { type: String },
    clickable: { type: Boolean, reflect: true },
    swappable: { type: Boolean },
    swapLabel: { type: String },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: var(--sp-5);
      border: var(--hairline) dashed var(--border-2);
      border-radius: var(--r-md);
      padding: var(--sp-5) var(--sp-6);
      margin-bottom: var(--sp-3);
    }
    :host(:last-child) {
      margin-bottom: 0;
    }
    :host([clickable]) {
      cursor: pointer;
    }
    :host([clickable]:hover) {
      background: var(--surface-2);
    }
    :host([clickable]:focus-visible) {
      box-shadow: var(--focus-ring);
    }

    .well {
      width: 36px;
      height: 36px;
      flex-shrink: 0;
      display: grid;
      place-items: center;
      color: var(--text-4);
      border: 1.5px dashed var(--text-4);
      border-radius: var(--r-md);
    }
    :host([shape='round']) .well {
      border-radius: 50%;
    }

    .body {
      flex: 1;
      min-width: 0;
    }

    .heading {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      color: var(--text-2);
    }

    .hint {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 2px;
    }
  `;

  constructor() {
    super();
    this.shape = 'square';
    this.icon = 'plus';
    this.heading = '';
    this.hint = '';
    this.clickable = false;
    this.swappable = false;
    this.swapLabel = 'Change';
  }

  connectedCallback() {
    super.connectedCallback();
    this.addEventListener('click', this.#onActivate);
    this.addEventListener('keydown', this.#onKeydown);
  }

  disconnectedCallback() {
    this.removeEventListener('click', this.#onActivate);
    this.removeEventListener('keydown', this.#onKeydown);
    super.disconnectedCallback();
  }

  updated(changed) {
    if (!changed.has('clickable')) return;
    if (this.clickable) {
      this.setAttribute('role', 'button');
      this.setAttribute('tabindex', '0');
    } else {
      this.removeAttribute('role');
      this.removeAttribute('tabindex');
    }
  }

  #onActivate = () => {
    if (this.clickable) this.dispatchEvent(new CustomEvent('choose', { bubbles: true, composed: true }));
  };

  #onKeydown = (e) => {
    if (!this.clickable || (e.key !== 'Enter' && e.key !== ' ')) return;
    e.preventDefault();
    this.#onActivate();
  };

  render() {
    return html`
      <div class="well"><rbx-icon name=${this.icon} size=${this.shape === 'round' ? 12 : 18}></rbx-icon></div>
      <div class="body">
        <div class="heading">${this.heading}</div>
        ${this.hint ? html`<div class="hint">${this.hint}</div>` : ''}
      </div>
      ${this.swappable ? html`<swap-button label=${this.swapLabel}></swap-button>` : ''}
    `;
  }
}

customElements.define('slot-empty-card', SlotEmptyCard);
