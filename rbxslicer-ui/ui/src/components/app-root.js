import { LitElement, html, css } from 'lit';
import { BRIDGE_VERSION } from '../bridge/bridge-contract.js';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';

/**
 * Root application component.
 *
 * Responsibilities:
 * - Run the bridge handshake on connect (Rule B-7)
 * - Expose window.__appBridge so Java can push updates (Rule B-6 / Rule M-1)
 * - Hold the AppStateController so child components can share state (Rule L-6)
 * - Render the top-level shell layout
 *
 * Rules honoured:
 * - L-1: Shadow DOM on by default (no createRenderRoot override)
 * - L-2: appState in static properties so Java can set it directly
 * - L-5: no direct DOM manipulation — all updates via reactive properties
 * - L-7: child-to-parent via composed CustomEvents (not implemented yet but pattern established)
 */
class AppRoot extends LitElement {
  static properties = {
    /** External app state; settable by Java (Rule L-2). */
    appState: { type: Object },

    /** @private internal loading/error state (Rule L-3) */
    _bridgeStatus: { state: true },
  };

  static styles = css`
    :host {
      display: flex;
      flex-direction: column;
      height: 100vh;
      overflow: hidden;
      background: var(--bg);
      color: var(--text);
      font-family: var(--font-body);
    }

    .fatal-error {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      height: 100%;
      gap: 12px;
      color: var(--danger-text);
    }

    .fatal-error h2 {
      margin: 0;
      font-size: 18px;
      font-weight: var(--fw-medium);
    }

    .fatal-error p {
      margin: 0;
      color: var(--text-3);
      font-size: 13px;
    }

    .shell {
      display: flex;
      flex: 1;
      overflow: hidden;
    }

    .content {
      flex: 1;
      display: flex;
      flex-direction: column;
      overflow: hidden;
    }

    .placeholder {
      flex: 1;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-3);
      font-size: 13px;
    }
  `;

  constructor() {
    super();
    this.appState = {};
    this._bridgeStatus = 'connecting'; // 'connecting' | 'ok' | 'error'
    this._appState = new AppStateController(this);
    this._errorMessage = '';
  }

  connectedCallback() {
    super.connectedCallback();

    // Expose the stable receiver for Java → JS pushes (Rule B-6 / Rule M-1)
    window.__appBridge = {
      onStateUpdate: (state) => {
        this._appState.update(state);
      },
      onMenuAction: (action) => {
        this._handleMenuAction(action);
      },
    };

    // Apply locale from query param if Java passed one (Rule I-1 / I-4)
    const params = new URLSearchParams(window.location.search);
    const locale = params.get('locale');
    if (locale) {
      document.documentElement.lang = locale;
      // RTL locales: Java sets dir appropriately via the load URL; mirror it here
      const rtlLocales = ['ar', 'he', 'fa', 'ur'];
      if (rtlLocales.some(l => locale.startsWith(l))) {
        document.documentElement.dir = 'rtl';
      }
    }

    this._runHandshake();
  }

  // ── Rendering ─────────────────────────────────────────────────────────────

  render() {
    if (this._bridgeStatus === 'error') {
      return html`
        <div class="fatal-error">
          <h2>Bridge error</h2>
          <p>${this._errorMessage}</p>
          <p>Restart the application to try again.</p>
        </div>
      `;
    }

    return html`
      <div class="shell">
        <div class="content">
          <div class="placeholder">
            rbxslicer — bridge ${this._bridgeStatus === 'ok' ? '✓ connected' : '…connecting'}
          </div>
        </div>
      </div>
    `;
  }

  // ── Bridge handshake (Rule B-7) ───────────────────────────────────────────

  async _runHandshake() {
    try {
      const { ok, javaVersion } = await bridge.handshake();
      if (!ok) {
        this._fatalError(
          `Bridge version mismatch: ui=${BRIDGE_VERSION}, java=${javaVersion}. ` +
          `Update both sides together (Rule B-7).`
        );
        return;
      }

      this._bridgeStatus = 'ok';
      // Load initial state from Java
      const state = await bridge.getAppState();
      this._appState.update(state);
    } catch (err) {
      console.warn('Bridge handshake failed:', err.message);
      // In dev mode (Vite server, no live Java), degrade gracefully
      if (window.location.hostname === 'localhost') {
        console.info('Running without live Java backend — bridge calls will fail');
        this._bridgeStatus = 'ok'; // allow UI to render for frontend dev
      } else {
        this._fatalError(err.message);
      }
    }
  }

  _fatalError(message) {
    console.error('Fatal bridge error:', message);
    this._bridgeStatus = 'error';
    this._errorMessage = message;
  }

  // ── Menu action handler (Rule M-1) ────────────────────────────────────────

  _handleMenuAction(action) {
    console.debug('[menu]', action);
    switch (action) {
      case 'file.newProject':
        // TODO: dispatch to workspace component
        break;
      case 'file.openFile':
        bridge.openFile().then(({ path }) => {
          console.info('File selected:', path);
          // TODO: load into active project
        }).catch(err => {
          if (err.message !== 'cancelled') console.error('openFile error:', err);
        });
        break;
      case 'help.about':
        // TODO: open about dialog in the Lit layer
        break;
      default:
        console.warn('Unhandled menu action:', action);
    }
  }
}

customElements.define('app-root', AppRoot);
