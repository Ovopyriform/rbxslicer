import { LitElement, html, css } from 'lit';
import './rbx-icon.js';
import './icon-button.js';
import './rbx-button.js';
import './segmented-control.js';

/**
 * `<colour-field .value=${'D85A30'} @colour-change=${...}>` — swatch + hex readout + a pencil that
 * opens a Palette/HSB popover. Ported from `components/forms/ColorField.jsx`.
 *
 * Picks are a draft until OK; Cancel, Escape or an outside mousedown discards. Enter = OK,
 * double-clicking a palette swatch applies it immediately. `colour-change` fires only when the
 * committed value differs from the current one.
 *
 * Speaks the app's wire format in and out: a bare uppercase "RRGGBB", never "#"-prefixed. This
 * is the one normalisation point between this component and `RbxMaterial#displayColourHex` —
 * a "#"-prefixed string can never reach `saveUserMaterial` because it never leaves here. A
 * pasted "#RRGGBB"/"#RGB" is accepted; `#` is added only where markup needs it for display.
 *
 * The dialog's body scrolls (`overflow-y: auto`), which would clip an `absolute` popover, so
 * this uses `position: fixed` anchored to the trigger's own `getBoundingClientRect()`, re-read on
 * scroll/resize. The design portals to `document.body`; a shadow-DOM popover can't, but fixed
 * positioning with a high z-index gives the same stacking inside the host dialog.
 */
const HEX_RE = /^#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})$/;

/** @returns {?string} bare uppercase RRGGBB, or null when `s` isn't a 3/6-digit hex. */
function normHex(s) {
  const m = String(s || '').trim().match(HEX_RE);
  if (!m) return null;
  const h = m[1].length === 3 ? [...m[1]].map((c) => c + c).join('') : m[1];
  return h.toUpperCase();
}

function hexToHsb(hex) {
  const n = parseInt(hex, 16);
  const r = ((n >> 16) & 255) / 255;
  const g = ((n >> 8) & 255) / 255;
  const b = (n & 255) / 255;
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  let h = 0;
  if (d) {
    if (max === r) h = ((g - b) / d) % 6;
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    h = (h * 60 + 360) % 360;
  }
  return { h, s: max ? d / max : 0, b: max };
}

function hsbToHex({ h, s, b }) {
  const f = (n) => {
    const k = (n + h / 60) % 6;
    const v = b - b * s * Math.max(0, Math.min(k, 4 - k, 1));
    return Math.round(v * 255).toString(16).padStart(2, '0');
  };
  return (f(5) + f(3) + f(1)).toUpperCase();
}

const clamp = (v) => Math.max(0, Math.min(1, v));

const TAB_OPTIONS = [{ value: 'palette', label: 'Palette' }, { value: 'hsb', label: 'HSB' }];

class ColourField extends LitElement {
  static shadowRootOptions = { ...LitElement.shadowRootOptions, delegatesFocus: true };

  static properties = {
    value: { type: String },
    disabled: { type: Boolean, reflect: true },
    /** 'auto' (below, flips above near the viewport bottom), 'above' or 'below'. */
    placement: { type: String },
    /** Popover edge alignment to the field: 'left' or 'right'. */
    align: { type: String },
    /** Tab shown when the picker opens: 'palette' or 'hsb'. */
    defaultTab: { type: String, attribute: 'default-tab' },
    _open: { state: true },
    _tab: { state: true },
    _hsb: { state: true },
    _text: { state: true },
    _popoverStyle: { state: true },
  };

