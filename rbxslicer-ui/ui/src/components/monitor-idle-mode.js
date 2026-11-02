import { LitElement, html, css } from 'lit';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import './printer-head-section.js';
import './printer-temperatures-section.js';
import './printer-materials-section.js';
import './machine-scene.js';
import './axis-gizmo.js';
import './printer-lights.js';
import './live-gcode-stage.js';
import './live-gcode-log.js';
import './print-job-card.js';
import './printer-camera-view.js';
import { STATUS_LABEL } from './printer-card.js';
import { isLivePrint } from './print-job.js';
import { cssColour } from '../design-system/css-colour.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrinterStateDetail} PrinterStateDetail */
/** @typedef {import('../bridge/bridge-contract.js').PrintJob} PrintJob */

/**
 * The Monitor screen — `ui_kits/rbxslicer/Monitor.jsx`'s `MonitorView`. Idle (the default) it is
 * `MonitorIdle` + `MonitorSidePanel`'s not-printing branch; while the printer is running a print
 * this app started (`printJob`, its entry in the push's `printJobs`, in the `PRINTING` phase) it is
 * the `printing` branch: the centre is `live-gcode-stage.js` (the Preview viewport following the
 * print, read-only) over `live-gcode-log.js` (the lines being run), and the panel gains
 * `print-job-card.js` on top. Everything shown is driven by the pushed job — nothing here can move
 * the print on. A print this app did not start has no entry, so it keeps the idle view for now (the
 * Root server is to bring those in).
 *
 * `tab` is the Monitor tab `workspace-mode.js` chose. `'camera'` swaps only the centre for
 * `printer-camera-view.js` (the Root camera's latest snapshot) — over the gcode log while a print
 * is running, as `Monitor.jsx` stacks them — and leaves the side panel, and so the detail push
 * behind it, alone. The camera view starts and stops its own feed as it is mounted and removed.
 *
 * The idle centre is the machine itself: `machine-scene.js`'s drawing of the printer, with the jog dial
 * (`axis-gizmo.js`), the lights strip (`printer-lights.js`) and a status chip laid over it. The
 * lights are live — their commands go through the bridge from here and their state comes back by
 * push — and so is the dial: the centre home-all button (`CMD_HOME_ALL`, only while the printer is
 * idle: it runs as a macro job, after which the printer reports `busy`/"Homing" by push), each
 * axis wedge's click-to-home (`CMD_HOME_AXIS`) and drag/arrow-key jog (`CMD_JOG_AXIS`). Motion
 * commands share one in-flight lock and one error slot under the stage. The machine drawing's
 * head follows the pushed `printerState.position` — never a locally-assumed one.
 *
 * The right-hand status panel is the same head / materials sections Prepare uses
 * (`printer-head-section.js`, `printer-materials-section.js`, fed from the printers push's
 * `PrinterSummary`) plus temperatures (`printer-temperatures-section.js`), which need the
 * dialog-scoped detail push this component starts on mount and stops on unmount (see `#watch`,
 * Rule B-6) — it always follows the panel's own active-printer selection, so there is nothing to
 * restart when `printer` changes (Java re-pushes fresh detail for the newly-active printer on its
 * own). The old "Chamber" door/fan section is gone: the design folds the fan into the head card
 * and the chamber temperature into a temp card, and has no home for the door state.
 */
