import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import { bridge } from '../bridge/java-bridge.js';
import '../design-system/rbx-icon.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-toggle.js';
import '../design-system/rbx-slider.js';
import '../design-system/segmented-control.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';
import '../design-system/settings-section.js';
import '../design-system/settings-row.js';

/** @typedef {import('../bridge/bridge-contract.js').LibraryPreference} LibraryPreference */
/** @typedef {import('../bridge/bridge-contract.js').ArrangePreferences} ArrangePreferences */

/** Rotation choices for Arrange, in the order the segmented control shows them. */
const ARRANGE_ROTATIONS = [
  { value: 'none', label: 'None' },
  { value: 'quarter', label: '90°' },
  { value: 'fine', label: '15° steps' },
];

/** Where Arrange puts the packed cluster on the bed. */
const ARRANGE_ANCHORS = [
  { value: 'centre', label: 'Centre' },
  { value: 'frontLeft', label: 'Front left' },
  { value: 'frontRight', label: 'Front right' },
  { value: 'backLeft', label: 'Back left' },
  { value: 'backRight', label: 'Back right' },
];

/** The stored defaults, shown when there is no live Java backend (Vite dev server). */
const ARRANGE_DEFAULTS = { spacingMm: 2.5, rotation: 'quarter', anchor: 'centre', regroupUserGroups: false };

/** Placeholder app metadata for the Information page's About card — see `pom.xml`; not backed by
 *  a real build-info source yet, so this is presentational, not wired to a live version check. */
const APP_VERSION = '1.0-SNAPSHOT';

/**
 * Major runtime dependencies, for the Information page's Libraries card — an open-source
 * attribution list, not the full dependency tree. Just a name plus where to find it: `website`
 * is the project's own site (omitted when it has none distinct from its source repo — the name
 * then renders as plain text instead of a link), `repo` is always shown.
 */
const RUNTIME_LIBRARIES = [
  { name: 'JetBrains Runtime (JBR)', repo: 'https://github.com/JetBrains/JetBrainsRuntime' },
  { name: 'JBR API', repo: 'https://github.com/JetBrains/JetBrainsRuntimeApi' },
  { name: 'Jackson Databind', repo: 'https://github.com/FasterXML/jackson-databind' },
  {
    name: 'Apache Commons Lang',
    website: 'https://commons.apache.org/proper/commons-lang/',
    repo: 'https://github.com/apache/commons-lang',
  },
  {
    name: 'jSerialComm',
    website: 'https://fazecast.github.io/jSerialComm/',
    repo: 'https://github.com/Fazecast/jSerialComm',
  },
  { name: 'JavaDoesUSB', repo: 'https://github.com/manuelbl/JavaDoesUSB' },
  {
    name: 'Protocol Buffers',
    website: 'https://protobuf.dev',
    repo: 'https://github.com/protocolbuffers/protobuf',
  },
  {
    name: 'Avaje Inject',
    website: 'https://avaje.io/inject/',
    repo: 'https://github.com/avaje/avaje-inject',
  },
  {
    name: 'Log4j 2',
    website: 'https://logging.apache.org/log4j/2.x/',
    repo: 'https://github.com/apache/logging-log4j2',
  },
  { name: 'Lit', website: 'https://lit.dev', repo: 'https://github.com/lit/lit' },
  { name: 'three.js', website: 'https://threejs.org', repo: 'https://github.com/mrdoob/three.js' },
];

const PAGES = [
  { id: 'libraries', label: 'Model Libraries', icon: 'folder' },
  { id: 'printing', label: 'Printing', icon: 'printer' },
  { id: 'information', label: 'Information', icon: 'infoCircle' },
];

/**
 * The Settings mode: a three-item sidebar (Model Libraries, Printing, Information) over a card-style main pane,
 * styled after `ui_kits/rbxslicer/Settings.jsx` (`SettingsSection`/`SettingsRow` cards) — but
 * scoped to only the pages this increment actually backs with real data, unlike the design's
 * much larger multi-page mockup (Printers/Account/Materials/Profiles/Network/... aren't built
 * here).
 *
 * `initialPage` is read once on connect so the Help > About native menu path
 * (`app-root.js#_handleMenuAction` → `app-shell.js#openSettings`) can land directly on the
 * Information page; later plain nav-rail clicks into Settings re-mount this element with
 * `initialPage` unset and get the default (Model Libraries).
 */
class SettingsMode extends LitElement {
  static properties = {
    initialPage: { type: String },
    _page: { state: true },
    /** @type {LibraryPreference[]} */
    _libraries: { state: true },
    _status: { state: true }, // 'loading' | 'ok' | 'error'
    _errorMessage: { state: true },
    /** @type {?boolean} null until loaded */
    _enforceHardened: { state: true },
    _safetyFeatures: { state: true },
    _printingError: { state: true },
    /** @type {?ArrangePreferences} null until loaded */
    _arrange: { state: true },
    /** @type {?number} the spacing slider's value while it is being dragged (written on release) */
    _spacingDraft: { state: true },
    _arrangeError: { state: true },
    _pendingId: { state: true },
    _writeError: { state: true },
  };

