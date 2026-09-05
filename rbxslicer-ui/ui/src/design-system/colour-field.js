import { LitElement, html, css } from 'lit';
import './rbx-icon.js';
import './icon-button.js';

/**
 * `<colour-field .value=${'D85A30'} @colour-change=${...}>` — swatch + hex readout + a palette
 * popover. Ported from `components/forms/ColorField.jsx`.
 *
 * Speaks the app's wire format in and out: a bare uppercase "RRGGBB", never "#"-prefixed. This
 * is the one normalisation point between this component and `RbxMaterial#displayColourHex` —
 * a "#"-prefixed string can never reach `saveUserMaterial` because it never leaves here. A
 * pasted "#RRGGBB" is accepted (the leading '#' is stripped before validating), and `#` is
 * added only where the swatch/popover markup needs it for display.
 *
 * The dialog's body scrolls (`overflow-y: auto`), which would clip an `absolute` popover, so
 * this uses `position: fixed` anchored to the trigger's own `getBoundingClientRect()` instead —
 * the flip-above-when-short-of-room check needs that rect anyway, so this costs nothing extra.
 * Closes on an outside `mousedown` (listener added only while open) and on Escape, stopping
 * propagation so Escape doesn't also close the host dialog.
 */
class ColourField extends LitElement {
  static shadowRootOptions = { ...LitElement.shadowRootOptions, delegatesFocus: true };

  static properties = {
    value: { type: String },
    disabled: { type: Boolean, reflect: true },
    _open: { state: true },
    _flipUp: { state: true },
    _popoverStyle: { state: true },
    _draftHex: { state: true },
  };

  static SWATCHES = [
    '1A1A1A', '888780', 'F1EFE8', 'D85A30', 'BA7517', 'FAC775',
    '639922', '1D9E75', '185FA5', '85B7EB', '534AB7', 'E24B4A',
  ];

  static styles = css`
    :host {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      position: relative;
    }
    :host([disabled]) {
      opacity: 0.5;
    }

    .swatch {
      width: 12px;
      height: 12px;
      border-radius: 3px;
      flex-shrink: 0;
      box-shadow: inset 0 0 0 1px var(--border-2);
    }

    .hex {
      font-family: var(--font-mono);
      font-size: var(--fs-12);
      color: var(--text);
    }

    .popover {
      position: fixed;
      z-index: 1200;
      width: 196px;
      padding: 10px;
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-md);
      box-shadow: var(--shadow-modal);
    }

    .swatches {
      display: grid;
      grid-template-columns: repeat(6, 1fr);
      gap: 6px;
    }
    .swatches button {
      width: 22px;
      height: 22px;
      border-radius: 50%;
      cursor: pointer;
      border: 1px solid rgba(0, 0, 0, 0.1);
      padding: 0;
    }
    .swatches button.selected {
      box-shadow: inset 0 0 0 2px #fff, 0 0 0 1.5px var(--text);
    }

    .hex-entry {
      display: flex;
      align-items: center;
      gap: 6px;
      margin-top: 10px;
    }
    .hex-entry input {
      flex: 1;
      min-width: 0;
      padding: 5px 8px;
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      background: var(--surface-2);
      outline: none;
      font-family: var(--font-mono);
      font-size: var(--fs-12);
      color: var(--text);
    }
  `;

  #boundOutsideMousedown = (e) => this.#onOutsideMousedown(e);
  #boundKeydown = (e) => this.#onKeydown(e);
  #triggerRef;

  constructor() {
    super();
    this.value = '000000';
    this.disabled = false;
    this._open = false;
    this._flipUp = false;
    this._popoverStyle = '';
    this._draftHex = '';
  }

  disconnectedCallback() {
    this.#removeOutsideListeners();
    super.disconnectedCallback();
  }

  #openPopover(e) {
    if (this.disabled) return;
    this.#triggerRef = e.currentTarget;
    const rect = this.#triggerRef.getBoundingClientRect();
    this._flipUp = rect.bottom + 190 > window.innerHeight;
    this._popoverStyle = this._flipUp
      ? `left:${rect.left}px; bottom:${window.innerHeight - rect.top + 6}px;`
      : `left:${rect.left}px; top:${rect.bottom + 6}px;`;
    this._draftHex = `#${this.value}`;
    this._open = true;
    document.addEventListener('mousedown', this.#boundOutsideMousedown);
    document.addEventListener('keydown', this.#boundKeydown);
  }

  #closePopover() {
    this._open = false;
    this.#removeOutsideListeners();
  }

  #removeOutsideListeners() {
    document.removeEventListener('mousedown', this.#boundOutsideMousedown);
    document.removeEventListener('keydown', this.#boundKeydown);
  }

  #onOutsideMousedown(e) {
    if (!this.contains(e.target)) this.#closePopover();
  }

  #onKeydown(e) {
    if (e.key === 'Escape') {
      e.stopPropagation();
      this.#closePopover();
    }
  }

  /** Strips a leading '#', validates a 6-digit hex, and — if valid — emits the bare uppercase
   *  value via `colour-change`. Returns whether the value was accepted. */
  #commit(rawHex) {
    const hex = rawHex.trim().replace(/^#/, '');
    if (!/^[0-9A-Fa-f]{6}$/.test(hex)) return false;
    this.dispatchEvent(new CustomEvent('colour-change', {
      detail: { value: hex.toUpperCase() },
      bubbles: true,
      composed: true,
    }));
    return true;
  }

  #onSwatchClick(hex) {
    this.#commit(hex);
    this.#closePopover();
  }

  #onHexInput(e) {
    this._draftHex = e.target.value;
  }

  #onHexKeydown(e) {
    if (e.key === 'Enter' && this.#commit(this._draftHex)) this.#closePopover();
  }

  #onApplyClick() {
    if (this.#commit(this._draftHex)) this.#closePopover();
  }

  render() {
    const hex = (this.value || '').toUpperCase();
    return html`
      <span class="swatch" style="background:#${hex}"></span>
      <span class="hex">${hex}</span>
      <icon-button
        variant="ghost"
        icon="pencil"
        label="Edit colour"
        ?disabled=${this.disabled}
        style="--icon-button-box: 22px"
        @click=${this.#openPopover}
      ></icon-button>
      ${this._open ? html`
        <div class="popover" style=${this._popoverStyle}>
          <div class="swatches">
            ${ColourField.SWATCHES.map((c) => html`
              <button
                type="button"
                class=${c === hex ? 'selected' : ''}
                style="background:#${c}"
                title="#${c}"
                @click=${() => this.#onSwatchClick(c)}
              ></button>
            `)}
          </div>
          <div class="hex-entry">
            <input
              .value=${this._draftHex}
              spellcheck="false"
              @input=${this.#onHexInput}
              @keydown=${this.#onHexKeydown}
            />
            <icon-button
              variant="ghost"
              icon="check"
              label="Apply colour"
              style="--icon-button-box: 24px"
              @click=${this.#onApplyClick}
            ></icon-button>
          </div>
        </div>
      ` : ''}
    `;
  }
}

customElements.define('colour-field', ColourField);
