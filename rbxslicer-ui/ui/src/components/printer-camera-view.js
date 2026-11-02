import { LitElement, html, css } from 'lit';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').CameraFrame} CameraFrame */

/**
 * `<printer-camera-view .printer=${printer}>` — the Monitor's Camera tab stage: a port of
 * `Monitor.jsx`'s `CameraStage` for a camera on the printer's Root. It shows the most recent
 * snapshot, refreshed every five seconds.
 *
 * It owns the feed's lifetime: it starts it on mount and stops it on unmount (Rule B-6, as
 * `monitor-idle-mode.js` does for the printer-detail push), so the Root is asked for pictures only
 * while this is on screen — switching to the Status tab, closing Monitor, leaving Workspace, or
 * the printer losing its camera all remove it and so stop the feed. Java does the polling; each
 * snapshot arrives as a pushed `cameraFrame` notice (`identity`, `rev`, `capturedAt`, maybe
 * `error`), and the picture is loaded from `app://printer-camera/<identity>?rev=<rev>` — never
 * through the JSON bridge. A notice for another printer is ignored (the feed follows the active
 * printer, and a switch doesn't clear the last notice first).
 *
 * A failed snapshot keeps the last good picture on screen and flags the failure beside it, so a
 * camera that blips doesn't blank the view.
 *
 * Deltas from the design's `CameraStage`: no LIVE pulse (five-second stills aren't live), and no
 * light / snapshot / fullscreen buttons or layer readout — none has a backend yet. The stage is
 * `--surface-3` rather than the design's literal `#181818`, which is not a token.
 */
class PrinterCameraView extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    /** @type {PrinterSummary} */
    printer: { type: Object },
    _startError: { state: true },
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
      background: var(--surface-3);
    }

    img {
      position: absolute;
      inset: 0;
      width: 100%;
      height: 100%;
      object-fit: contain;
    }

    .chip {
      position: absolute;
      z-index: 1;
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
    .chip.name {
      top: 12px;
      left: 12px;
    }
    .chip.time {
      top: 12px;
      right: 12px;
      font-family: var(--font-mono);
    }
    .chip.error {
      bottom: 12px;
      left: 12px;
      max-width: calc(100% - 24px);
      color: var(--danger);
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

  constructor() {
    super();
    this.printer = null;
    this._startError = '';
  }

  connectedCallback() {
    super.connectedCallback();
    this.#start();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    bridge.stopCameraFeed().catch((err) => console.error('stopCameraFeed failed:', err));
  }

  async #start() {
    this._startError = '';
    try {
      await bridge.startCameraFeed();
    } catch (err) {
      console.error('startCameraFeed failed:', err);
      this._startError = err?.message || 'The camera could not be started.';
    }
  }

  /** @returns {?CameraFrame} the pushed notice, but only once it names the printer being shown */
  #frame() {
    const frame = this.appState.state.cameraFrame;
    return frame && frame.identity === this.printer?.identity ? frame : null;
  }

  render() {
    if (!this.printer) return html``;
    const frame = this.#frame();
    const hasImage = frame?.rev !== undefined && frame?.rev !== null;
    const error = this._startError || frame?.error || '';
    const src = hasImage
      ? `app://printer-camera/${encodeURIComponent(this.printer.identity)}?rev=${frame.rev}`
      : '';

    return html`
      ${hasImage ? html`<img src=${src} alt="${this.printer.name} camera">` : ''}
      ${!hasImage ? html`
        <div class="note ${error ? 'error' : ''}" role=${error ? 'alert' : 'status'}>
          ${error || 'Waiting for the first snapshot…'}
        </div>` : ''}
      <div class="chip name">${this.printer.name} camera</div>
      ${hasImage && frame.capturedAt
        ? html`<div class="chip time" title="When this snapshot was taken">
            ${new Date(frame.capturedAt).toLocaleTimeString()}
          </div>`
        : ''}
      ${hasImage && error
        ? html`<div class="chip error" role="alert" title=${error}>Snapshot failed. Showing the last one.</div>`
        : ''}
    `;
  }
}

customElements.define('printer-camera-view', PrinterCameraView);
