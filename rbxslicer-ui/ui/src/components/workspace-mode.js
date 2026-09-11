import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import '../design-system/rbx-icon.js';
import '../design-system/rbx-button.js';
import '../design-system/icon-button.js';
import '../design-system/status-dot.js';
import './printer-card.js';
import './project-list.js';
import './add-printer-modal.js';
import './empty-mode.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').ProjectSummary} ProjectSummary */

/**
 * The Workspace mode: a printers panel sidebar (this increment's real content) plus a main area
 * that still renders `<empty-mode>` for Prepare/Preview/Monitor — those screens aren't built yet.
 * Ported from `ui_kits/rbxslicer/App.jsx`'s Workspace branch + `PrintersSidebar.jsx`. The
 * per-printer Monitor header action still renders permanently disabled — no Monitor screen exists
 * to open — matching `model-detail-dialog.js`'s "Add to project" precedent; a second header
 * action, eject, is real (see `#removePrinter`). Selecting a card (`printer-card`'s `card-click`)
 * calls `selectPrinter`; the active card alone renders its `<project-list>` (Rule L-9's own
 * "restore the design's `children`" — see `printer-card.js`).
 *
 * `printers`/`activePrinterId`/`projects` are read from the shared `AppStateController` (Rule
 * B-6), not fetched — hydrated once via `CMD_GET_APP_STATE` at handshake (see `app-root.js`) and
 * kept current by Java's `PUSH_STATE_UPDATE` pushes, with no bridge call of this component's own
 * for reads. Writes (pairing a Root, adding/selecting/ejecting a printer, closing a project) still
 * go straight to the bridge; their responses are authoritative for the Add Printer modal's own
 * immediate state, and the push that follows keeps everything else (the printers panel included)
 * in sync.
 */
