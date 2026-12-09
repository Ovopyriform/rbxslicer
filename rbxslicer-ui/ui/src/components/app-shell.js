import { LitElement, html, css } from 'lit';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import { STATUS_LABEL } from './printer-card.js';
import './nav-rail.js';
import './empty-mode.js';
import './workspace-mode.js';
import './materials-mode.js';
import './print-heads-mode.js';
import './model-library-mode.js';
import './settings-mode.js';
import './status-bar.js';

/** @type {Record<string, {icon: string, heading: string, description: string}>} */
const MODES = {
  workspace: {
    icon: 'layers',
    heading: 'Workspace',
    description: 'Prepare, preview and monitor prints. Not built yet.', // unused — workspace-mode has its own screen (its main pane still renders this same empty-mode copy directly, for Prepare/Preview/Monitor)
  },
  library: {
    icon: 'grid',
    heading: 'Library',
    description: 'Browse and manage your models. Not built yet.', // unused — model-library-mode has its own screen
  },
  materials: {
    icon: 'reelSpokes',
    heading: 'Materials',
    description: 'Manage reels and filament profiles. Not built yet.', // unused — materials-mode has its own screen
  },
  heads: {
    icon: 'printHead',
    heading: 'Print heads',
    description: 'Browse the print head library. Not built yet.', // unused — print-heads-mode has its own screen
  },
  settings: {
    icon: 'gear',
    heading: 'Settings',
    description: 'Configure printers, network and appearance. Not built yet.',
  },
};

/**
 * Below-the-title-bar app layout: nav rail on the left, the active mode's
 * pane filling the rest, a status bar spanning the bottom. The title bar
 * itself (`window-chrome`) is app-root's responsibility, not this
 * component's — it needs the JBR title-bar insets app-root already owns.
 *
 * `mode` is plain component-local UI state (Rule L-3) — nothing outside
 * app-shell needs to know which nav-rail item is active yet, so a shared
 * reactive controller (Rule L-6) would be premature.
 *
 * `settings` renders `empty-mode` only via its own `settings-mode` fallback pages; `materials`,
 * `library`, and `workspace` each have their own real screen (`materials-mode`/
 * `model-library-mode`/`workspace-mode`, see {@link #_renderMode}) — `workspace-mode` is itself
 * only partially built: its printers panel is real, but its main Prepare/Preview/Monitor pane
 * still renders `empty-mode` directly, a later increment's work.
 */
