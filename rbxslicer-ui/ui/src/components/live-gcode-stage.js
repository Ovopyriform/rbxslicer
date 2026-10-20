import { LitElement, html, css } from 'lit';
import { bridge } from '../bridge/java-bridge.js';
import './toolpath-viewport.js';
import './layer-scrubber.js';

/**
 * `<live-gcode-stage .printer=${printer} .printJob=${job}>` — the Monitor's stage while a print this
 * app started is running: `Monitor.jsx`'s `LiveGcodeStage`, "the Preview viewport, but the layer
 * rail follows print progress instead of being scrubbable".
 *
 * It is `toolpath-viewport.js` over the slice the job kept (`CMD_GET_PRINT_JOB_PREVIEW`, fetched
 * once per job), driven entirely by the pushed `printJob`: its `time` is the clock at the printer's
 * line number, so everything finished is drawn, the move in progress is part-grown and the head cone
 * sits where the nozzle is — exactly Preview's playback, with the printer holding the clock. The
 * layer rail is `layer-scrubber` in `readonly`; there is no tool strip, no playback bar and no
 * travel toggle, so nothing here can change what is shown but the print itself. Only the camera is
 * the viewer's own: orbit and zoom still work, and touch no print state.
 *
 * Deltas from the design: the info readout reads Layer / Z / Speed as the design does but at the
 * bottom-left like Preview's own (the design's `ViewportInfo` is not ported); colouring is fixed to
 * feature type, as Preview opens.
 */
class LiveGcodeStage extends LitElement {
  static properties = {
    /** @type {import('../bridge/bridge-contract.js').PrinterSummary} */
    printer: { type: Object },
    /** @type {import('../bridge/bridge-contract.js').PrintJob} a running job's entry */
    printJob: { type: Object },
    _preview: { state: true },
    _error: { state: true },
  };

  static styles = css`
    :host {
      display: block;
      position: relative;
      flex: 1;
      min-height: 0;
      overflow: hidden;
      border-radius: var(--r-lg);
      border: var(--hairline) solid var(--border);
      background: linear-gradient(180deg, var(--canvas-from) 0%, var(--canvas-to) 100%);
    }

    toolpath-viewport {
      position: absolute;
      inset: 0;
    }

    .chip {
      position: absolute;
      top: 12px;
      left: 12px;
      z-index: 2;
      display: flex;
      align-items: center;
      gap: 6px;
      padding: var(--sp-2) var(--sp-4);
      font-size: var(--fs-11);
      color: var(--text-2);
      background: var(--surface);
      box-shadow: var(--ring-hairline);
      border-radius: var(--r-sm);
    }
    .dot {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: var(--brand);
      animation: rbx-pulse 1.5s infinite;
    }
    @keyframes rbx-pulse {
      0%, 100% { opacity: 1; }
      50% { opacity: 0.35; }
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
      right: 88px;
      bottom: 16px;
      z-index: 2;
      display: flex;
      flex-wrap: wrap;
      gap: 4px 16px;
      width: fit-content;
      max-width: calc(100% - 104px);
      box-sizing: border-box;
      padding: 8px 12px;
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

    .note {
      position: absolute;
      inset: 0;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 12px;
      text-align: center;
      font-size: var(--fs-12);
      color: var(--text-3);
      pointer-events: none;
    }
    .note.error {
      color: var(--danger);
    }
  `;

  /** Which printer's job the loaded (or loading) preview belongs to. */
  #key = null;

  constructor() {
    super();
    this.printer = null;
    this.printJob = null;
    this._preview = null;
    this._error = '';
  }

  /** The slice is kept per job, so it is fetched when the job changes — not on every position push. */
  willUpdate() {
    const key = this.printJob && this.printer ? `${this.printer.identity}/${this.printJob.jobId}` : null;
    if (key === this.#key) return;
    this.#key = key;
    this._preview = null;
    this._error = '';
    if (key) this.#load(key);
  }

  async #load(key) {
    try {
      const preview = await bridge.getPrintJobPreview(this.printer.identity);
      if (key === this.#key) this._preview = preview;
    } catch (err) {
      if (key !== this.#key) return;
      console.error('getPrintJobPreview failed:', err);
      this._error = err.message;
    }
  }

  render() {
    const job = this.printJob;
    if (!job) return html``;
    return html`
      <toolpath-viewport .printer=${this.printer} .preview=${this._preview} .layer=${job.layer}
        .colorBy=${'type'} .showTravel=${false} .time=${job.time}></toolpath-viewport>
      <div class="chip"><span class="dot"></span>Following print</div>
      <layer-scrubber readonly caption="printing" .count=${job.layerCount} .value=${job.layer}></layer-scrubber>
      <div class="info">
        <span>Layer <strong>${job.layer + 1} / ${job.layerCount}</strong></span>
        <span>Z: <strong>${job.z.toFixed(2)} mm</strong></span>
        <span>Speed: <strong>${Math.round(job.speed)} mm/s</strong></span>
      </div>
      ${this._error ? html`<div class="note error" role="alert">${this._error}</div>` : ''}
    `;
  }
}

customElements.define('live-gcode-stage', LiveGcodeStage);
