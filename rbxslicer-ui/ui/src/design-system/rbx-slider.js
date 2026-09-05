import { LitElement, html, css } from 'lit';

/**
 * `<rbx-slider min="0.8" max="1.2" step="0.01" .value=${v} display="1.00×" @slider-change=${...}>`
 * — the continuous numeric control. Ported from `components/forms/Slider.jsx`.
 *
 * The fill is neutral `var(--text)` — per the source's own guidance, brand orange never appears
 * on a slider except the Preview layer scrubber. `display` is required and must always carry
 * its unit (also per the source). This replaces the material detail dialog's old fake, static
 * `.trim-track`/`.trim-fill` pair in both modes (view mode is simply `disabled`).
 *
 * Pointer-based (`pointerdown` + `setPointerCapture`), an improvement on the source's
 * mousedown-only dragging. The clientX→value maths is a pure method, {@link _valueAt}, kept
 * separate from the pointer-event wiring so it's testable without synthesising pointer capture.
 *
 * Rule A-4: `role="slider"`, `tabindex="0"`, `aria-valuemin/max/now`, and Arrow/Home/End keys
 * step the value, not just pointer dragging.
 */
class RbxSlider extends LitElement {
  static shadowRootOptions = { ...LitElement.shadowRootOptions, delegatesFocus: true };

  static properties = {
    min: { type: Number },
    max: { type: Number },
    step: { type: Number },
    value: { type: Number },
    label: { type: String },
    display: { type: String },
    disabled: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: block;
      padding: 8px 0;
    }
    :host([disabled]) {
      opacity: 0.5;
    }

    .header {
      display: flex;
      justify-content: space-between;
      margin-bottom: 8px;
    }
    .header label {
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    .header span {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
    }

    .track {
      height: 4px;
      background: var(--surface-3);
      border-radius: 2px;
      position: relative;
      cursor: pointer;
    }
    :host([disabled]) .track {
      cursor: default;
    }

    .fill {
      position: absolute;
      left: 0;
      top: 0;
      bottom: 0;
      background: var(--text);
      border-radius: 2px;
    }

    .thumb {
      position: absolute;
      top: 50%;
      width: 14px;
      height: 14px;
      border-radius: 50%;
      background: var(--surface);
      border: 1.5px solid var(--text);
      transform: translate(-50%, -50%);
    }
  `;

  constructor() {
    super();
    this.min = 0;
    this.max = 100;
    this.step = 1;
    this.value = 0;
    this.disabled = false;
  }

  /** Pure clientX + track rect → clamped, step-rounded value. Kept separate from pointer wiring
   *  so it's directly testable without synthesising pointer capture. */
  _valueAt(clientX, rect) {
    const t = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    return this._clampToStep(this.min + t * (this.max - this.min));
  }

  _clampToStep(raw) {
    const stepped = Math.round((raw - this.min) / this.step) * this.step + this.min;
    return Math.max(this.min, Math.min(this.max, Math.round(stepped * 100) / 100));
  }

  #emit(value) {
    if (value === this.value) return;
    this.dispatchEvent(new CustomEvent('slider-change', {
      detail: { value },
      bubbles: true,
      composed: true,
    }));
  }

  #onPointerDown(e) {
    if (this.disabled) return;
    const track = e.currentTarget;
    track.setPointerCapture(e.pointerId);
    this.#emit(this._valueAt(e.clientX, track.getBoundingClientRect()));
  }

  #onPointerMove(e) {
    if (this.disabled || e.buttons === 0) return;
    this.#emit(this._valueAt(e.clientX, e.currentTarget.getBoundingClientRect()));
  }

  #onKeydown(e) {
    if (this.disabled) return;
    const stepsMap = {
      ArrowRight: this.step, ArrowUp: this.step,
      ArrowLeft: -this.step, ArrowDown: -this.step,
    };
    if (e.key in stepsMap) {
      e.preventDefault();
      this.#emit(this._clampToStep(this.value + stepsMap[e.key]));
    } else if (e.key === 'Home') {
      e.preventDefault();
      this.#emit(this.min);
    } else if (e.key === 'End') {
      e.preventDefault();
      this.#emit(this.max);
    }
  }

  render() {
    const pct = Math.max(0, Math.min(100, ((this.value - this.min) / (this.max - this.min)) * 100));
    return html`
      ${(this.label || this.display) ? html`
        <div class="header">
          ${this.label ? html`<label>${this.label}</label>` : html`<span></span>`}
          ${this.display ? html`<span>${this.display}</span>` : ''}
        </div>
      ` : ''}
      <div
        class="track"
        role="slider"
        tabindex=${this.disabled ? -1 : 0}
        aria-valuemin=${this.min}
        aria-valuemax=${this.max}
        aria-valuenow=${this.value}
        aria-valuetext=${this.display || this.value}
        @pointerdown=${this.#onPointerDown}
        @pointermove=${this.#onPointerMove}
        @keydown=${this.#onKeydown}
      >
        <div class="fill" style="width:${pct}%"></div>
        <div class="thumb" style="left:${pct}%"></div>
      </div>
    `;
  }
}

customElements.define('rbx-slider', RbxSlider);