class AppShell extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    _mode: { state: true },
    /** Page to seed `settings-mode` with on its next mount — see {@link #openSettings}. */
    _settingsInitialPage: { state: true },
    /** True where the notification bell lives in the status bar rather than the title bar (Windows/Linux). */
    bellInStatusBar: { type: Boolean },
  };

  static styles = css`
    :host {
      flex: 1;
      display: grid;
      grid-template-rows: 1fr var(--h-status-bar);
      overflow: hidden;
      min-height: 0;
    }

    .body {
      display: grid;
      grid-template-columns: var(--w-nav-rail) 1fr;
      overflow: hidden;
      min-height: 0;
    }
  `;

  constructor() {
    super();
    this._mode = 'workspace';
    this._settingsInitialPage = null;
    this.bellInStatusBar = false;
  }

  /**
   * Switches to Settings, optionally landing directly on one of its pages — the Help > About
   * native menu path (`app-root.js#_handleMenuAction`) calls this. `updated()` clears
   * `_settingsInitialPage` back to `null` right after it's passed down once, so a later plain
   * nav-rail click into Settings (which doesn't call this) gets `settings-mode`'s own default
   * page instead of re-forcing whatever page was last requested here.
   *
   * @param {string} [page]
   */
  openSettings(page) {
    this._mode = 'settings';
    this._settingsInitialPage = page ?? null;
  }

  /**
   * Pops the native "create" or "open" library dialog directly — the File menu's "New library…"/
   * "Open library…" items (`app-root.js#_handleMenuAction`) call this. The bridge call happens
   * *before* switching to Library mode, deliberately: a cancelled dialog must leave the user
   * wherever they already were, not navigate them away first and then do nothing (Rule B-5 permits
   * a menu-triggered bridge call outside its mode's own component — `app-root.js`'s own
   * help.about/file.quit handlers already call `bridge.*` directly the same way).
   * Only on success (or a real failure, to surface the error) does `_mode` flip to 'library'; the
   * result is then handed to `model-library-mode`'s `applyOpenedLibrary`/`showAddLibraryError`
   * once it's actually mounted — `_mode` flipping doesn't render `<model-library-mode>` until the
   * next update cycle.
   *
   * @param {'create'|'open'} action
   * @param {string} [path] with 'open': the archive to open directly, skipping the dialog (a file
   *   the OS asked the app to open — see `app-root.js#_openFile`)
   */
  async openLibrary(action, path) {
    let state;
    try {
      state = action === 'create' ? await bridge.createLibrary() : await bridge.openLibrary(path);
    } catch (err) {
      if (err.message === 'cancelled') return;
      console.error(`${action}Library failed:`, err);
      const libraryMode = await this.#showLibraryMode();
      libraryMode?.showAddLibraryError(err.message);
      return;
    }
    const libraryMode = await this.#showLibraryMode();
    libraryMode?.applyOpenedLibrary(state, state.libraryId);
  }

  /** Switches to Library mode and returns the mounted `<model-library-mode>` once it's ready. */
  async #showLibraryMode() {
    this._mode = 'library';
    await this.updateComplete;
    const libraryMode = this.renderRoot.querySelector('model-library-mode');
    await libraryMode?.updateComplete;
    return libraryMode;
  }

  /**
   * Pops the native "create" or "open" project dialog directly — the File menu's "New project"/
   * "Open project…" items (`app-root.js#_handleMenuAction`) call this. Same shape as
   * {@link openLibrary}: the bridge call happens *before* switching to Workspace mode, so a
   * cancelled dialog leaves the user wherever they already were. Unlike `openLibrary`, a success
   * carries no state to hand off — `createProject`/`openProject` respond with `{}`, and the
   * refreshed project list reaches `<workspace-mode>` via `PUSH_STATE_UPDATE` (Rule B-6) — so
   * switching `_mode` is the whole job. A failure still switches to Workspace mode, to surface the
   * error in the same panel-error slot the in-mode "Add project" flow uses
   * ({@link showAddProjectError}).
   *
   * @param {'create'|'open'} action
   * @param {string} [path] with 'open': the archive to open directly, skipping the dialog (a file
   *   the OS asked the app to open — see `app-root.js#_openFile`)
   */
  async openProject(action, path) {
    let response;
    try {
      response = action === 'create' ? await bridge.createProject() : await bridge.openProject(path);
    } catch (err) {
      if (err.message === 'cancelled') return;
      console.error(`${action}Project failed:`, err);
      const workspaceMode = await this.#showWorkspaceMode();
      workspaceMode?.showAddProjectError(err.message);
      return;
    }
    const workspaceMode = await this.#showWorkspaceMode();
    if (response?.printerChoice) workspaceMode?.showPrinterChoice(response.printerChoice);
  }

  /** The Printer menu's "Add Printer…": the modal belongs to `<workspace-mode>`, so go there first. */
  async addPrinter() {
    const workspaceMode = await this.#showWorkspaceMode();
    workspaceMode?.openAddPrinter();
  }

  /** Switches to Workspace mode and returns the mounted `<workspace-mode>` once it's ready. */
  async #showWorkspaceMode() {
    this._mode = 'workspace';
    await this.updateComplete;
    const workspaceMode = this.renderRoot.querySelector('workspace-mode');
    await workspaceMode?.updateComplete;
    return workspaceMode;
  }

  updated(changed) {
    if (changed.has('_settingsInitialPage') && this._settingsInitialPage) {
      this._settingsInitialPage = null;
    }
  }

  #onModeChange(e) {
    this._mode = e.detail.id;
  }

  /** A mode asking to hand the user to another one (e.g. Workspace's "Add model → From library"
   *  goes to Library, whose "Add to project" comes back) — `{detail: {mode}}`. */
  /**
   * Switches to {@code mode} (a key of the mode table) without any other effect — for callers outside
   * the shell, e.g. a notification that jumps to the printer it is about.
   *
   * @param {string} mode
   */
  showMode(mode) {
    if (MODES[mode]) this._mode = mode;
  }

  #onNavigate(e) {
    if (MODES[e.detail?.mode]) this._mode = e.detail.mode;
  }

  render() {
    const active = MODES[this._mode] || MODES.workspace;
    const printers = this.appState.state.printers || [];
    const activePrinterId = this.appState.state.activePrinterId;
    const activePrinter = printers.find((p) => p.identity === activePrinterId) || null;

    return html`
      <div class="body" @navigate=${this.#onNavigate}>
        <nav-rail .value=${this._mode} @mode-change=${this.#onModeChange}></nav-rail>
        ${this._renderMode(active)}
      </div>
      <status-bar
        status=${activePrinter ? activePrinter.status : 'offline'}
        printer=${activePrinter ? activePrinter.name : 'No printer'}
        state=${activePrinter ? (STATUS_LABEL[activePrinter.status] || activePrinter.status) : 'Not connected'}
        .items=${[]}
        ?showBell=${this.bellInStatusBar}
        .notifications=${this.appState.state.notifications}
      ></status-bar>
    `;
  }

  _renderMode(active) {
    if (this._mode === 'workspace') return html`<workspace-mode></workspace-mode>`;
    if (this._mode === 'materials') return html`<materials-mode></materials-mode>`;
    if (this._mode === 'heads') return html`<print-heads-mode></print-heads-mode>`;
    if (this._mode === 'library') return html`<model-library-mode></model-library-mode>`;
    if (this._mode === 'settings') {
      return html`<settings-mode .initialPage=${this._settingsInitialPage}></settings-mode>`;
    }
    return html`
      <empty-mode
        icon=${active.icon}
        heading=${active.heading}
        description=${active.description}
      ></empty-mode>
    `;
  }
}

customElements.define('app-shell', AppShell);
