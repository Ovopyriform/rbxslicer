import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<rbx-slider min="0.8" max="1.2" step="0.01" .value=${v} display="1.00×" @slider-change=${...}>`
 * — the continuous numeric control. Ported from `components/forms/Slider.jsx`.
 *
 * The fill is neutral `var(--text)` — per the source's own guidance, brand orange never appears
 * on a slider except the Preview layer scrubber. `display` is required and must always carry
 * its unit (also per the source). This replaces the material detail dialog's old fake, static
 * `.trim-track`/`.trim-fill` pair in both modes (view mode is simply `disabled`).
 *
 * **Profile comparison** (Prepare's Print settings): give it `profileValue` (+ `profileDisplay`)
 * and it marks where the profile's own value sits with a tick on the track; once `value` differs
 * it shows a `--info` dot beside the label, tints the readout and thumb ring `--info`, and offers
 * a reset button that fires `slider-reset`. Without `profileValue` none of that renders.
 * `marks` is the pair of captions under the track's ends.
 *
 * **Events.** `slider-change` fires on every value the user moves through (pointer drag, keys);
 * `slider-commit` fires once when a gesture ends (pointer release, or immediately for a key step)
 * with the last value `slider-change` carried. A consumer that writes somewhere expensive
 * listens for the commit and only previews on the change. Neither fires while `disabled`.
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
    /** The selected profile's own value; enables the comparison UI described above. */
    profileValue: { type: Number, attribute: 'profile-value' },
    /** The profile value's formatted text, with its unit (defaults to the bare number). */
    profileDisplay: { type: String, attribute: 'profile-display' },
    /** @type {?string[]} captions under the track's left and right ends */
    marks: { type: Array },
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
      align-items: center;
      gap: 6px;
      justify-content: space-between;
      margin-bottom: 8px;
    }
    .header.has-profile {
      min-height: 18px;
    }
    .header label {
      flex: 1;
      min-width: 0;
      display: flex;
      align-items: center;
      gap: 6px;
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    .header .readout {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
    }
    .header .readout.modified {
      color: var(--info);
    }

    .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: var(--info);
      flex-shrink: 0;
    }

    .reset {
      width: 18px;
      height: 18px;
      padding: 0;
      border: 0;
      border-radius: var(--r-sm);
      display: flex;
      align-items: center;
      justify-content: center;
      background: transparent;
      color: var(--text-3);
      cursor: pointer;
    }
    .reset:hover {
      background: var(--surface-3);
      color: var(--text);
    }
    .reset:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .reset[hidden] {
      display: flex;
      visibility: hidden;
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

    .tick {
      position: absolute;
      top: -3px;
      width: 2px;
      height: 10px;
      margin-left: -1px;
      border-radius: 1px;
      background: var(--text-3);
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
    .thumb.modified {
      border-color: var(--info);
    }

    .marks {
      display: flex;
      justify-content: space-between;
      margin-top: 4px;
      font-size: var(--fs-10);
      color: var(--text-4);
    }
  `;

  /** The last value `slider-change` carried in the current gesture, if any. */
  #pending = null;

  constructor() {
    super();
    this.min = 0;
    this.max = 100;
    this.step = 1;
    this.value = 0;
    this.profileValue = null;
    this.marks = null;
    this.disabled = false;
  }

  get #hasProfile() {
    return this.profileValue != null;
  }

  get #modified() {
    return this.#hasProfile && Math.abs(this.value - this.profileValue) > (this.max - this.min) * 0.002;
  }

  #percent(v) {
    return Math.max(0, Math.min(100, ((v - this.min) / (this.max - this.min)) * 100));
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
    this.#pending = value;
    this.dispatchEvent(new CustomEvent('slider-change', {
      detail: { value },
      bubbles: true,
      composed: true,
    }));
  }

  /** Ends the gesture: fires `slider-commit` if it changed anything. */
  #commit() {
    if (this.#pending === null) return;
    const value = this.#pending;
    this.#pending = null;
    this.dispatchEvent(new CustomEvent('slider-commit', {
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

  #onPointerEnd() {
    if (this.disabled) return;
    this.#commit();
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
    } else {
      return;
    }
    this.#commit();
  }

  #onReset() {
    if (this.disabled) return;
    this.dispatchEvent(new CustomEvent('slider-reset', {
      detail: { profileValue: this.profileValue },
      bubbles: true,
      composed: true,
    }));
  }

  #renderHeader() {
    const modified = this.#modified;
    const profileText = this.profileDisplay ?? this.profileValue;
    return html`
      <div class="header ${this.#hasProfile ? 'has-profile' : ''}">
        ${this.label ? html`
          <label>
            ${this.label}
            ${modified ? html`<span class="dot" title=${`Changed from profile (${profileText})`}></span>` : ''}
          </label>
        ` : html`<span></span>`}
        ${this.display ? html`<span class="readout ${modified ? 'modified' : ''}">${this.display}</span>` : ''}
        ${this.#hasProfile ? html`
          <button type="button" class="reset" ?hidden=${!modified} ?disabled=${!modified || this.disabled}
            aria-label=${`Reset ${this.label || 'value'} to profile`} title=${`Reset to profile (${profileText})`}
            @click=${this.#onReset}>
            <rbx-icon name="refresh" size="11"></rbx-icon>
          </button>
        ` : ''}
      </div>
    `;
  }

  render() {
    const pct = this.#percent(this.value);
    return html`
      ${(this.label || this.display) ? this.#renderHeader() : ''}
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
        @pointerup=${this.#onPointerEnd}
        @pointercancel=${this.#onPointerEnd}
        @keydown=${this.#onKeydown}
      >
        <div class="fill" style="width:${pct}%"></div>
        ${this.#hasProfile ? html`<div class="tick" aria-hidden="true" style="left:${this.#percent(this.profileValue)}%"></div>` : ''}
        <div class="thumb ${this.#modified ? 'modified' : ''}" style="left:${pct}%"></div>
      </div>
      ${this.marks ? html`<div class="marks">${this.marks.map((m) => html`<span>${m}</span>`)}</div>` : ''}
    `;
  }
}

customElements.define('rbx-slider', RbxSlider);