  static styles = css`
    :host {
      flex: 1;
      display: grid;
      grid-template-columns: var(--w-sidebar) 1fr;
      overflow: hidden;
      min-height: 0;
      background: var(--surface);
    }

    .sidebar {
      border-right: var(--hairline) solid var(--border);
      background: var(--surface);
      padding: var(--sp-4);
      overflow-y: auto;
    }

    .item {
      display: flex;
      align-items: center;
      gap: var(--sp-4);
      padding: var(--sp-3) var(--sp-5);
      font-size: var(--fs-12);
      border-radius: var(--r-sm);
      cursor: pointer;
      user-select: none;
      color: var(--text-2);
    }
    .item:hover {
      background: var(--surface-2);
      color: var(--text);
    }
    .item.active {
      background: var(--surface-2);
      color: var(--text);
      font-weight: var(--fw-medium);
    }
    .item rbx-icon {
      color: var(--text-3);
      flex-shrink: 0;
    }
    .item.active rbx-icon {
      color: var(--text);
    }

    .main {
      overflow-y: auto;
      padding: var(--sp-9);
    }

    .main h2 {
      margin: 0 0 var(--sp-2);
      font-size: var(--fs-22);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .main .sub {
      margin: 0 0 var(--sp-7);
      font-size: var(--fs-13);
      color: var(--text-3);
    }

    .state {
      padding: var(--sp-9);
      font-size: var(--fs-12);
      color: var(--text-3);
    }
    .state.error {
      color: var(--danger);
    }

    .mono {
      font-family: var(--font-mono);
      font-size: var(--fs-12);
      color: var(--text-2);
    }

    .note {
      font-size: var(--fs-11);
      color: var(--text-3);
    }

    .control {
      max-width: 360px;
    }

    select {
      ${nativeSelectBase}
      padding: 5px 10px;
    }

    .about-footer {
      margin-top: var(--sp-6);
      padding-top: var(--sp-6);
      border-top: var(--hairline) solid var(--border);
      font-size: var(--fs-11);
      color: var(--text-3);
      line-height: var(--lh-help);
    }

    .link {
      font-size: var(--fs-12);
      color: var(--text-2);
      text-decoration: none;
      cursor: pointer;
    }
    .link:hover {
      color: var(--text);
      text-decoration: underline;
    }
  `;

  constructor() {
    super();
    this.initialPage = null;
    this._page = 'libraries';
    this._libraries = /** @type {LibraryPreference[]} */ ([]);
    this._status = 'loading';
    this._errorMessage = '';
    this._pendingId = null;
    this._writeError = '';
    this._enforceHardened = null;
    this._safetyFeatures = null;
    this._printingError = '';
    this._arrange = null;
    this._spacingDraft = null;
    this._arrangeError = '';
  }

  connectedCallback() {
    super.connectedCallback();
    if (this.initialPage) this._page = this.initialPage;
    this._load();
    this._loadPrinting();
    this._loadArrange();
  }

  async _load() {
    this._status = 'loading';
    try {
      this._libraries = await bridge.getLibraryPreferences();
      this._status = 'ok';
    } catch (err) {
      console.error('getLibraryPreferences failed:', err);
      // Dev mode (Vite server, no live Java) — degrade gracefully, matching materials-mode.js.
      if (window.location.hostname === 'localhost') {
        console.info('Running without live Java backend — library list will be empty');
        this._libraries = [];
        this._status = 'ok';
        return;
      }
      this._errorMessage = err.message;
      this._status = 'error';
    }
  }

  async _loadPrinting() {
    try {
      const prefs = await bridge.getPrintingPreferences();
      this._enforceHardened = prefs.enforceHardenedHeadForFilled;
      this._safetyFeatures = prefs.safetyFeaturesEnabled;
    } catch (err) {
      console.error('getPrintingPreferences failed:', err);
      // Dev mode (Vite server, no live Java) — show the default rather than an error.
      if (window.location.hostname === 'localhost') {
        this._enforceHardened = true;
        this._safetyFeatures = true;
      } else this._printingError = err.message;
    }
  }

  async _loadArrange() {
    try {
      this._arrange = await bridge.getArrangePreferences();
    } catch (err) {
      console.error('getArrangePreferences failed:', err);
      // Dev mode (Vite server, no live Java) — show the defaults rather than an error.
      if (window.location.hostname === 'localhost') this._arrange = { ...ARRANGE_DEFAULTS };
      else this._arrangeError = err.message;
    }
  }

