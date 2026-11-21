import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import '../design-system/estimate-list.js';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import '../design-system/segmented-control.js';
import '../design-system/side-panel-section.js';
import { cssColour } from '../design-system/css-colour.js';
import './layer-scrubber.js';
import './toolpath-timeline.js';
import './toolpath-viewport.js';
import { DEFAULT_PLAYBACK_SPEED, advance, formatClock, layerAt, skippableWaits } from './toolpath-playback.js';
import { TYPE_LABELS, TYPE_TOKENS, SPEED_TOKENS } from './toolpath-colours.js';
import { formatDuration, formatFilament, formatGrams, formatLength } from './preview-format.js';
import { bridge } from '../bridge/java-bridge.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').SliceStatus} SliceStatus */
/** @typedef {import('../bridge/bridge-contract.js').SlicePreview} SlicePreview */

const COLOUR_MODES = [
  { value: 'type', label: 'Type' },
  { value: 'reel', label: 'Reel' },
  { value: 'speed', label: 'Speed' },
];

/** Kept across mounts (switching to Prepare and back, or to another project) — a session preference, not saved. */
let rememberedColorBy = 'type';
let rememberedSpeed = DEFAULT_PLAYBACK_SPEED;
/** Off by default: watching a print is mostly about the moves, so playback jumps over the stops unless asked not to. */
let rememberedIncludeWaits = false;

/** The longest a frame may advance the clock by: a backgrounded tab must not leap through the print on return. */
const MAX_FRAME_SECONDS = 0.25;

/**
 * `<preview-view>` — the Preview screen: the sliced toolpath in 3D on the left, a 320px panel on
 * the right with how it is coloured (colour-by + legend), the print estimate, nozzle shares and the
 * reels it uses. Layout follows `ui_kits/rbxslicer/Preview.jsx`; the data is real, so where the
 * design's mock figures have no source they are dropped rather than faked — see below.
 *
 * `sliceStatus` (from `AppState`) says whether the active project has a cached slice and whether it
 * is out of date; this view fetches the `SlicePreview` summary whenever its `slicedAt` changes
 * (`CMD_GET_SLICE_PREVIEW`) and hands it to `<toolpath-viewport>`, which fetches the binary
 * toolpath itself. A stale slice still shows, under an "out of date" banner. With no slice there
 * is a centred card with a Slice button — it fires `slice-request` rather than calling the bridge
 * (Rule B-5/L-7), and `workspace-mode.js` runs the same flow as its own Slice button.
 *
 * **Playback** (net-new — the design has none): the tool strip's play button switches the stage
 * into a replay of the print on the print-time estimate's own clock (`toolpath-playback.js`,
 * `toolpath-timeline.js`, and `<toolpath-viewport .time>` drawing it with a cone for the head).
 * This view owns the clock: a `requestAnimationFrame` loop that runs only while playing,
 * `advance()`s `_time` by real time × the chosen speed (jumping over the stops unless "Include
 * waits" is on) and follows the layer the clock is in — so the layer scrubber moves with it, and
 * dragging that jumps the clock to the start of the layer it picks. Switching it on starts
 * paused, from the beginning of the layer being shown — or of the print when that is the top
 * layer, which is only what the screen opens on. A new slice ends playback.
 *
 * **Deltas from the design:** the "Speed at layer" readout (the toolpath has per-segment speeds,
 * not one per layer), the 0.4/0.8 mm nozzle descriptions and the "At layer" nozzle row (the sliced
 * file doesn't record nozzle diameters, only which tool printed what — so a nozzle row names the
 * reel it fed instead) are dropped; the design's
 * "Reel usage" is built from the reels the slice actually used (the cached slice's materials), not
 * the ones loaded now; "Layer" colouring is not built; the wireframe tool is dropped.
 */