  /** 4 rows of 8: strong, deep, light, neutrals. */
  static SWATCHES = [
    'E24B4A', 'D85A30', 'EF9F27', 'F2D24B', '639922', '1D9E75', '185FA5', '534AB7',
    'A32D2D', '993C1D', '854F0B', '8A7A12', '3B6D11', '0F6E56', '0C447C', '3C3489',
    'F4A6A0', 'F0997B', 'FAC775', 'F7E48A', 'A7D18A', '8DD8BF', '85B7EB', 'B3ADE8',
    'FFFFFF', 'F1EFE8', 'D3D1C7', 'B4B2A9', '888780', '5F5E5A', '2C2C2A', '1A1A1A',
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
      width: 238px;
      box-sizing: border-box;
      padding: 10px;
      display: flex;
      flex-direction: column;
      gap: 10px;
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-md);
      box-shadow: var(--shadow-modal);
      font-size: var(--fs-12);
      color: var(--text);
    }

    .palette {
      display: grid;
      grid-template-columns: repeat(8, 22px);
      justify-content: space-between;
      row-gap: 8px;
    }
    .palette button {
      width: 22px;
      height: 22px;
      border-radius: 50%;
      cursor: pointer;
      border: none;
      padding: 0;
      box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.12);
    }
    .palette button.selected {
      box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.12), 0 0 0 2px var(--surface), 0 0 0 3.5px var(--text);
    }

    .hsb {
      display: flex;
      flex-direction: column;
      gap: 10px;
    }
    .sb-area,
    .hue-bar {
      position: relative;
      display: block;
      touch-action: none;
      box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.12);
    }
    .sb-area {
      height: 132px;
      border-radius: 6px;
      cursor: crosshair;
    }
    .hue-bar {
      height: 12px;
      border-radius: 999px;
      cursor: pointer;
      background: linear-gradient(to right, #f00, #ff0, #0f0, #0ff, #00f, #f0f, #f00);
    }
    .knob {
      position: absolute;
      width: 12px;
      height: 12px;
      border-radius: 50%;
      transform: translate(-50%, -50%);
      box-shadow: 0 0 0 2px #fff, 0 0 0 3px rgba(0, 0, 0, 0.25);
      pointer-events: none;
    }

    .hex-row {
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .compare {
      display: flex;
      width: 40px;
      height: 26px;
      border-radius: 6px;
      overflow: hidden;
      flex-shrink: 0;
      box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.12);
    }
    .compare span {
      flex: 1;
    }
    .hex-row input {
      flex: 1;
      min-width: 0;
      box-sizing: border-box;
      padding: 5px 8px;
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      background: var(--surface-2);
      outline: none;
      font-family: var(--font-mono);
      font-size: var(--fs-12);
      color: var(--text);
    }
    .hex-row input:focus {
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }
    .hex-row input.invalid {
      border-color: var(--danger);
    }
    .readout {
      width: 64px;
      text-align: right;
      white-space: nowrap;
      font-family: var(--font-mono);
      font-size: var(--fs-10);
      color: var(--text-3);
    }

    .footer {
      display: flex;
      align-items: center;
      gap: 6px;
      padding-top: 10px;
      border-top: var(--hairline) solid var(--border);
    }
    .footer .swatch {
      box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.12);
    }
    .footer .draft-hex {
      flex: 1;
      font-family: var(--font-mono);
      font-size: var(--fs-11);
      color: var(--text-2);
    }
  `;

  #boundOutsideMousedown = (e) => this.#onOutsideMousedown(e);
  #boundKeydown = (e) => this.#onKeydown(e);
  #boundReposition = () => this.#reposition();

  constructor() {
    super();
    this.value = '000000';
    this.disabled = false;
    this.placement = 'auto';
    this.align = 'left';
    this.defaultTab = 'palette';
    this._open = false;
    this._tab = 'palette';
    this._hsb = { h: 0, s: 0, b: 0 };
    this._text = '';
    this._popoverStyle = '';
  }

  disconnectedCallback() {
    this.#removeOpenListeners();
    super.disconnectedCallback();
  }

  get #current() {
    return normHex(this.value) || '000000';
  }

  get #draft() {
    return hsbToHex(this._hsb);
  }

  #setDraft(hex) {
    this._hsb = hexToHsb(hex);
    this._text = hex;
  }

  #setHsb(hsb) {
    this._hsb = hsb;
    this._text = hsbToHex(hsb);
  }

  /** Anchors the fixed popover to the field; flips above when there's no room below. */
  #reposition() {
    const rect = this.getBoundingClientRect();
    const up = this.placement === 'above'
      || (this.placement !== 'below' && rect.bottom + 330 > window.innerHeight);
    const vertical = up
      ? `bottom:${window.innerHeight - rect.top + 6}px;`
      : `top:${rect.bottom + 6}px;`;
    const horizontal = this.align === 'right'
      ? `right:${window.innerWidth - rect.right}px;`
      : `left:${rect.left}px;`;
    this._popoverStyle = vertical + horizontal;
  }

  #openPopover() {
    if (this.disabled) return;
    this.#setDraft(this.#current);
    this._tab = this.defaultTab === 'hsb' ? 'hsb' : 'palette';
    this.#reposition();
    this._open = true;
    document.addEventListener('mousedown', this.#boundOutsideMousedown);
    document.addEventListener('keydown', this.#boundKeydown, true);
    window.addEventListener('scroll', this.#boundReposition, true);
    window.addEventListener('resize', this.#boundReposition);
  }

  #closePopover() {
    this._open = false;
    this.#removeOpenListeners();
  }

  #removeOpenListeners() {
    document.removeEventListener('mousedown', this.#boundOutsideMousedown);
    document.removeEventListener('keydown', this.#boundKeydown, true);
    window.removeEventListener('scroll', this.#boundReposition, true);
    window.removeEventListener('resize', this.#boundReposition);
  }

  #onOutsideMousedown(e) {
    if (!e.composedPath().includes(this)) this.#closePopover();
  }

  #onKeydown(e) {
    if (e.key !== 'Escape') return;
    e.stopPropagation();
    this.#closePopover();
  }

  #emit(hex) {
    if (hex === this.#current) return;
    this.dispatchEvent(new CustomEvent('colour-change', {
      detail: { value: hex },
      bubbles: true,
      composed: true,
    }));
  }

  #ok() {
    this.#emit(this.#draft);
    this.#closePopover();
  }

  #onPopoverKeydown(e) {
    if (e.key !== 'Enter') return;
    e.preventDefault();
    this.#ok();
  }

  #onSwatchDblClick(hex) {
    this.#emit(hex);
    this.#closePopover();
  }

  #onHexInput(e) {
    this._text = e.target.value;
    const hex = normHex(e.target.value);
    if (hex) this._hsb = hexToHsb(hex);
  }

  #onHexBlur() {
    this._text = this.#draft;
  }

  /** Pointer-drag helper: reports the pointer as 0..1 fractions of the element's box. */
  #drag(onPoint) {
    const read = (e) => {
      const r = e.currentTarget.getBoundingClientRect();
      onPoint(clamp((e.clientX - r.left) / r.width), clamp((e.clientY - r.top) / r.height));
    };
    return {
      down: (e) => { e.currentTarget.setPointerCapture(e.pointerId); read(e); },
      move: (e) => { if (e.buttons & 1) read(e); },
    };
  }

  #sbDrag = this.#drag((x, y) => this.#setHsb({ ...this._hsb, s: x, b: 1 - y }));
  #hueDrag = this.#drag((x) => this.#setHsb({ ...this._hsb, h: Math.min(x * 360, 359.9) }));

  #renderPalette(draft) {
    return html`
      <div class="palette">
        ${ColourField.SWATCHES.map((c) => html`
          <button
            type="button"
            class=${c === draft ? 'selected' : ''}
            style="background:#${c}"
            title="#${c}"
            aria-label="#${c}"
            aria-pressed=${c === draft}
            @click=${() => this.#setDraft(c)}
            @dblclick=${() => this.#onSwatchDblClick(c)}
          ></button>
        `)}
      </div>
    `;
  }

  #renderHsb(draft, current) {
    const hueHex = hsbToHex({ h: this._hsb.h, s: 1, b: 1 });
    const { h, s, b } = this._hsb;
    return html`
      <div class="hsb">
        <span class="sb-area"
          style="background: linear-gradient(to top, #000, rgba(0,0,0,0)), linear-gradient(to right, #fff, rgba(255,255,255,0)), #${hueHex}"
          @pointerdown=${this.#sbDrag.down} @pointermove=${this.#sbDrag.move}>
          <span class="knob" style="left:${s * 100}%; top:${(1 - b) * 100}%; background:#${draft}"></span>
        </span>
        <span class="hue-bar" @pointerdown=${this.#hueDrag.down} @pointermove=${this.#hueDrag.move}>
          <span class="knob" style="left:${(h / 360) * 100}%; top:50%; background:#${hueHex}"></span>
        </span>
        <div class="hex-row">
          <span class="compare" title="Current #${current}">
            <span style="background:#${draft}"></span>
            <span style="background:#${current}"></span>
          </span>
          <input
            class=${normHex(this._text) ? '' : 'invalid'}
            .value=${this._text}
            maxlength="7"
            spellcheck="false"
            aria-label="Hex"
            @input=${this.#onHexInput}
            @blur=${this.#onHexBlur}
          />
          <span class="readout">${Math.round(h)}° ${Math.round(s * 100)} ${Math.round(b * 100)}</span>
        </div>
      </div>
    `;
  }

  render() {
    const current = this.#current;
    const draft = this.#draft;
    return html`
      <span class="swatch" style="background:#${current}"></span>
      <span class="hex">${current}</span>
      <icon-button
        variant="ghost"
        icon="pencil"
        label="Edit colour"
        ?active=${this._open}
        ?disabled=${this.disabled}
        style="--icon-button-box: 22px"
        @click=${() => (this._open ? this.#closePopover() : this.#openPopover())}
      ></icon-button>
      ${this._open ? html`
        <div class="popover" role="dialog" aria-label="Choose colour" style=${this._popoverStyle}
          @keydown=${this.#onPopoverKeydown}>
          <rbx-segmented-control .options=${TAB_OPTIONS} .value=${this._tab} fill
            @sc-change=${(e) => { this._tab = e.detail.value; }}></rbx-segmented-control>
          ${this._tab === 'palette' ? this.#renderPalette(draft) : this.#renderHsb(draft, current)}
          <div class="footer">
            <span class="swatch" style="background:#${draft}"></span>
            <span class="draft-hex">#${draft}</span>
            <rbx-button variant="outlined" @click=${this.#closePopover.bind(this)}>Cancel</rbx-button>
            <rbx-button variant="primary" @click=${this.#ok.bind(this)}>OK</rbx-button>
          </div>
        </div>
      ` : ''}
    `;
  }
}

customElements.define('colour-field', ColourField);