  /** Writes arrange preferences (all or nothing). Nothing flips locally: the controls show only
   *  what comes back, so a refusal leaves them where they were and shows under the section title. */
  async #setArrange(changes) {
    this._arrangeError = '';
    try {
      this._arrange = await bridge.setArrangePreference(changes);
    } catch (err) {
      console.error('setArrangePreference failed:', err);
      this._arrangeError = err.message;
    } finally {
      this._spacingDraft = null;
    }
  }

  /** @param {boolean} enforce */
  async #onEnforceHardened(enforce) {
    this._printingError = '';
    try {
      this._enforceHardened = (await bridge.setEnforceHardenedHeadForFilled(enforce)).enforceHardenedHeadForFilled;
    } catch (err) {
      console.error('setPrintingPreference failed:', err);
      this._printingError = err.message;
    }
  }

  /** @param {boolean} enabled */
  async #onSafetyFeatures(enabled) {
    this._printingError = '';
    try {
      this._safetyFeatures = (await bridge.setSafetyFeaturesEnabled(enabled)).safetyFeaturesEnabled;
    } catch (err) {
      console.error('setPrintingPreference failed:', err);
      this._printingError = err.message;
    }
  }

  /**
   * @param {string} id
   * @param {boolean} enabled
   */
  async #onToggle(id, enabled) {
    this._pendingId = id;
    this._writeError = '';
    try {
      this._libraries = await bridge.setLibraryPreference(id, enabled);
    } catch (err) {
      console.error('setLibraryPreference failed:', err);
      this._writeError = err.message;
    } finally {
      this._pendingId = null;
    }
  }

  #selectPage(id) {
    this._page = id;
  }

  /**
   * Opens a library's website/license/repository link in the platform default browser rather
   * than navigating the embedded JCEF browser (which has no general external-navigation support).
   *
   * @param {Event} e
   * @param {string} url
   */
  #openLink(e, url) {
    e.preventDefault();
    bridge.openExternalUrl(url).catch((err) => console.error('openExternalUrl failed:', err));
  }

  render() {
    return html`
      <div class="sidebar">
        ${PAGES.map((p) => html`
          <div
            class=${classMap({ item: true, active: p.id === this._page })}
            role="button"
            tabindex="0"
            @click=${() => this.#selectPage(p.id)}
            @keydown=${(e) => (e.key === 'Enter' || e.key === ' ') && this.#selectPage(p.id)}
          >
            <rbx-icon name=${p.icon} size="14"></rbx-icon>
            <span>${p.label}</span>
          </div>
        `)}
      </div>
      <div class="main">${this.#renderPage()}</div>
    `;
  }

  #renderPage() {
    switch (this._page) {
      case 'information': return this.#renderInformation();
      case 'printing': return this.#renderPrinting();
      default: return this.#renderLibraries();
    }
  }

  #renderPrinting() {
    return html`
      <h2>Printing</h2>
      <p class="sub">How rbxslicer checks what you load on a printer.</p>

      ${this._printingError ? html`<div class="state error">${this._printingError}</div>` : ''}

      <settings-section>
        <settings-row first label="Require a hardened head for filled materials">
          <rbx-toggle
            ?checked=${this._enforceHardened !== false}
            ?disabled=${this._enforceHardened === null}
            label="Require a hardened head for filled materials"
            @toggle-change=${(e) => this.#onEnforceHardened(e.detail.checked)}
          ></rbx-toggle>
          <span class="note">
            Carbon- and glass-filled filaments wear a standard nozzle. When on, they can't be chosen
            for a virtual printer unless its head is hardened.
          </span>
        </settings-row>
        <settings-row label="Safety features enabled">
          <rbx-toggle
            ?checked=${this._safetyFeatures !== false}
            ?disabled=${this._safetyFeatures === null}
            label="Safety features enabled"
            @toggle-change=${(e) => this.#onSafetyFeatures(e.detail.checked)}
          ></rbx-toggle>
          <span class="note">
            Applies to maintenance commands such as Remove head, which open the door. When off they use
            the unsafe variant and unlock it without the usual safety check. It does not change what
            slicing produces.
          </span>
        </settings-row>
      </settings-section>

      ${this.#renderArrange()}
    `;
  }

  /** Prepare's Arrange options. Hidden until the preferences have loaded (there is nothing true to show before). */
  #renderArrange() {
    if (this._arrangeError && !this._arrange) return html`<div class="state error">${this._arrangeError}</div>`;
    const a = this._arrange;
    if (!a) return '';
    const spacing = this._spacingDraft ?? a.spacingMm;
    return html`
      ${this._arrangeError ? html`<div class="state error">${this._arrangeError}</div>` : ''}
      <settings-section title="Arrange">
        <settings-row first label="Spacing between models">
          <div class="control">
            <rbx-slider label="Gap" min="0" max="20" step="0.5" .value=${spacing}
              display=${`${spacing} mm`} .marks=${['0 mm', '20 mm']}
              @slider-change=${(e) => { this._spacingDraft = e.detail.value; }}
              @slider-commit=${(e) => this.#setArrange({ spacingMm: e.detail.value })}></rbx-slider>
          </div>
          <span class="note">The least room Arrange leaves between any two models. It can end up a little more.</span>
        </settings-row>
        <settings-row label="Turning models">
          <div class="control">
            <rbx-segmented-control .options=${ARRANGE_ROTATIONS} .value=${a.rotation}
              @sc-change=${(e) => this.#setArrange({ rotation: e.detail.value })}></rbx-segmented-control>
          </div>
          <span class="note">
            Whether Arrange may turn models flat on the bed to fit more in. 90° tries each model as it is
            and turned a quarter; 15° steps tries every 15 degrees, which packs tighter but takes longer.
          </span>
        </settings-row>
        <settings-row label="Placement">
          <div class="control">
            <select aria-label="Placement" @change=${(e) => this.#setArrange({ anchor: e.target.value })}>
              ${ARRANGE_ANCHORS.map((o) => html`<option value=${o.value} ?selected=${o.value === a.anchor}>${o.label}</option>`)}
            </select>
          </div>
          <span class="note">Where the arranged models sit on the bed.</span>
        </settings-row>
        <settings-row label="Pack grouped models separately">
          <rbx-toggle
            ?checked=${a.regroupUserGroups}
            label="Pack grouped models separately"
            @toggle-change=${(e) => this.#setArrange({ regroupUserGroups: e.detail.checked })}
          ></rbx-toggle>
          <span class="note">
            For a group made from several models: pack its members one by one, keeping them in the group,
            instead of moving the group as one block. A group split from a single imported model always
            moves as one block.
          </span>
        </settings-row>
      </settings-section>
    `;
  }

  #renderLibraries() {
    return html`
      <h2>Model Libraries</h2>
      <p class="sub">Turn rbxslicer's bundled sample model libraries on or off.</p>

      ${this._status === 'loading' ? html`<div class="state">Loading libraries…</div>` : ''}
      ${this._status === 'error'
        ? html`<div class="state error">Could not load libraries: ${this._errorMessage}</div>`
        : ''}
      ${this._writeError ? html`<div class="state error">${this._writeError}</div>` : ''}

      ${this._status === 'ok' ? html`
        <settings-section>
          ${this._libraries.map((lib, i) => html`
            <settings-row ?first=${i === 0} label=${lib.displayName}>
              <rbx-toggle
                ?checked=${lib.enabled}
                ?disabled=${this._pendingId === lib.id}
                label=${lib.displayName}
                @toggle-change=${(e) => this.#onToggle(lib.id, e.detail.checked)}
              ></rbx-toggle>
              ${lib.enabled !== lib.open
                ? html`<span class="note">Reopens next time rbxslicer starts.</span>`
                : ''}
            </settings-row>
          `)}
        </settings-section>
      ` : ''}
    `;
  }

  #renderInformation() {
    return html`
      <h2>Information</h2>
      <p class="sub">A ground-up slicer and host for the Robox line of printers.</p>

      <settings-section title="About">
        <settings-row first label="Version"><span class="mono">${APP_VERSION}</span></settings-row>
        <settings-row label="License"><span class="mono">GPL-3.0</span></settings-row>
        <settings-row label="Resources">
          <rbx-button variant="outlined" disabled>Documentation</rbx-button>
          <rbx-button variant="outlined" disabled>GitHub</rbx-button>
          <rbx-button variant="outlined" disabled>Report issue</rbx-button>
        </settings-row>
        <div class="about-footer">
          rbxslicer is a ground-up reimplementation of a slicer and host for the Robox line of
          printers, inspired by AutoMaker. It is not a continuation of AutoMaker's own codebase.
          Robox is a trademark of CEL UK Ltd. This project is not affiliated with CEL.
        </div>
      </settings-section>

      <settings-section title="Libraries">
        ${RUNTIME_LIBRARIES.map((lib, i) => html`
          <settings-row ?first=${i === 0} label=${lib.name}>
            ${lib.website ? html`
              <a slot="label" href="#" class="link" @click=${(e) => this.#openLink(e, lib.website)}>${lib.name}</a>
            ` : ''}
            <a href="#" class="link" @click=${(e) => this.#openLink(e, lib.repo)}>Repository</a>
          </settings-row>
        `)}
      </settings-section>
    `;
  }
}

customElements.define('settings-mode', SettingsMode);
