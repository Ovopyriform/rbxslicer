import { LitElement, html, css } from 'lit';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import '../design-system/rbx-icon.js';
import '../design-system/rbx-button.js';
import '../design-system/icon-button.js';
import '../design-system/status-dot.js';
import './printer-card.js';
import './add-printer-modal.js';
import './empty-mode.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */

/**
 * The Workspace mode: a printers panel sidebar (this increment's real content) plus a main area
 * that still renders `<empty-mode>` for Prepare/Preview/Monitor — those screens aren't built yet.
 * Ported from `ui_kits/rbxslicer/App.jsx`'s Workspace branch + `PrintersSidebar.jsx`, with the
 * nested per-printer `ProjectList` dropped (no project bridge exists yet — see
 * `rbxslicer-ui/CLAUDE.md`'s component map) and the per-printer Monitor header action rendered
 * permanently disabled for the same reason (no Monitor screen to open), matching
 * `model-detail-dialog.js`'s "Add to project" precedent.
 *
 * `printers` is read from the shared `AppStateController` (Rule B-6), not fetched — it's
 * hydrated once via `CMD_GET_APP_STATE` at handshake (see `app-root.js`) and kept current by
 * Java's `PUSH_STATE_UPDATE` pushes, with no bridge call of this component's own for reads.
 * Writes (pairing a Root, adding a printer) still go straight to the bridge; their responses are
 * authoritative for the Add Printer modal's own immediate state, and the push that follows keeps
 * everything else (the printers panel included) in sync.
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
    .rail-item .dot {
      position: absolute;
      top: 3px;
      right: 3px;
    }
    .rail-footer {
      margin-top: auto;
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

  render() {
    /** @type {PrinterSummary[]} */
    const printers = this.appState.state.printers || [];
    const discovery = this.appState.state.discovery || { scanning: false, roots: [], discoveredPrinters: [] };

    return html`
      ${this._collapsed ? this.#renderRail(printers) : this.#renderSidebar(printers)}
      <empty-mode
        icon="layers"
        heading="Workspace"
        description="Prepare, preview and monitor prints. Not built yet."
      ></empty-mode>

      <add-printer-modal
        ?open=${this._addPrinterOpen}
        .roots=${discovery.roots}
        .discoveredPrinters=${discovery.discoveredPrinters}
        ?scanning=${discovery.scanning}
        ?busy=${this._addPrinterBusy}
        .errorMessage=${this._addPrinterError}
        @close=${this.#closeAddPrinter}
        @pair-root=${this.#onPairRoot}
        @probe-root=${this.#onProbeRoot}
        @add-network-printer=${this.#onAddNetworkPrinter}
      ></add-printer-modal>
    `;
  }

  #renderSidebar(printers) {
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
              >
                <icon-button slot="header-action" variant="sidebar" icon="activity"
                  label="Monitor — not built yet" disabled></icon-button>
              </printer-card>
            `)}
        </div>
        <div class="sidebar-footer">
          <rbx-button variant="outlined" @click=${this.#openAddPrinter}>
            <rbx-icon name="plus" size="12"></rbx-icon> Add printer
          </rbx-button>
        </div>
      </div>
    `;
  }

  #renderRail(printers) {
    return html`
      <div class="rail">
        <icon-button variant="sidebar" icon="chevronRight" label="Show printers"
          @click=${this.#toggleCollapsed}></icon-button>
        <div class="rail-divider"></div>
        ${printers.map((p) => html`
          <button type="button" class="rail-item" title=${`${p.name} · ${p.statusLabel}`}>
            ${p.name.replace(/^RBX-/, '')}
            <span class="dot"><status-dot .status=${p.status} size="4"></status-dot></span>
          </button>
        `)}
        <div class="rail-footer">
          <icon-button variant="sidebar" icon="plus" label="Add printer" @click=${this.#openAddPrinter}></icon-button>
        </div>
      </div>
    `;
  }
}

customElements.define('workspace-mode', WorkspaceMode);
