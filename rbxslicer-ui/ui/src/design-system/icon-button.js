import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<icon-button variant="chrome" icon="bell" label="Notifications">` — a
 * small icon-only button. Ported from `components/actions/IconButton.jsx`.
 *
 * The source component tracked hover in React state (inline styles can't
 * express `:hover`); Lit has real CSS, so hover/active are plain pseudo-class
 * rules per variant instead — same look, no JS state needed (Rule L-3).
 *
 * Seeded with the `chrome` variant (used by the title bar's bell button) and
 * `ghost` (the material detail dialog's close button); add more
 * `:host([variant="..."])` blocks as later increments need `sidebar`/`viewport`/`camera`.
 *
 * The `ghost` variant's box size is a component-scoped custom property
 * (`--icon-button-box`, default 28px, not a design token — Rule L-4 is about theme
 * tokens, not per-instance sizing) so a consumer needing a smaller ghost button
 * (e.g. `colour-field`'s 22px/24px popover buttons) can set it on the instance
 * without a new `size` property or variant.
 */
class IconButton extends LitElement {
  static properties = {
    icon: { type: String },
    variant: { type: String, reflect: true },
    label: { type: String },
    active: { type: Boolean, reflect: true },
    size: { type: Number },
  };

  static styles = css`
    :host {
      display: inline-flex;
    }

    button {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      border: none;
      cursor: pointer;
      padding: 0;
      font-family: inherit;
      background: none;
      color: var(--text-3);
    }

    :host([variant='chrome']) button {
      width: 26px;
      height: 24px;
      border-radius: 5px;
    }
    :host([variant='chrome']) button:hover {
      background: var(--surface-4);
      color: var(--text-2);
    }

    :host([variant='ghost']) button {
      width: var(--icon-button-box, 28px);
      height: var(--icon-button-box, 28px);
      border-radius: var(--r-sm);
    }
    :host([variant='ghost']) button:hover {
      background: var(--surface-2);
      color: var(--text);
    }
  `;

  constructor() {
    super();
    this.variant = 'chrome';
    this.size = 14;
  }

  render() {
    return html`
      <button type="button" title=${this.label} aria-label=${this.label}>
        <rbx-icon name=${this.icon} size=${this.size}></rbx-icon>
      </button>
    `;
  }
}

customElements.define('icon-button', IconButton);
