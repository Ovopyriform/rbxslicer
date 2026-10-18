import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import '../design-system/icon-button.js';
import '../design-system/rbx-toggle.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';
import { PLAYBACK_SPEEDS, formatClock } from './toolpath-playback.js';

/** What each kind of stop is called in a band's tooltip. */
const WAIT_LABELS = {
  homing: 'Homing and purge',
  toolChange: 'Tool change',
  dwell: 'Dwell',
  heat: 'Heat wait — not counted in the print-time estimate',
};

/**
 * `<toolpath-timeline .start=${0} .end=${42} .time=${12} .waits=${[…]}>` — the Preview stage's
 * playback bar: restart and play/pause, a track over the current layer's span of the print clock
 * with every stop in it marked as a band, the position in the layer, a speed picker and the
 * "Include waits" switch. Net-new — the design has no playback — built from the system's own
 * pieces.
 *
 * Presentational: nothing changes locally. It fires composed `playback-toggle`,
 * `playback-restart`, `time-change` `{time}` (dragging or keying the track, clamped into the
 * layer), `speed-change` `{speed}` and `include-waits-change` `{value}`; the parent owns the
 * clock. `start`/`end` are seconds on the print clock; `waits` is every stop of the print
 * (`SlicePreviewWait`s) and only those inside the span are drawn — a zero-length one (a heat wait
 * the estimate does not time) as a thin tick, the rest as a band as wide as the stop is long.
 */
class ToolpathTimeline extends LitElement {
  static properties = {
    /** Seconds on the print clock where the track starts and ends (the current layer). */
    start: { type: Number },
    end: { type: Number },
    /** Seconds on the print clock now. */
    time: { type: Number },
    playing: { type: Boolean },
    speed: { type: Number },
    speeds: { type: Array },
    /** When off, playback jumps over the stops — they are still marked. */
    includeWaits: { type: Boolean },
    /** @type {import('../bridge/bridge-contract.js').SlicePreviewWait[]} */
    waits: { type: Array },
  };

  static styles = css`
    :host {
      display: block;
    }
    .bar {
      box-sizing: border-box;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 6px 12px;
      padding: 8px 12px;
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      font-size: var(--fs-11);
      color: var(--text-2);
    }
    .buttons {
      display: flex;
      gap: 2px;
    }
    .track-wrap {
      flex: 1 1 180px;
      min-width: 120px;
      padding: 8px 0;
    }
    .track {
      position: relative;
      height: 8px;
      border-radius: 4px;
      background: var(--surface-3);
      cursor: pointer;
      touch-action: none;
    }
    .track:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .fill {
      position: absolute;
      inset: 0 auto 0 0;
      border-radius: 4px;
      background: var(--text-3);
      opacity: 0.35;
    }
    .band {
      position: absolute;
      top: 0;
      bottom: 0;
      min-width: 3px;
      background: var(--warning);
      opacity: 0.55;
    }
    .tick {
      position: absolute;
      top: -2px;
      bottom: -2px;
      width: 1px;
      background: var(--text-4);
    }
    .playhead {
      position: absolute;
      top: -4px;
      bottom: -4px;
      width: 2px;
      margin-left: -1px;
      border-radius: 1px;
      background: var(--text);
    }
    .readout {
      min-width: 78px;
      text-align: right;
      white-space: nowrap;
      font-variant-numeric: tabular-nums;
    }
    .readout strong {
      font-weight: var(--fw-medium);
      color: var(--text);
    }
    select {
      ${nativeSelectBase}
      padding: 3px 6px;
    }
    .waits {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      white-space: nowrap;
    }
    .waits span {
      cursor: pointer;
    }
  `;

  constructor() {
    super();
    this.start = 0;
    this.end = 0;
    this.time = 0;
    this.playing = false;
    this.speed = 1;
    this.speeds = PLAYBACK_SPEEDS;
    this.includeWaits = false;
    this.waits = [];
  }

