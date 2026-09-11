import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import '../design-system/text-input.js';
import './scanning-banner.js';
import './discovery-row.js';

/** @typedef {import('../bridge/bridge-contract.js').RootSummary} RootSummary */
/** @typedef {import('../bridge/bridge-contract.js').DiscoveredPrinterSummary} DiscoveredPrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrinterModelSummary} PrinterModelSummary */

/**
 * Add Printer modal — the Workspace printers panel's "Add printer" footer button opens this.
 * Loosely ported from `ui_kits/rbxslicer/AddPrinterModal.jsx`, but the flow itself departs from
 * that mock: the real protocol discovers Root *servers* first (`whoareyou`, no PIN), and only a
 * paired Root's printers become visible (`listPrinters`, PIN-authenticated) — see
 * `rbxslicer-printer/CLAUDE.md`'s "Network printers' model/edition/serial are unknown at
 * discovery time" and this repo's plan doc for the full reasoning. So this modal renders **two**
 * discovery sections (Root servers, then Printers) instead of the mock's one flat list, and an
 * unpaired Root's "Pair" action reveals an inline PIN field rather than pairing instantly. A
 * third section, **Virtual printer**, is net-new with no design-source component of its own
 * (same footing as `CMD_OPEN_EXTERNAL_URL` — see `rbxslicer-ui/CLAUDE.md`'s component map): a
 * model dropdown plus a display name, adding an in-process stand-in printer with no hardware or
 * network involved.
 *
 * The seventh independent reimplementation of `components/feedback/Modal.jsx`'s scrim/header/
 * body/footer shape — `add-library-modal.js` is the template (see `rbxslicer-ui/CLAUDE.md`'s
 * `feedback/Modal.jsx` row). Never calls the bridge itself (Rule B-5/L-7): `roots`/
 * `discoveredPrinters`/`printerModels`/`scanning` are properties the parent (`workspace-mode.js`)
 * binds from the shared `AppStateController` state — a Java push re-renders this modal with no
 * fetch of its own — and every action here (`pair-root`/`probe-root`/`add-network-printer`/
 * `add-virtual-printer`) is a composed event the parent turns into the actual bridge call, showing
 * `errorMessage`/`busy` back down so a failed write leaves the dialog open.
 *
 * Lifecycle: the parent is responsible for calling `bridge.startPrinterDiscovery()` when it sets
 * `open` true and `bridge.stopPrinterDiscovery()` on this component's `close` event — the single
 * event every close route here (header button, Escape, backdrop, footer Cancel) already
 * dispatches, so no separate discovery-lifecycle event is needed.
 */
class AddPrinterModal extends LitElement {
  static properties = {
    open: { type: Boolean },
    /** @type {RootSummary[]} */
    roots: { type: Array },
    /** @type {DiscoveredPrinterSummary[]} */
    discoveredPrinters: { type: Array },
    /** @type {PrinterModelSummary[]} */
    printerModels: { type: Array },
    scanning: { type: Boolean },
    busy: { type: Boolean },
    errorMessage: { type: String },
    _manualOpen: { state: true },
    _manualAddress: { state: true },
    _pinPromptFor: { state: true },
    _pinValue: { state: true },
    _virtualModel: { state: true },
    _virtualName: { state: true },
  };

