import { LitElement, html, css } from 'lit';

/**
 * `<rbx-toggle ?checked=${v} @toggle-change=${...}>` — the boolean switch.
 * Ported from `components/forms/Toggle.jsx`.
 *
 * The "on" colour is `--info` (blue), never brand orange, per the source's own guidance: "the
 * status convention for *active*". `disabled` renders the same visual at 0.5 opacity and
 * `tabindex="-1"`, rather than a separate read-only mode — this is what replaces the material
 * detail dialog's old fake, non-interactive `.toggle` CSS in both view and edit mode (view mode
 * is simply `disabled`).
 *
 * `role="switch"` + `aria-checked` per Rule A-4; Space and Enter both activate, matching native
 * checkbox/button conventions rather than only one of them.
 */
class RbxToggle extends LitElement {
  static shadowRootOptions = { ...LitElement.shadowRootOptions, delegatesFocus: true };

  static properties = {
    checked: { type: Boolean, reflect: true },
    disabled: { type: Boolean, reflect: true },
    label: { type: String },
  };

  static styles = css`
    :host {
      display: inline-block;
      width: 28px;
      height: 16px;
    }

    .track {
      width: 28px;
      height: 16px;
      border-radius: 8px;
      position: relative;
      cursor: pointer;
      background: var(--surface-3);
      transition: background 0.15s;
    }
    :host([checked]) .track {
      background: var(--info);
    }
    :host([disabled]) .track {
      opacity: 0.5;
      cursor: default;
    }

    .thumb {
      position: absolute;
      top: 2px;
      left: 2px;
      width: 12px;
      height: 12px;
      border-radius: 50%;
      background: #fff;
      transition: left 0.15s;
    }
    :host([checked]) .thumb {
      left: 14px;
    }
  `;

  constructor() {
    super();
    this.checked = false;
    this.disabled = false;
  }

  #toggle() {
    if (this.disabled) return;
    this.dispatchEvent(new CustomEvent('toggle-change', {
      detail: { checked: !this.checked },
      bubbles: true,
      composed: true,
    }));
  }

  #onKeydown(e) {
    if (e.key === ' ' || e.key === 'Enter') {
      e.preventDefault();
      this.#toggle();
    }
  }

  render() {
    return html`
      <div
        class="track"
        role="switch"
        aria-checked=${this.checked}
        aria-label=${this.label || ''}
        tabindex=${this.disabled ? -1 : 0}
        @click=${this.#toggle}
        @keydown=${this.#onKeydown}
      >
        <div class="thumb"></div>
      </div>
    `;
  }
}

customElements.define('rbx-toggle', RbxToggle);
