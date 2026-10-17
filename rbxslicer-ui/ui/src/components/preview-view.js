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
import './toolpath-viewport.js';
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
    _preview: { state: true },
    _loading: { state: true },
    _error: { state: true },
    _layer: { state: true },
    _colorBy: { state: true },
    _showTravel: { state: true },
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

    .info {
      position: absolute;
      left: 16px;
      bottom: 16px;
      z-index: 2;
      display: flex;
      flex-wrap: wrap;
      gap: 4px 16px;
      width: fit-content;
      max-width: calc(100% - 104px);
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
    this._preview = null;
    this._loading = false;
    this._error = '';
    this._layer = 0;
    this._colorBy = rememberedColorBy;
    this._showTravel = false;
  }

  /** Marks the loading state in the same update as the status change that causes it. */
  willUpdate(changed) {
    if (!changed.has('sliceStatus')) return;
    const slicedAt = this.sliceStatus?.slicedAt ?? null;
    if (slicedAt === this.#fetchedFor) return;
    if (slicedAt === null) {
      this._preview = null;
      this._loading = false;
      this._error = '';
    } else {
      this._loading = true;
    }
  }

  updated(changed) {
    if (changed.has('sliceStatus')) this.#syncPreview();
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
      </div>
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
        <div class="canvas">
          <toolpath-viewport .printer=${this.printer} .preview=${showPreview ? preview : null}
            .layer=${this._layer} .colorBy=${this._colorBy} .showTravel=${this._showTravel}></toolpath-viewport>
          ${showPreview ? html`
            <div class="tools">
              <icon-button variant="viewport" icon="travel" label="Travel moves" ?active=${this._showTravel}
                @click=${() => { this._showTravel = !this._showTravel; }}></icon-button>
            </div>
            <layer-scrubber .count=${preview.layers.length} .value=${this._layer}
              @layer-change=${(e) => { this._layer = e.detail.layer; }}></layer-scrubber>
            ${this.#renderInfo()}` : ''}
          ${showPreview && this.sliceStatus.stale ? html`
            <div class="banner" role="status">
              Out of date — slice again to update the preview
              <rbx-button variant="primary" ?disabled=${Boolean(this.sliceBlockedReason)} title=${this.sliceBlockedReason}
                @click=${this.#requestSlice}>Slice</rbx-button>
            </div>` : ''}
          ${showPreview ? '' : this.#renderEmpty()}
        </div>
      </div>
      <div class="side" ?inert=${!showPreview}>
        ${showPreview ? this.#renderPanel() : ''}
      </div>
    `;
  }
}

customElements.define('preview-view', PreviewView);