  static styles = css`
    :host {
      display: contents;
    }

    .scrim {
      position: fixed;
      inset: 0;
      background: var(--scrim);
      backdrop-filter: var(--scrim-blur);
      display: flex;
      align-items: center;
      justify-content: center;
      z-index: 1000;
    }

    .dialog {
      background: var(--surface);
      border-radius: var(--r-lg);
      width: 540px;
      max-width: calc(100vw - 40px);
      max-height: 80vh;
      overflow: hidden;
      display: flex;
      flex-direction: column;
      box-shadow: var(--shadow-modal);
      outline: none;
    }

    .header {
      padding: 20px 24px 12px;
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
    }

    .title {
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }

    .subtitle {
      font-size: var(--fs-13);
      color: var(--text-3);
      margin-top: 4px;
    }

    .body {
      padding: 8px 24px 16px;
      overflow-y: auto;
    }

    .section-title {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
      margin: 16px 0 6px;
    }
    .section-title:first-child {
      margin-top: 0;
    }

    .empty-note {
      font-size: var(--fs-12);
      color: var(--text-3);
      padding: 6px 2px 10px;
    }

    .pin-row {
      display: flex;
      align-items: flex-end;
      gap: 8px;
      margin: -2px 0 10px;
      padding: 0 2px;
    }
    .pin-row text-input {
      flex: 1;
    }

    .virtual-note {
      font-size: var(--fs-12);
      color: var(--text-3);
      margin: 0 0 10px;
    }

    .virtual-row {
      display: flex;
      align-items: flex-end;
      gap: 8px;
    }
    .select-field {
      flex: 1;
      display: flex;
      flex-direction: column;
      gap: 5px;
    }
    .select-field .field-label {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps-tight);
      color: var(--text-3);
    }
    .select-field select {
      width: 100%;
      font-size: var(--fs-12);
      padding: 5px 10px;
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      background: var(--surface);
      color: var(--text);
      cursor: pointer;
      font-family: inherit;
      box-sizing: border-box;
      /* matches text-input's .control min-height (34px) so the row aligns */
      min-height: 34px;
    }
    .virtual-row text-input {
      flex: 1;
    }

    .manual-toggle {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      font-size: var(--fs-12);
      color: var(--info-text);
      cursor: pointer;
      margin-top: 12px;
      background: none;
      border: none;
      font-family: inherit;
      padding: 0;
    }

    .manual-fields {
      margin-top: 16px;
      padding-top: 16px;
      border-top: var(--hairline) solid var(--border);
    }
    .manual-address-row {
      display: flex;
      align-items: flex-end;
      gap: 8px;
    }
    .manual-address-row text-input {
      flex: 1;
    }

    .error {
      font-size: var(--fs-12);
      color: var(--danger);
      margin-top: 10px;
    }

    .tip {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 14px;
      padding: 10px 12px;
      background: var(--surface-2);
      border-radius: var(--r-md);
    }
    .tip strong {
      color: var(--text-2);
    }
    .tip .mono {
      font-family: var(--font-mono);
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: space-between;
      align-items: center;
      background: var(--surface-2);
    }

    .footer-right {
      display: flex;
      gap: 8px;
      align-items: center;
    }

    .count {
      font-size: var(--fs-11);
      color: var(--text-3);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    this.open = false;
    this.roots = [];
    this.discoveredPrinters = [];
    this.printerModels = [];
    this.scanning = false;
    this.busy = false;
    this.errorMessage = '';
    this._manualOpen = false;
    this._manualAddress = '';
    this._pinPromptFor = null;
    this._pinValue = '';
    this._virtualModel = '';
    this._virtualName = '';
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Reset transient UI state every time the modal opens, so a previous session never leaks in. */
  willUpdate(changed) {
    if (changed.has('open') && this.open) {
      this._manualOpen = false;
      this._manualAddress = '';
      this._pinPromptFor = null;
      this._pinValue = '';
      this._virtualModel = this.printerModels[0]?.id ?? '';
      this._virtualName = '';
    }
  }

  #onKeydown(e) {
    if (this.open && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  #onRootAction(root) {
    if (root.paired) return; // discovery-row already disables this, but stay honest either way
    this._pinPromptFor = root.serverAddress;
    this._pinValue = '';
  }

  #cancelPinPrompt() {
    this._pinPromptFor = null;
    this._pinValue = '';
  }

  #submitPin(serverAddress) {
    if (!this._pinValue) return;
    this.dispatchEvent(new CustomEvent('pair-root', {
      detail: { serverAddress, pin: this._pinValue },
      bubbles: true,
      composed: true,
    }));
  }

  #onAddPrinter(printer) {
    this.dispatchEvent(new CustomEvent('add-network-printer', {
      detail: { printerId: printer.printerID, serverAddress: printer.serverAddress },
      bubbles: true,
      composed: true,
    }));
  }

  #onVirtualModelChange(e) {
    this._virtualModel = e.target.value;
  }

  #onAddVirtualPrinter() {
    if (!this._virtualModel) return;
    this.dispatchEvent(new CustomEvent('add-virtual-printer', {
      detail: { model: this._virtualModel, displayName: this._virtualName },
      bubbles: true,
      composed: true,
    }));
  }

  #onFindManual() {
    const address = this._manualAddress.trim();
    if (!address) return;
    this.dispatchEvent(new CustomEvent('probe-root', {
      detail: { address },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.open) return html``;

    const pairedCount = this.roots.filter((r) => r.paired).length;
    const addedCount = this.discoveredPrinters.filter((p) => p.added).length;

    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label="Add a printer">
          <div class="header">
            <div>
              <h2 class="title">Add a printer</h2>
              <div class="subtitle">rbxslicer is searching your network for Robox printers.</div>
            </div>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>

          <div class="body">
            ${this.scanning ? html`
              <scanning-banner>
                Scanning local network · ${this.roots.length}
                Root server${this.roots.length === 1 ? '' : 's'} found · still searching
              </scanning-banner>
            ` : ''}

            <div class="section-title">Root servers</div>
            ${this.roots.length === 0 ? html`
              <div class="empty-note">No Root servers found yet.</div>
            ` : this.roots.map((root) => html`
              <discovery-row
                .name=${root.name || root.serverAddress}
                .meta=${`${root.serverAddress} · ${root.serverVersion} · ${root.printerCount} printer${root.printerCount === 1 ? '' : 's'}`}
                action-label="Pair"
                ?added=${root.paired}
                @action=${() => this.#onRootAction(root)}
              ></discovery-row>
              ${this._pinPromptFor === root.serverAddress ? html`
                <div class="pin-row">
                  <text-input
                    label="PIN"
                    placeholder="4-digit PIN"
                    .value=${this._pinValue}
                    @input-change=${(e) => { this._pinValue = e.detail.value; }}
                  ></text-input>
                  <rbx-button variant="primary" ?disabled=${this.busy || !this._pinValue}
                    @click=${() => this.#submitPin(root.serverAddress)}>Connect</rbx-button>
                  <rbx-button variant="outlined" @click=${() => this.#cancelPinPrompt()}>Cancel</rbx-button>
                </div>
              ` : ''}
            `)}

            <div class="section-title">Printers</div>
            ${this.discoveredPrinters.length === 0 ? html`
              <div class="empty-note">
                ${pairedCount === 0
                  ? 'Pair a Root server above to see its printers.'
                  : 'No printers found on your paired Root servers yet.'}
              </div>
            ` : this.discoveredPrinters.map((printer) => html`
              <discovery-row
                .name=${printer.friendlyName || printer.serverAddress}
                .meta=${`on ${printer.friendlyName || printer.serverAddress} · ${printer.serverAddress}`}
                action-label="Add"
                ?added=${printer.added}
                @action=${() => this.#onAddPrinter(printer)}
              ></discovery-row>
            `)}

            <div class="section-title">Virtual printer</div>
            <div class="virtual-note">
              An in-process stand-in printer, no hardware or network required — useful for trying
              out the app.
            </div>
            <div class="virtual-row">
              <div class="select-field">
                <span class="field-label">Model</span>
                <select @change=${this.#onVirtualModelChange}>
                  ${this.printerModels.map((model) => html`
                    <option value=${model.id} ?selected=${model.id === this._virtualModel}>${model.name}</option>
                  `)}
                </select>
              </div>
              <text-input
                label="Display name"
                placeholder="Virtual Printer"
                .value=${this._virtualName}
                @input-change=${(e) => { this._virtualName = e.detail.value; }}
              ></text-input>
              <rbx-button variant="outlined" ?disabled=${this.busy || !this._virtualModel}
                @click=${() => this.#onAddVirtualPrinter()}>Add</rbx-button>
            </div>

            <button type="button" class="manual-toggle" @click=${() => { this._manualOpen = !this._manualOpen; }}>
              <rbx-icon name="plus" size="11"></rbx-icon> Add manually by IP or serial number
            </button>

            ${this._manualOpen ? html`
              <div class="manual-fields">
                <div class="manual-address-row">
                  <text-input
                    label="Printer IP or hostname"
                    placeholder="192.168.1.x or robox.local"
                    .value=${this._manualAddress}
                    @input-change=${(e) => { this._manualAddress = e.detail.value; }}
                  ></text-input>
                  <rbx-button variant="outlined" ?disabled=${this.busy || !this._manualAddress.trim()}
                    @click=${() => this.#onFindManual()}>Find</rbx-button>
                </div>
                <text-input label="Serial number (optional)" placeholder="RBX-XXXXXX" disabled></text-input>
                <text-input label="Display name" placeholder="e.g. Workshop or Front Office" disabled></text-input>
              </div>
            ` : ''}

            ${this.errorMessage ? html`<div class="error">${this.errorMessage}</div>` : ''}

            <div class="tip">
              <strong>Tip · </strong>
              Your printer must be attached to a Robox Root print server on the same network. Pair
              the Root with its PIN above to see the printers it hosts.
            </div>
          </div>

          <div class="footer">
            <rbx-button variant="outlined" @click=${this.#close}>Cancel</rbx-button>
            <div class="footer-right">
              <span class="count">Found ${this.discoveredPrinters.length} printer${this.discoveredPrinters.length === 1 ? '' : 's'}</span>
              <rbx-button variant="primary" ?disabled=${addedCount === 0} @click=${this.#close}>Connect</rbx-button>
            </div>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('add-printer-modal', AddPrinterModal);
