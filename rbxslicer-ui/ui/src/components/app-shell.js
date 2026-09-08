import { LitElement, html, css } from 'lit';
import './nav-rail.js';
import './empty-mode.js';
import './materials-mode.js';
import './model-library-mode.js';
import './status-bar.js';

/** @type {Record<string, {icon: string, heading: string, description: string}>} */
const MODES = {
  workspace: {
    icon: 'layers',
    heading: 'Workspace',
    description: 'Prepare, preview and monitor prints. Not built yet.',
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
 * Every mode renders `empty-mode` for now, except `materials` and `library` — each has its own
 * real screen (`materials-mode`/`model-library-mode`, see {@link #_renderMode}); the rest get
 * theirs in a later increment.
 */
class AppShell extends LitElement {
  static properties = {
    _mode: { state: true },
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
  }

  #onModeChange(e) {
    this._mode = e.detail.id;
  }

  render() {
    const active = MODES[this._mode] || MODES.workspace;
    return html`
      <div class="body">
        <nav-rail .value=${this._mode} @mode-change=${this.#onModeChange}></nav-rail>
        ${this._renderMode(active)}
      </div>
      <status-bar
        status="idle"
        printer="No printer"
        state="Not connected"
        .items=${[]}
      ></status-bar>
    `;
  }

  _renderMode(active) {
    if (this._mode === 'materials') return html`<materials-mode></materials-mode>`;
    if (this._mode === 'library') return html`<model-library-mode></model-library-mode>`;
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
