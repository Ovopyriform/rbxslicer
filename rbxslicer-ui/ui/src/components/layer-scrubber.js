import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';

/**
 * `<layer-scrubber .count=${138} .value=${41}>` — the Preview stage's vertical layer slider:
 * the top layer's number above, the selected one below, a `--brand` handle on a track that fills
 * from the bottom. Ported from `Preview.jsx`'s right-hand card. `--brand` is rationed to four
 * uses and this is one of them.
 *
 * `value` is a zero-based layer index (shown 1-based). Dragging the track, or Arrow/Page/Home/End
 * on it, fires a composed `layer-change` `{layer}` with the new index; nothing changes locally.
 *
 * `readonly` turns it into a display that follows something else — the Monitor's live gcode view,
 * where the print owns the layer (`Monitor.jsx`'s `LiveGcodeStage` rail): no pointer or key
 * handling, not focusable, an informational `progressbar` rather than a `slider`. `caption` is the
 * word under the number (the design says "printing" there).
 */
class LayerScrubber extends LitElement {
  static properties = {
    /** How many layers there are. */
    count: { type: Number },
    /** Zero-based index of the selected layer. */
    value: { type: Number },
    /** Display only: nothing can be dragged, focused or fired. */
    readonly: { type: Boolean, reflect: true },
    /** The word under the selected number. */
    caption: { type: String },
  };

  static styles = css`
    :host {
      display: block;
    }
    .card {
      box-sizing: border-box;
      height: 100%;
      display: flex;
      flex-direction: column;
      align-items: center;
      padding: 12px 0;
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
    }
    .number {
      font-size: var(--fs-11);
      font-weight: var(--fw-medium);
      color: var(--text-2);
    }
    .caption {
      margin-top: 2px;
      font-size: var(--fs-11);
      color: var(--text-4);
    }
    .track {
      position: relative;
      flex: 1;
      width: 4px;
      margin: 8px 0;
      border-radius: 2px;
      background: var(--surface-3);
      cursor: pointer;
      touch-action: none;
    }
    /* the 4px track is a thin target; this widens the hit area without changing the look */
    .track::before {
      content: '';
      position: absolute;
      inset: 0 -14px;
    }
    :host([readonly]) .track {
      cursor: default;
    }
    :host([readonly]) .track::before {
      content: none;
    }
    .track:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .fill {
      position: absolute;
      left: 0;
      right: 0;
      bottom: 0;
      border-radius: 2px;
      background: var(--brand);
      opacity: 0.25;
    }
    .handle {
      position: absolute;
      left: -10px;
      width: 24px;
      height: 4px;
      border-radius: 2px;
      background: var(--brand);
    }
  `;

  constructor() {
    super();
    this.count = 0;
    this.value = 0;
    this.readonly = false;
    this.caption = 'layer';
  }

  /** The selected index, clamped into range. */
  #index() {
    return Math.min(Math.max(Math.trunc(this.value) || 0, 0), Math.max(this.count - 1, 0));
  }

  /** 0 (bottom layer) … 1 (top layer). */
  #fraction() {
    return this.count > 1 ? this.#index() / (this.count - 1) : 1;
  }

  #emit(layer) {
    const next = Math.min(Math.max(layer, 0), this.count - 1);
    if (next === this.#index()) return;
    this.dispatchEvent(new CustomEvent('layer-change', { detail: { layer: next }, bubbles: true, composed: true }));
  }

  #fromPointer(e) {
    const rect = this.shadowRoot.querySelector('.track').getBoundingClientRect();
    if (rect.height === 0 || this.count < 1) return;
    const t = 1 - (e.clientY - rect.top) / rect.height;
    this.#emit(Math.round(Math.min(Math.max(t, 0), 1) * (this.count - 1)));
  }

  #onPointerDown(e) {
    if (e.button !== 0) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    e.currentTarget.focus();
    this.#fromPointer(e);
  }

  #onPointerMove(e) {
    if (e.currentTarget.hasPointerCapture(e.pointerId)) this.#fromPointer(e);
  }

  #onKeyDown(e) {
    const steps = { ArrowUp: 1, ArrowRight: 1, ArrowDown: -1, ArrowLeft: -1, PageUp: 10, PageDown: -10 };
    let target;
    if (e.key in steps) target = this.#index() + steps[e.key];
    else if (e.key === 'Home') target = 0;
    else if (e.key === 'End') target = this.count - 1;
    else return;
    e.preventDefault();
    this.#emit(target);
  }

  render() {
    if (this.count < 1) return html``;
    const index = this.#index();
    const percent = `${this.#fraction() * 100}%`;
    const bar = html`
      <div class="fill" style=${styleMap({ height: percent })}></div>
      <div class="handle" style=${styleMap({ bottom: `calc(${percent} - 2px)` })}></div>
    `;
    const track = this.readonly
      ? html`<div class="track" role="progressbar" aria-orientation="vertical" aria-label="Layer"
          aria-valuemin="1" aria-valuemax=${this.count} aria-valuenow=${index + 1}
          aria-valuetext="Layer ${index + 1} of ${this.count}">${bar}</div>`
      : html`<div class="track" role="slider" tabindex="0" aria-orientation="vertical" aria-label="Layer"
          aria-valuemin="1" aria-valuemax=${this.count} aria-valuenow=${index + 1}
          aria-valuetext="Layer ${index + 1} of ${this.count}"
          @pointerdown=${this.#onPointerDown} @pointermove=${this.#onPointerMove} @keydown=${this.#onKeyDown}>${bar}</div>`;
    return html`
      <div class="card">
        <div class="number">${this.count}</div>
        ${track}
        <div class="number">${index + 1}</div>
        <div class="caption">${this.caption}</div>
      </div>
    `;
  }
}

customElements.define('layer-scrubber', LayerScrubber);