class PreviewView extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} the active printer, for the bed */
    printer: { type: Object },
    /** @type {?SliceStatus} whether the active project has a cached slice and if it is stale */
    sliceStatus: { type: Object },
    /** Why Slice can't run right now (shown as its title), or empty when it can. */
    sliceBlockedReason: { type: String },
    /** The active project is being sliced: its controls are `inert` (`workspace-mode.js` puts the progress dialog over this view). */
    slicing: { type: Boolean },
    _preview: { state: true },
    _loading: { state: true },
    _error: { state: true },
    _layer: { state: true },
    _colorBy: { state: true },
    _showTravel: { state: true },
    _playback: { state: true },
    _playing: { state: true },
    _time: { state: true },
    _speed: { state: true },
    _includeWaits: { state: true },
  };

  static styles = css`
    :host {
      display: grid;
      grid-template-columns: 1fr var(--w-side-panel);
      height: 100%;
      min-height: 0;
      overflow: hidden;
    }

    .stage {
      background: var(--surface);
      padding: 0 var(--sp-2) var(--sp-5) var(--sp-5);
      min-width: 0;
      min-height: 0;
    }

    .canvas {
      position: relative;
      height: 100%;
      overflow: hidden;
      border-radius: var(--r-lg);
      border: var(--hairline) solid var(--border);
      background: linear-gradient(180deg, var(--canvas-from) 0%, var(--canvas-to) 100%);
    }
    .canvas[inert] > * {
      opacity: 0.3;
    }

    .tools {
      position: absolute;
      top: 16px;
      left: 16px;
      z-index: 2;
      display: flex;
      flex-direction: column;
      gap: 4px;
    }

    layer-scrubber {
      position: absolute;
      top: 16px;
      right: 16px;
      bottom: 16px;
      width: 56px;
      z-index: 2;
    }

    /* the readout, and the playback bar under it when it is on; clear of the layer scrubber */
    .dock {
      position: absolute;
      left: 16px;
      right: 88px;
      bottom: 16px;
      z-index: 2;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 8px;
    }
    .dock toolpath-timeline {
      align-self: stretch;
    }

    .info {
      display: flex;
      flex-wrap: wrap;
      gap: 4px 16px;
      width: fit-content;
      max-width: 100%;
      padding: 8px 12px;
      box-sizing: border-box;
      font-size: var(--fs-11);
      color: var(--text-2);
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
    }
    .info strong {
      font-weight: var(--fw-medium);
      color: var(--text);
    }
    .info span {
      white-space: nowrap;
    }

    .banner {
      position: absolute;
      top: 16px;
      left: 50%;
      transform: translateX(-50%);
      z-index: 2;
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 6px 6px 12px;
      font-size: var(--fs-12);
      color: var(--warning-text, var(--text));
      background: var(--surface);
      border: var(--hairline) solid var(--warning);
      border-radius: var(--r-md);
      white-space: nowrap;
    }

    .empty {
      position: absolute;
      inset: 0;
      z-index: 1;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 40px;
    }
    .empty-card {
      box-sizing: border-box;
      width: 100%;
      max-width: 420px;
      padding: 36px 48px;
      text-align: center;
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-lg);
    }
    .empty-badge {
      width: 48px;
      height: 48px;
      margin: 0 auto 16px;
      display: grid;
      place-items: center;
      background: var(--surface-2);
      color: var(--text-2);
      border-radius: var(--r-md);
    }
    .empty-title {
      margin: 0 0 6px;
      font-size: var(--fs-16);
      font-weight: var(--fw-medium);
      color: var(--text);
    }
    .empty-description {
      margin: 0 0 18px;
      font-size: var(--fs-13);
      color: var(--text-3);
    }
    .error {
      margin: 0 0 14px;
      font-size: var(--fs-12);
      color: var(--danger);
    }

    .side {
      min-width: 0;
      min-height: 0;
      overflow-y: auto;
      border-left: var(--hairline) solid var(--border);
      background: var(--surface);
    }
    .side[inert] {
      opacity: 0.45;
    }

    .legend-row {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 3px 0;
      font-size: var(--fs-11);
      color: var(--text-2);
    }
    .swatch {
      width: 12px;
      height: 4px;
      border-radius: 2px;
      flex-shrink: 0;
    }
    .swatch.travel {
      border-top: 1px dashed var(--info);
    }
    .ramp {
      height: 6px;
      margin: 4px 0;
      border-radius: 3px;
      background: linear-gradient(90deg, var(--ramp-0), var(--ramp-1), var(--ramp-2), var(--ramp-3));
    }
    .ramp-labels {
      display: flex;
      justify-content: space-between;
      font-size: var(--fs-11);
      color: var(--text-3);
    }

    .card {
      padding: 10px 12px;
      border-radius: var(--r-md);
      background: var(--surface-2);
    }
    .item {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 4px 0;
    }
    .item .dot {
      width: 10px;
      height: 10px;
      border-radius: 50%;
      flex-shrink: 0;
    }
    .item .grow {
      flex: 1;
      min-width: 0;
    }
    .item .name {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
    }
    .item .sub {
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .item .figure {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
    }
    .foot {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      margin-top: 6px;
      padding-top: 8px;
      border-top: var(--hairline) solid var(--border);
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .foot strong {
      font-weight: var(--fw-medium);
      color: var(--text);
    }
  `;

  /** The `slicedAt` the current `_preview` (or the in-flight fetch) is for. */
  #fetchedFor = null;
  #fetchGeneration = 0;

  constructor() {
    super();
    this.printer = null;
    this.sliceStatus = null;
    this.sliceBlockedReason = '';
    this.slicing = false;
    this._preview = null;
    this._loading = false;
    this._error = '';
    this._layer = 0;
    this._colorBy = rememberedColorBy;
    this._showTravel = false;
    this._playback = false;
    this._playing = false;
    this._time = 0;
    this._speed = rememberedSpeed;
    this._includeWaits = rememberedIncludeWaits;
  }

  #frameRequest = 0;
  #lastFrame = 0;
  #stopsFor = null; // `{waits, stops}`: skippableWaits() of the preview's waits, kept while they are the same array
  #stopsSource = null;

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#stopLoop();
  }

  /** Marks the loading state in the same update as the status change that causes it. */
  willUpdate(changed) {
    if (!changed.has('sliceStatus')) return;
    const slicedAt = this.sliceStatus?.slicedAt ?? null;
    if (slicedAt === this.#fetchedFor) return;
    if (slicedAt === null) {
      this.#endPlayback();
      this._preview = null;
      this._loading = false;
      this._error = '';
    } else {
      this._loading = true;
    }
  }

  updated(changed) {
    if (changed.has('sliceStatus')) this.#syncPreview();
    // The timeline is inert while slicing, so don't leave the replay clock running behind it.
    if (changed.has('slicing') && this.slicing && this._playing) this.#pause();
  }

  async #syncPreview() {
    const slicedAt = this.sliceStatus?.slicedAt ?? null;
    if (slicedAt === this.#fetchedFor) return;
    this.#fetchedFor = slicedAt;
    const generation = ++this.#fetchGeneration;
    if (slicedAt === null) return;
    try {
      const preview = await bridge.getSlicePreview();
      if (generation !== this.#fetchGeneration) return;
      this.#endPlayback(); // its clock belonged to the last slice
      this._preview = preview;
      this._layer = Math.max(preview.layers.length - 1, 0); // a new slice opens on its top layer
      this._error = '';
    } catch (e) {
      if (generation !== this.#fetchGeneration) return;
      console.error('getSlicePreview failed:', e);
      this._error = e.message || 'Could not load the sliced preview';
    } finally {
      if (generation === this.#fetchGeneration) this._loading = false;
    }
  }

  /** The stops playback jumps over, or none when it is to play them out. */
  #stops() {
    if (this._includeWaits) return [];
    const waits = this._preview?.waits ?? [];
    if (this.#stopsSource !== waits) {
      this.#stopsSource = waits;
      this.#stopsFor = skippableWaits(waits);
    }
    return this.#stopsFor;
  }

  #stopLoop() {
    cancelAnimationFrame(this.#frameRequest);
    this.#frameRequest = 0;
  }

  #endPlayback() {
    this.#stopLoop();
    this._playback = false;
    this._playing = false;
    this._time = 0;
  }

  #togglePlayback() {
    if (this._playback) {
      this.#endPlayback();
      return;
    }
    const layers = this._preview.layers;
    // opens on the top layer by default, which is not a choice to play only that one
    const atTop = this._layer >= layers.length - 1;
    this._time = atTop ? 0 : layers[this._layer].timeStart;
    this._layer = layerAt(layers, this._time);
    this._playback = true;
  }

  #play() {
    this._playing = true;
    this.#lastFrame = performance.now();
    this.#frameRequest = requestAnimationFrame(this.#step);
  }

  #pause() {
    this._playing = false;
    this.#stopLoop();
  }

  #togglePlaying() {
    if (this._playing) {
      this.#pause();
      return;
    }
    if (this._time >= this._preview.duration) this.#seek(0); // play again from the top
    this.#play();
  }

  #restart() {
    this.#seek(0);
    this.#stopLoop();
    this.#play();
  }

  #seek(time) {
    this._time = time;
    this._layer = layerAt(this._preview.layers, time);
  }

  #step = (now) => {
    const elapsed = Math.min((now - this.#lastFrame) / 1000, MAX_FRAME_SECONDS);
    this.#lastFrame = now;
    const end = this._preview.duration;
    this.#seek(advance(this._time, elapsed, this._speed, this.#stops(), end));
    if (this._time >= end) {
      this.#pause();
      return;
    }
    this.#frameRequest = requestAnimationFrame(this.#step);
  };

  #setSpeed(e) {
    this._speed = e.detail.speed;
    rememberedSpeed = this._speed;
  }

  #setIncludeWaits(e) {
    this._includeWaits = e.detail.value;
    rememberedIncludeWaits = this._includeWaits;
  }

  /** Dragging the layer scrubber: the layer, and in playback the clock with it. */
  #setLayer(e) {
    this._layer = e.detail.layer;
    if (this._playback) this._time = this._preview.layers[this._layer].timeStart;
  }

  #requestSlice() {
    this.dispatchEvent(new CustomEvent('slice-request', { bubbles: true, composed: true }));
  }

  #setColorBy(e) {
    this._colorBy = e.detail.value;
    rememberedColorBy = this._colorBy;
  }

  #renderEmpty() {
    const blocked = this.sliceBlockedReason;
    return html`
      <div class="empty">
        <div class="empty-card">
          <div class="empty-badge"><rbx-icon name="layers" size="22"></rbx-icon></div>
          <h3 class="empty-title">${this._loading ? 'Loading preview…' : 'Not sliced yet'}</h3>
          <p class="empty-description">
            ${this._loading ? 'Reading the sliced layers.' : 'Slice the project to preview its layers and toolpaths.'}
          </p>
          ${this._error ? html`<p class="error">${this._error}</p>` : ''}
          ${this._loading ? '' : html`
            <rbx-button variant="primary" ?disabled=${Boolean(blocked)} title=${blocked} @click=${this.#requestSlice}>
              Slice
            </rbx-button>`}
        </div>
      </div>
    `;
  }

  #layerInfo() {
    const layers = this._preview?.layers ?? [];
    const layer = layers[Math.min(this._layer, layers.length - 1)];
    return { layers, layer };
  }

  #renderInfo() {
    const { layers, layer } = this.#layerInfo();
    if (!layer) return '';
    return html`
      <div class="info">
        <span>Layer <strong>${this._layer + 1} / ${layers.length}</strong></span>
        <span>Z: <strong>${layer.z.toFixed(2)} mm</strong></span>
        <span>Time at layer: <strong>${formatDuration(layer.seconds)}</strong></span>
        ${this._playback ? html`<span>Print time: <strong>${formatClock(this._time)} / ${formatClock(this._preview.duration)}</strong></span>` : ''}
      </div>
    `;
  }

  #renderTimeline() {
    if (!this._playback) return '';
    const layer = this.#layerInfo().layer;
    return html`
      <toolpath-timeline .start=${layer.timeStart} .end=${layer.timeEnd} .time=${this._time} .waits=${this._preview.waits ?? []}
        .playing=${this._playing} .speed=${this._speed} .includeWaits=${this._includeWaits}
        @playback-toggle=${this.#togglePlaying} @playback-restart=${this.#restart}
        @time-change=${(e) => this.#seek(e.detail.time)} @speed-change=${this.#setSpeed}
        @include-waits-change=${this.#setIncludeWaits}></toolpath-timeline>
    `;
  }

  #renderLegend() {
    const preview = this._preview;
    if (this._colorBy === 'reel') {
      return preview.reels.map((r) => html`
        <div class="legend-row">
          <span class="swatch" style=${styleMap({ background: cssColour(r.colourHex, 'var(--text-4)') })}></span>
          ${r.name ?? `Reel ${r.extruder + 1}`}
        </div>`);
    }
    if (this._colorBy === 'speed') {
      const ramp = Object.fromEntries(SPEED_TOKENS.map((token, i) => [`--ramp-${i}`, `var(${token})`]));
      return html`
        <div class="ramp" style=${styleMap(ramp)}></div>
        <div class="ramp-labels">
          <span>${Math.round(preview.speed.min)} mm/s</span><span>${Math.round(preview.speed.max)} mm/s</span>
        </div>`;
    }
    return html`
      ${TYPE_LABELS.map((label, i) => preview.typeVolumes[i] > 0 ? html`
        <div class="legend-row">
          <span class="swatch" style=${styleMap({ background: `var(${TYPE_TOKENS[i]})` })}></span>${label}
        </div>` : '')}
      <div class="legend-row"><span class="swatch travel" style=${styleMap({ background: 'var(--feature-travel)' })}></span>Travel move</div>`;
  }

  /** `Reel 2 · PLA Blue` for the extruder a nozzle fed — the reels are named by the slice, not by what is loaded now. */
  #reelLabel(extruder) {
    const name = this._preview.reels.find((r) => r.extruder === extruder)?.name;
    return name ? `Reel ${extruder + 1} · ${name}` : `Reel ${extruder + 1}`;
  }

  #renderNozzles() {
    const preview = this._preview;
    const used = preview.nozzles.filter((n) => n.volume > 0);
    if (used.length < 2) return '';
    const total = used.reduce((sum, n) => sum + n.volume, 0);
    return html`
      <side-panel-section title="Nozzles">
        <div class="card">
          ${used.map((n) => html`
            <div class="item">
              <span class="dot" style=${styleMap({ background: n.index === 0 ? 'var(--text-2)' : 'var(--text-4)' })}></span>
              <div class="grow">
                <div class="name">Nozzle ${n.index + 1}</div>
                <div class="sub">${this.#reelLabel(n.extruder)}</div>
              </div>
              <div class="figure">${Math.round((n.volume / total) * 100)}%</div>
            </div>`)}
          <div class="foot"><span>Tool changes</span><strong>${preview.toolChanges} across print</strong></div>
        </div>
      </side-panel-section>`;
  }

  #renderReels() {
    const reels = this._preview.reels;
    if (!reels.length) return '';
    return html`
      <side-panel-section title="Reel usage" last>
        <div class="card">
          ${reels.map((r) => html`
            <div class="item">
              <span class="dot" style=${styleMap({ background: cssColour(r.colourHex, 'var(--text-4)') })}></span>
              <div class="grow">
                <div class="name">${r.name ?? `Reel ${r.extruder + 1}`}</div>
                <div class="sub">Reel ${r.extruder + 1}</div>
              </div>
              <div class="figure">${r.grams == null ? formatLength(r.lengthM) : `${formatGrams(r.grams)} · ${formatLength(r.lengthM)}`}</div>
            </div>`)}
        </div>
      </side-panel-section>`;
  }

  #renderPanel() {
    const preview = this._preview;
    const { layers, layer } = this.#layerInfo();
    return html`
      <side-panel-section title="Color by">
        <rbx-segmented-control fill .options=${COLOUR_MODES} .value=${this._colorBy}
          @sc-change=${this.#setColorBy}></rbx-segmented-control>
      </side-panel-section>
      <side-panel-section title="Legend">${this.#renderLegend()}</side-panel-section>
      <side-panel-section title="Estimate">
        <estimate-list .rows=${[
          { label: 'Print time', value: formatDuration(preview.predictedDuration) },
          { label: 'Filament', value: formatFilament(preview.reels) },
          { label: 'Total layers', value: String(layers.length) },
          { label: 'Time on this layer', value: layer ? formatDuration(layer.seconds) : '—', total: true },
        ]}></estimate-list>
      </side-panel-section>
      ${this.#renderNozzles()}
      ${this.#renderReels()}
    `;
  }

  render() {
    const preview = this._preview;
    const hasSlice = Boolean(this.sliceStatus);
    const showPreview = Boolean(preview) && hasSlice;
    return html`
      <div class="stage">
        <div class="canvas" ?inert=${this.slicing}>
          <toolpath-viewport .printer=${this.printer} .preview=${showPreview ? preview : null}
            .layer=${this._layer} .colorBy=${this._colorBy} .showTravel=${this._showTravel}
            .time=${this._playback ? this._time : null}></toolpath-viewport>
          ${showPreview ? html`
            <div class="tools">
              <icon-button variant="viewport" icon="travel" label="Travel moves" ?active=${this._showTravel}
                @click=${() => { this._showTravel = !this._showTravel; }}></icon-button>
              <icon-button variant="viewport" icon="play" label="Toolpath playback" ?active=${this._playback}
                @click=${this.#togglePlayback}></icon-button>
            </div>
            <layer-scrubber .count=${preview.layers.length} .value=${this._layer}
              @layer-change=${this.#setLayer}></layer-scrubber>
            <div class="dock">
              ${this.#renderInfo()}
              ${this.#renderTimeline()}
            </div>` : ''}
          ${showPreview && this.sliceStatus.stale ? html`
            <div class="banner" role="status">
              Out of date — slice again to update the preview
              <rbx-button variant="primary" ?disabled=${Boolean(this.sliceBlockedReason)} title=${this.sliceBlockedReason}
                @click=${this.#requestSlice}>Slice</rbx-button>
            </div>` : ''}
          ${showPreview ? '' : this.#renderEmpty()}
        </div>
      </div>
      <div class="side" ?inert=${!showPreview || this.slicing}>
        ${showPreview ? this.#renderPanel() : ''}
      </div>
    `;
  }
}

customElements.define('preview-view', PreviewView);