  #span() {
    return Math.max(this.end - this.start, 0);
  }

  /** 0 (start of the layer) … 1 (end of it). */
  #fraction(time) {
    const span = this.#span();
    return span > 0 ? Math.min(Math.max((time - this.start) / span, 0), 1) : 0;
  }

  #emit(name, detail) {
    this.dispatchEvent(new CustomEvent(name, { detail, bubbles: true, composed: true }));
  }

  #seek(time) {
    this.#emit('time-change', { time: Math.min(Math.max(time, this.start), this.end) });
  }

  #fromPointer(e) {
    const rect = e.currentTarget.getBoundingClientRect();
    if (rect.width === 0) return;
    this.#seek(this.start + Math.min(Math.max((e.clientX - rect.left) / rect.width, 0), 1) * this.#span());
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
    const steps = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1, PageUp: 10, PageDown: -10 };
    if (e.key in steps) this.#seek(this.time + steps[e.key] * (e.shiftKey ? 10 : 1));
    else if (e.key === 'Home') this.#seek(this.start);
    else if (e.key === 'End') this.#seek(this.end);
    else return;
    e.preventDefault();
  }

  #title(wait) {
    const label = WAIT_LABELS[wait.kind] ?? 'Stop';
    const seconds = wait.end - wait.start;
    return seconds > 0 ? `${label} · ${seconds < 10 ? seconds.toFixed(1) : Math.round(seconds)} s` : label;
  }

  #renderWaits() {
    const span = this.#span();
    if (span <= 0) return '';
    const inSpan = (w) => (w.end === w.start ? w.start >= this.start && w.start <= this.end : w.end > this.start && w.start < this.end);
    return this.waits
      .filter(inSpan)
      .map((w) => {
        const left = `${this.#fraction(w.start) * 100}%`;
        if (w.end === w.start) return html`<div class="tick" title=${this.#title(w)} style=${styleMap({ left })}></div>`;
        const width = `${(this.#fraction(w.end) - this.#fraction(w.start)) * 100}%`;
        return html`<div class="band" title=${this.#title(w)} style=${styleMap({ left, width })}></div>`;
      });
  }

  render() {
    const percent = `${this.#fraction(this.time) * 100}%`;
    const elapsed = Math.max(this.time - this.start, 0);
    return html`
      <div class="bar">
        <div class="buttons">
          <icon-button variant="ghost" icon="reset" label="Restart from the beginning"
            @click=${() => this.#emit('playback-restart', {})}></icon-button>
          <icon-button variant="ghost" icon=${this.playing ? 'pause' : 'play'} label=${this.playing ? 'Pause' : 'Play'}
            @click=${() => this.#emit('playback-toggle', {})}></icon-button>
        </div>
        <div class="track-wrap">
          <div class="track" role="slider" tabindex="0" aria-label="Position in this layer"
            aria-valuemin=${this.start} aria-valuemax=${this.end} aria-valuenow=${this.time}
            aria-valuetext="${formatClock(elapsed)} of ${formatClock(this.#span())} into the layer"
            @pointerdown=${this.#onPointerDown} @pointermove=${this.#onPointerMove} @keydown=${this.#onKeyDown}>
            <div class="fill" style=${styleMap({ width: percent })}></div>
            ${this.#renderWaits()}
            <div class="playhead" style=${styleMap({ left: percent })}></div>
          </div>
        </div>
        <div class="readout" title="Time into this layer / length of this layer">
          <strong>${formatClock(elapsed)}</strong> / ${formatClock(this.#span())}
        </div>
        <select aria-label="Playback speed" @change=${(e) => this.#emit('speed-change', { speed: Number(e.target.value) })}>
          ${this.speeds.map((s) => html`<option value=${s} ?selected=${s === this.speed}>${s}×</option>`)}
        </select>
        <div class="waits" title="Off: playback jumps over the marked stops">
          <rbx-toggle label="Include waits" ?checked=${this.includeWaits}
            @toggle-change=${(e) => { e.stopPropagation(); this.#emit('include-waits-change', { value: e.detail.checked }); }}></rbx-toggle>
          <span @click=${() => this.#emit('include-waits-change', { value: !this.includeWaits })}>Include waits</span>
        </div>
      </div>
    `;
  }
}

customElements.define('toolpath-timeline', ToolpathTimeline);
