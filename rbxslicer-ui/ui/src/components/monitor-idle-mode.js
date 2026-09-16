import { LitElement, html, css } from 'lit';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import '../design-system/side-panel-section.js';
import '../design-system/head-card.js';
import '../design-system/temp-card.js';
import '../design-system/reel-card.js';
import '../design-system/pill.js';
import './empty-mode.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrinterStateDetail} PrinterStateDetail */
/** @typedef {import('../bridge/bridge-contract.js').HeaterStateSummary} HeaterStateSummary */

/** `HeaterStateSummary` → the small line under a temp-card's readout, e.g. "target 215°" /
 *  "standby" — mirrors `ui_kits/rbxslicer/Monitor.jsx`'s own `hotendTarget`/`bedTarget` mock
 *  values. `null` while the heater's state hasn't arrived yet (see `#renderTemps`). */
function heaterTargetLabel(heater) {
  if (!heater) return null;
  return heater.mode === 'OFF' ? 'standby' : `target ${heater.target}°`;
}

/**
 * The Monitor screen's idle state — `ui_kits/rbxslicer/Monitor.jsx`'s `MonitorIdle` +
 * `MonitorSidePanel`, not-printing branch (the `printing` branch — live g-code/camera follow —
 * isn't built, and neither is the Prepare/Preview live-print handoff that would lead to it).
 *
 * The centre — a live view of the machine plus manual jog/homing/heater controls — isn't built
 * yet either, and renders as two placeholder panels (same "not built yet" convention as
 * workspace-mode.js's own `<empty-mode>` for the whole main area, one `<empty-mode>` per centre
 * panel here instead of one for everything).
 *
 * The right-hand status panel is real: read-only temperatures, attached print head, loaded
 * reels and the chamber door/fan, sourced from the active printer's live `PrinterState` (Rule
 * B-6) via a detail push this component starts on mount and stops on unmount (see `#watch`) — it
 * always follows the panel's own active-printer selection, so there is nothing to restart when
 * `printer` changes (Java re-pushes fresh detail for the newly-active printer on its own). This is
 * deliberately separate from the printers panel's own `printers` summary's `reels`/`head` fields
 * (see `PrinterJson#printerSummaryJson`'s Javadoc) — this page's detail additionally carries
 * temperatures and the chamber door. No write path exists yet for anything shown here — no jog, no
 * heater target, no eject — so nothing here is a control to disable; head-card.js/reel-card.js/
 * temp-card.js are each ported as read-only-only variants in the first place (see their own class
 * Javadoc, and `HeadCard.d.ts`'s own "Omit for the read-only Monitor variant" note in the design
 * source).
 */
class MonitorIdleMode extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    /** @type {PrinterSummary} */
    printer: { type: Object },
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
      display: flex;
      flex-direction: column;
      min-height: 0;
      overflow: hidden;
    }
    .centre empty-mode {
      border-bottom: var(--hairline) solid var(--border);
    }
    .centre empty-mode:last-child {
      border-bottom: none;
    }

    .side-panel {
      border-left: var(--hairline) solid var(--border);
      background: var(--surface);
      overflow-y: auto;
    }

    .temps {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: var(--sp-3);
    }

    .row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: var(--sp-2) 0;
      font-size: var(--fs-12);
      color: var(--text-2);
    }

    .empty-note {
      font-size: var(--fs-12);
      color: var(--text-3);
    }
  `;

  constructor() {
    super();
    this.printer = null;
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

  render() {
    if (!this.printer) return html``;
    const live = this.#liveState();

    return html`
      <div class="centre">
        <empty-mode icon="printer" heading="Printer view"
          description="A live view of the machine isn't built yet."></empty-mode>
        <empty-mode icon="move" heading="Manual controls"
          description="Jog, homing and heater controls aren't built yet."></empty-mode>
      </div>
      <div class="side-panel">
        ${this.#renderHead(live)}
        ${this.#renderTemps(live)}
        ${this.#renderMaterials(live)}
        ${this.#renderChamber(live)}
      </div>
    `;
  }

  #renderHead(live) {
    const head = live?.head;
    return html`
      <side-panel-section title="Print head">
        ${head?.present
          ? html`<head-card .model=${head.typeCode} .detail=${head.name || (head.compatible ? '' : 'Not compatible with this printer')}></head-card>`
          : html`<div class="empty-note">No head attached.</div>`}
      </side-panel-section>
    `;
  }

  #renderTemps(live) {
    return html`
      <side-panel-section title="Temperatures">
        <div class="temps">
          <temp-card name="Nozzle 1" .value=${live ? live.nozzle0.current : '—'}
            .target=${heaterTargetLabel(live?.nozzle0)}></temp-card>
          <temp-card name="Nozzle 2" .value=${live ? live.nozzle1.current : '—'}
            .target=${heaterTargetLabel(live?.nozzle1)}></temp-card>
          <temp-card name="Bed" .value=${live ? live.bed.current : '—'}
            .target=${heaterTargetLabel(live?.bed)}></temp-card>
          <temp-card name="Chamber" .value=${live ? live.ambient.current : '—'}
            .target=${live ? (live.ambient.fanOn ? 'fan on' : 'fan off') : null}></temp-card>
        </div>
      </side-panel-section>
    `;
  }

  #renderMaterials(live) {
    const reels = [live?.reel0, live?.reel1].filter((r) => r?.present);
    return html`
      <side-panel-section title="Materials">
        ${reels.length
          ? reels.map((r) => html`
            <reel-card .color=${r.colourHex ? `#${r.colourHex}` : '#888780'}
              .name=${r.name || r.materialName || 'Unknown material'}
              .meta=${r.materialName || ''}></reel-card>
          `)
          : html`<div class="empty-note">No reels loaded.</div>`}
      </side-panel-section>
    `;
  }

  #renderChamber(live) {
    return html`
      <side-panel-section title="Chamber" last>
        <div class="row">
          <span>Door</span>
          <rbx-pill tone=${live ? (live.doorOpen ? 'warn' : 'ok') : 'muted'}>
            ${live ? (live.doorOpen ? 'Open' : 'Closed') : 'No data'}
          </rbx-pill>
        </div>
        <div class="row">
          <span>Chamber fan</span>
          <rbx-pill tone=${live ? (live.ambient.fanOn ? 'info' : 'muted') : 'muted'}>
            ${live ? (live.ambient.fanOn ? 'On' : 'Off') : 'No data'}
          </rbx-pill>
        </div>
      </side-panel-section>
    `;
  }
}

customElements.define('monitor-idle-mode', MonitorIdleMode);