class WorkspaceMode extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    _collapsed: { state: true },
    _addPrinterOpen: { state: true },
    _addPrinterBusy: { state: true },
    _addPrinterError: { state: true },
  };

  static styles = css`
    :host {
      flex: 1;
      display: grid;
      /* --workspace-sidebar-width is set from _collapsed in willUpdate() (Rule L-5's sanctioned
         custom-property exception — same pattern as app-root.js's --titlebar-height). */
      grid-template-columns: var(--workspace-sidebar-width, var(--w-sidebar-printers)) 1fr;
      overflow: hidden;
      min-height: 0;
    }

    .sidebar {
      border-right: var(--hairline) solid var(--border);
      background: var(--surface);
      display: flex;
      flex-direction: column;
      min-height: 0;
      overflow: hidden;
    }

    .sidebar-header {
      height: var(--h-tabs-bar);
      flex-shrink: 0;
      padding: 0 16px;
      display: flex;
      justify-content: space-between;
      align-items: center;
    }

    .sidebar-title {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
      margin: 0;
    }

    .sidebar-scroll {
      flex: 1;
      min-height: 0;
      overflow-y: auto;
    }

    .empty-printers {
      padding: 12px 16px;
      font-size: var(--fs-12);
      color: var(--text-3);
    }

    .sidebar-footer {
      flex-shrink: 0;
      margin-top: auto;
      padding: 8px;
      border-top: var(--hairline) solid var(--border);
    }
    .sidebar-footer rbx-button {
      width: 100%;
      justify-content: center;
    }

    /* Collapsed rail */
    .rail {
      border-right: var(--hairline) solid var(--border);
      background: var(--surface);
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 4px;
      padding: 10px 0;
    }
    .rail-divider {
      width: 20px;
      height: 1px;
      background: var(--border);
      margin: 6px 0;
    }
    .rail-item {
      width: 30px;
      height: 30px;
      border-radius: var(--r-sm);
      border: none;
      cursor: pointer;
      display: grid;
      place-items: center;
      font-family: inherit;
      font-size: var(--fs-10);
      font-weight: var(--fw-semibold);
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
      background: transparent;
      position: relative;
    }
    .rail-item.active {
      color: var(--text);
      background: var(--surface-3);
    }
    .rail-item .dot {
      position: absolute;
      top: 3px;
      right: 3px;
    }
    .rail-footer {
      margin-top: auto;
    }

    .card-actions {
      display: flex;
      align-items: center;
      gap: 2px;
    }
  `;

  constructor() {
    super();
    this._collapsed = false;
    this._addPrinterOpen = false;
    this._addPrinterBusy = false;
    this._addPrinterError = '';
  }

  willUpdate(changed) {
    if (changed.has('_collapsed')) {
      this.style.setProperty('--workspace-sidebar-width', this._collapsed ? '46px' : 'var(--w-sidebar-printers)');
    }
  }

  #toggleCollapsed() {
    this._collapsed = !this._collapsed;
  }

  async #openAddPrinter() {
    this._addPrinterOpen = true;
    this._addPrinterError = '';
    try {
      await bridge.startPrinterDiscovery();
    } catch (err) {
      // In dev mode (Vite server, no live Java) there's nothing to start — let the modal render
      // its empty state rather than a hard error, matching the read-side dev-mode convention.
      if (window.location.hostname !== 'localhost') {
        console.error('startPrinterDiscovery failed:', err);
        this._addPrinterError = err.message;
      }
    }
  }

  #closeAddPrinter() {
    this._addPrinterOpen = false;
    bridge.stopPrinterDiscovery().catch((err) => {
      // Best-effort — the modal is already closed either way; nothing left to show an error in.
      console.error('stopPrinterDiscovery failed:', err);
    });
  }

  async #onPairRoot(e) {
    const { serverAddress, pin } = e.detail;
    this._addPrinterBusy = true;
    this._addPrinterError = '';
    try {
      await bridge.pairRoot(serverAddress, pin);
    } catch (err) {
      this._addPrinterError = err.message;
    } finally {
      this._addPrinterBusy = false;
    }
  }

  async #onProbeRoot(e) {
    const { address } = e.detail;
    this._addPrinterBusy = true;
    this._addPrinterError = '';
    try {
      await bridge.probeRoot(address);
    } catch (err) {
      this._addPrinterError = err.message;
    } finally {
      this._addPrinterBusy = false;
    }
  }

  async #onAddNetworkPrinter(e) {
    const { printerId, serverAddress } = e.detail;
    this._addPrinterBusy = true;
    this._addPrinterError = '';
    try {
      await bridge.addNetworkPrinter(printerId, serverAddress);
    } catch (err) {
      this._addPrinterError = err.message;
    } finally {
      this._addPrinterBusy = false;
    }
  }

  async #onAddVirtualPrinter(e) {
    const { model, displayName } = e.detail;
    this._addPrinterBusy = true;
    this._addPrinterError = '';
    try {
      await bridge.addVirtualPrinter(model, displayName);
    } catch (err) {
      this._addPrinterError = err.message;
    } finally {
      this._addPrinterBusy = false;
    }
  }

  /** Selects a card. The push that follows is what actually updates `active` everywhere — this
   *  call's own response is just confirmation (Rule B-6, same convention as every other printer
   *  write in this component). */
  #selectPrinter(identity) {
    bridge.selectPrinter(identity).catch((err) => {
      console.error('selectPrinter failed:', err);
    });
  }

  /** Ejects a card. `e.stopPropagation()` keeps the click from also selecting the card it's
   *  removing. No confirm — non-destructive, same convention as `model-library-mode.js`'s
   *  `#ejectLibrary`. */
  #removePrinter(identity, e) {
    e.stopPropagation();
    bridge.removePrinter(identity).catch((err) => {
      console.error('removePrinter failed:', err);
    });
  }

  /** Closes a project on the active printer's list. No confirm — non-destructive, same convention
   *  as `#removePrinter`/`model-library-mode.js`'s `#ejectLibrary`. */
  #onProjectClose(e) {
    bridge.closeProject(e.detail.path).catch((err) => {
      console.error('closeProject failed:', err);
    });
  }

  render() {
    /** @type {PrinterSummary[]} */
    const printers = this.appState.state.printers || [];
    const activePrinterId = this.appState.state.activePrinterId;
    /** @type {ProjectSummary[]} */
    const projects = this.appState.state.projects || [];
    const discovery = this.appState.state.discovery || { scanning: false, roots: [], discoveredPrinters: [] };

    return html`
      ${this._collapsed
        ? this.#renderRail(printers, activePrinterId)
        : this.#renderSidebar(printers, activePrinterId, projects)}
      <empty-mode
        icon="layers"
        heading="Workspace"
        description="Prepare, preview and monitor prints. Not built yet."
      ></empty-mode>

      <add-printer-modal
        ?open=${this._addPrinterOpen}
        .roots=${discovery.roots}
        .discoveredPrinters=${discovery.discoveredPrinters}
        .printerModels=${this.appState.state.printerModels || []}
        ?scanning=${discovery.scanning}
        ?busy=${this._addPrinterBusy}
        .errorMessage=${this._addPrinterError}
        @close=${this.#closeAddPrinter}
        @pair-root=${this.#onPairRoot}
        @probe-root=${this.#onProbeRoot}
        @add-network-printer=${this.#onAddNetworkPrinter}
        @add-virtual-printer=${this.#onAddVirtualPrinter}
      ></add-printer-modal>
    `;
  }

  #renderSidebar(printers, activePrinterId, projects) {
    return html`
      <div class="sidebar">
        <div class="sidebar-header">
          <h3 class="sidebar-title">Printers</h3>
          <icon-button variant="sidebar" icon="chevronLeft" label="Collapse printers panel"
            @click=${this.#toggleCollapsed}></icon-button>
        </div>
        <div class="sidebar-scroll">
          ${printers.length === 0
            ? html`<div class="empty-printers">No printers yet.</div>`
            : printers.map((p) => html`
              <printer-card
                .name=${p.name}
                .status=${p.status}
                .statusLabel=${p.statusLabel}
                .meta=${p.meta}
                ?active=${p.identity === activePrinterId}
                @card-click=${() => this.#selectPrinter(p.identity)}
              >
                <div slot="header-action" class="card-actions">
                  <icon-button variant="sidebar" icon="activity"
                    label="Monitor — not built yet" disabled></icon-button>
                  <icon-button variant="sidebar" icon="eject"
                    label=${p.removable ? `Remove ${p.name}` : `Unplug ${p.name} to remove it`}
                    ?disabled=${!p.removable}
                    @click=${(e) => this.#removePrinter(p.identity, e)}></icon-button>
                </div>
                ${p.identity === activePrinterId
                  ? html`<project-list .projects=${projects} @project-close=${this.#onProjectClose}></project-list>`
                  : ''}
              </printer-card>
            `)}
        </div>
        <div class="sidebar-footer">
          <rbx-button variant="outlined" disabled
            title="Not built yet — there's no Prepare screen to open a project into">
            <rbx-icon name="plus" size="12"></rbx-icon> Add project
          </rbx-button>
          <rbx-button variant="outlined" @click=${this.#openAddPrinter}>
            <rbx-icon name="plus" size="12"></rbx-icon> Add printer
          </rbx-button>
        </div>
      </div>
    `;
  }

  #renderRail(printers, activePrinterId) {
    return html`
      <div class="rail">
        <icon-button variant="sidebar" icon="chevronRight" label="Show printers"
          @click=${this.#toggleCollapsed}></icon-button>
        <div class="rail-divider"></div>
        ${printers.map((p) => html`
          <button type="button" class=${classMap({ 'rail-item': true, active: p.identity === activePrinterId })}
            title=${`${p.name} · ${p.statusLabel}`} @click=${() => this.#selectPrinter(p.identity)}>
            ${p.name.replace(/^RBX-/, '')}
            <span class="dot"><status-dot .status=${p.status} size="4"></status-dot></span>
          </button>
        `)}
        <div class="rail-footer">
          <icon-button variant="sidebar" icon="folder"
            label="Add project — not built yet, there's no Prepare screen to open one into"
            disabled></icon-button>
          <icon-button variant="sidebar" icon="plus" label="Add printer" @click=${this.#openAddPrinter}></icon-button>
        </div>
      </div>
    `;
  }
}

customElements.define('workspace-mode', WorkspaceMode);