class MonitorIdleMode extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    /** @type {PrinterSummary} */
    printer: { type: Object },
    /** @type {?PrintJob} this printer's entry in the push's `printJobs`, if any */
    printJob: { type: Object },
    /** @type {'monitor'|'camera'} which centre to show; `'camera'` only takes effect with `printer.hasCamera` */
    tab: { type: String },
    offline: { type: Boolean, reflect: true },
    _lightsBusy: { state: true },
    _lightsError: { state: true },
    _motionBusy: { state: true },
    _motionError: { state: true },
    _heaterBusy: { state: true },
    _heaterError: { state: true },
  };

  static styles = css`
    :host {
      display: grid;
      grid-template-columns: 1fr var(--w-side-panel-wide);
      height: 100%;
      min-height: 0;
      overflow: hidden;
    }

    .centre {
      background: var(--surface);
      min-height: 0;
      padding: 0 var(--sp-2) var(--sp-5) var(--sp-5);
    }

    /* the live view stacks the stage over the gcode log, as Monitor.jsx does */
    .centre.live {
      display: flex;
      flex-direction: column;
      gap: var(--sp-5);
    }

    .stage {
      position: relative;
      overflow: hidden;
      height: 100%;
      min-height: 300px;
      border-radius: var(--r-lg);
      border: var(--hairline) solid var(--border);
      background: linear-gradient(180deg, var(--canvas-from) 0%, var(--canvas-to) 100%);
    }

    .chip {
      position: absolute;
      top: 12px;
      left: 12px;
      display: flex;
      align-items: center;
      gap: 7px;
      background: var(--surface);
      box-shadow: var(--ring-hairline);
      border-radius: var(--r-sm);
      padding: var(--sp-2) 9px;
      font-size: var(--fs-11);
      color: var(--text-2);
    }

    .dot {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: var(--success);
      animation: rbx-pulse 2.4s infinite;
    }
    :host([offline]) .dot {
      background: var(--text-4);
      animation: none;
    }

    .motion-error {
      position: absolute;
      left: 12px;
      bottom: 12px;
      max-width: 260px;
      font-size: var(--fs-11);
      color: var(--danger);
    }

    @keyframes rbx-pulse {
      0%, 100% { opacity: 1; }
      50% { opacity: 0.35; }
    }

    .side-panel {
      border-left: var(--hairline) solid var(--border);
      background: var(--surface);
      overflow-y: auto;
    }
  `;

  constructor() {
    super();
    this.printer = null;
    this.printJob = null;
    this.tab = 'monitor';
    this._lightsBusy = false;
    this._lightsError = '';
    this._motionBusy = false;
    this._motionError = '';
    this._heaterBusy = false;
    this._heaterError = '';
  }

  connectedCallback() {
    super.connectedCallback();
    this.#watch();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    bridge.stopPrinterDetail().catch((err) => console.error('stopPrinterDetail failed:', err));
  }

  /** Starts the detail push behind this page's right-hand panel. Always the active printer — see
   *  class Javadoc on why there is nothing to restart when `printer` changes; Java re-pushes fresh
   *  detail for the newly-active printer on its own. The response is applied the same way a push
   *  is (Rule B-6) — this call's only job is to start the push; every value it returns also
   *  arrives via the very first push. */
  async #watch() {
    try {
      const state = await bridge.startPrinterDetail();
      this.appState.update({ printerState: state });
    } catch (err) {
      console.error('startPrinterDetail failed:', err);
    }
  }

  /** @returns {?PrinterStateDetail} the shared push, but only once it actually names the printer
   *  this instance is showing — switching printers doesn't clear the previous value first (see
   *  bridge-contract.js's own note on `AppState.printerState`), so a stale flash is avoided by
   *  simply not rendering it until it catches up. */
  #liveState() {
    const state = this.appState.state.printerState;
    return state?.identity === this.printer?.identity ? state : null;
  }

  willUpdate() {
    this.offline = this.printer?.status === 'offline';
  }

  /** Whether the printer can take a command right now — only a connected printer can. */
  #commandable() {
    return !['offline', 'error', 'connecting'].includes(this.printer?.status);
  }

  /** Runs one light command: locks the strip while it's in flight, and surfaces a failure under it
   *  instead of swallowing it. The new state is never applied here — it arrives by push (Rule B-6)
   *  once the printer acknowledged, so the toggles only ever show what was actually sent. */
  async #sendLight(label, send) {
    if (this._lightsBusy) return;
    this._lightsBusy = true;
    this._lightsError = '';
    try {
      await send();
    } catch (err) {
      console.error(`${label} failed:`, err);
      this._lightsError = err.message;
    } finally {
      this._lightsBusy = false;
    }
  }

  #onChamberLight(e) {
    return this.#sendLight('setChamberLight', () => bridge.setChamberLight(e.detail.on, e.detail.daylight));
  }

  #onHeadLight(e) {
    return this.#sendLight('setHeadLight', () => bridge.setHeadLight(e.detail.on));
  }

  /** @returns {string} why the heater dials can't be used right now, or '' if they can. A heater
   *  write needs the printer idle (the host refuses otherwise), not just connected. */
  #heaterDisabledReason() {
    if (!this.#commandable()) return 'Printer is not connected';
    if (this._heaterBusy) return 'Working…';
    if (this.printer?.status !== 'idle') return 'Printer is busy';
    return '';
  }

  /** Runs one heater command under a single in-flight lock and surfaces a failure under the
   *  section. Nothing is applied locally — the new target/mode arrives by push (Rule B-6). */
  async #sendHeater(label, send) {
    if (this.#heaterDisabledReason()) return;
    this._heaterBusy = true;
    this._heaterError = '';
    try {
      await send();
    } catch (err) {
      console.error(`${label} failed:`, err);
      this._heaterError = err.message;
    } finally {
      this._heaterBusy = false;
    }
  }

  #onHeaterTarget(e) {
    return this.#sendHeater('setHeaterTarget', () => bridge.setHeaterTarget(e.detail.heater, e.detail.target));
  }

  #onHeaterPower(e) {
    return this.#sendHeater('setHeaterOn', () => bridge.setHeaterOn(e.detail.heater, e.detail.on));
  }

  /** @returns {string} why the home button can't be used right now, or '' if it can. Homing runs
   *  as a printer job, so (unlike the lights) it needs the printer idle, not just connected. */
  #homeDisabledReason() {
    if (!this.#commandable()) return 'Printer is not connected';
    if (this._motionBusy) return 'Working…';
    if (this.printer?.status !== 'idle') return 'Printer is busy';
    return '';
  }

  /** Starts homing. The new state is never applied here — the printer reports the job by push
   *  (`busy`/"Homing"), so the button only ever re-enables once the printer is idle again. A jog
   *  likewise reports `busy`/"Moving" until the host has seen the move finish. */
  async #onHomeAll() {
    if (this.#homeDisabledReason()) return;
    this._motionBusy = true;
    this._motionError = '';
    try {
      await bridge.homeAll();
    } catch (err) {
      console.error('homeAll failed:', err);
      this._motionError = err.message;
    } finally {
      this._motionBusy = false;
    }
  }

  /** Jogs one axis by the dial's drag/arrow-key step — same gating, busy and error handling as
   *  {@link #onHomeAll}, and the same one in-flight lock, so a jog and a home can never overlap.
   *  The head's new position is never applied here: it arrives by push as `printerState.position`
   *  and is only drawn once the printer is idle again. */
  async #onJog(e) {
    if (this.#homeDisabledReason()) return;
    this._motionBusy = true;
    this._motionError = '';
    try {
      await bridge.jogAxis(e.detail.axis, e.detail.distance);
    } catch (err) {
      console.error('jogAxis failed:', err);
      this._motionError = err.message;
    } finally {
      this._motionBusy = false;
    }
  }

  /** Homes one axis — same gating, busy and error handling as {@link #onHomeAll}. */
  async #onHome(e) {
    if (this.#homeDisabledReason()) return;
    this._motionBusy = true;
    this._motionError = '';
    try {
      await bridge.homeAxis(e.detail.axis);
    } catch (err) {
      console.error('homeAxis failed:', err);
      this._motionError = err.message;
    } finally {
      this._motionBusy = false;
    }
  }

  #chipLabel() {
    const status = this.printer.status;
    if (status === 'offline') return 'No connection';
    if (status === 'idle') return 'Ready';
    return STATUS_LABEL[status] || status;
  }

  render() {
    if (!this.printer) return html``;
    const live = this.#liveState();
    const homeDisabled = this.#homeDisabledReason();
    const printJob = isLivePrint(this.printJob) ? this.printJob : null;
    const camera = this.tab === 'camera' && this.printer.hasCamera;

    return html`
      ${camera ? html`
        <div class="centre live">
          <printer-camera-view .printer=${this.printer}></printer-camera-view>
          ${printJob ? html`<live-gcode-log .lines=${printJob.gcode} .current=${printJob.line}></live-gcode-log>` : ''}
        </div>` : printJob ? html`
        <div class="centre live">
          <live-gcode-stage .printer=${this.printer} .printJob=${printJob}></live-gcode-stage>
          <live-gcode-log .lines=${printJob.gcode} .current=${printJob.line}></live-gcode-log>
        </div>` : html`
      <div class="centre">
        <div class="stage">
          <machine-scene .printer=${this.printer} .position=${live?.position ?? null}
            ?offline=${this.offline}></machine-scene>
          <printer-lights .lights=${live?.lights ?? null}
            .colour=${cssColour(this.printer.colourHex)}
            ?disabled=${!this.#commandable()} ?busy=${this._lightsBusy} .error=${this._lightsError}
            @chamber-light-change=${this.#onChamberLight}
            @head-light-change=${this.#onHeadLight}></printer-lights>
          <axis-gizmo ?disabled=${!!homeDisabled} .disabledReason=${homeDisabled}
            @home-all=${this.#onHomeAll} @home=${this.#onHome} @jog=${this.#onJog}></axis-gizmo>
          ${this._motionError ? html`<div class="motion-error" role="alert">${this._motionError}</div>` : ''}
          <div class="chip">
            <span class="dot"></span>${this.printer.model} · ${this.#chipLabel()}
          </div>
        </div>
      </div>`}
      <div class="side-panel">
        ${printJob ? html`<print-job-card .printJob=${printJob}></print-job-card>` : ''}
        <printer-head-section .printer=${this.printer}
          .fanOn=${live ? live.ambient.fanOn : undefined}></printer-head-section>
        <printer-temperatures-section .printer=${this.printer} .live=${live}
          .disabledReason=${this.#heaterDisabledReason()} .error=${this._heaterError}
          @heater-target-change=${this.#onHeaterTarget}
          @heater-power-change=${this.#onHeaterPower}></printer-temperatures-section>
        <printer-materials-section .printer=${this.printer} last></printer-materials-section>
      </div>
    `;
  }
}

customElements.define('monitor-idle-mode', MonitorIdleMode);
