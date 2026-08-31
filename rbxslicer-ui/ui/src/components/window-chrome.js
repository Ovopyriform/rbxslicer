import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';

/**
 * Title-bar content: logo + wordmark, printer·file breadcrumb, notifications.
 *
 * Ported from `components/shell/WindowChrome.jsx` with one deliberate
 * deviation: the source paints three fake traffic-light dots because it's a
 * static HTML mockup pretending to be a desktop app. The real shell already
 * has real ones — JBR's `CustomTitleBar` draws native macOS traffic lights
 * over the browser surface when supported, and the OS keeps its own system
 * title bar when it isn't (see `MainWindow.java`, jcef-lit-architecture.md
 * Rule J-10). Painting the mockup's fake dots here would double them up, so
 * this component never draws them.
 *
 * Meant to be placed inside app-root's existing `.titlebar` strip, which
 * already pads for `--titlebar-inset-left/right` from the real title bar's
 * traffic-light insets — this component fills the remaining width.
 *
 * Rules honoured:
 * - L-1: Shadow DOM on by default
 * - L-2: printerLabel/fileLabel are bridge-settable properties
 */
class WindowChrome extends LitElement {
  static properties = {
    printerLabel: { type: String },
    fileLabel: { type: String },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: 12px;
      padding: 0 14px;
      width: 100%;
      height: 100%;
      background: var(--surface-3);
      border-bottom: var(--hairline) solid var(--border);
      user-select: none;
      box-sizing: border-box;
    }

    .wordmark {
      display: flex;
      align-items: center;
      gap: 6px;
      margin-left: 6px;
      font-size: var(--fs-12);
      font-weight: var(--fw-semibold);
      color: var(--text);
      flex-shrink: 0;
    }

    .wordmark svg {
      display: block;
      flex: none;
    }

    .breadcrumb {
      flex: 1;
      min-width: 0;
      text-align: center;
      font-size: var(--fs-12);
      color: var(--text-2);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .breadcrumb strong {
      color: var(--text);
      font-weight: var(--fw-medium);
    }

    .breadcrumb .sep {
      color: var(--text-4);
      margin: 0 6px;
    }

    .actions {
      display: flex;
      align-items: center;
      gap: 4px;
      flex-shrink: 0;
    }
  `;

  render() {
    return html`
      <div class="wordmark">
        <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true">
          <rect width="16" height="16" rx="4" fill="var(--brand)"></rect>
          <g transform="translate(1.92,1.92) scale(0.1216)">
            <g transform="translate(-2,1)">
              <path d="M18,60 L48,45 L78,60 L78,70 L48,85 L18,70 Z" fill="#fff"></path>
              <path d="M18,44 L48,29 L78,44 L78,54 L48,69 L18,54 Z" fill="#fff"></path>
              <path d="M26,28 L56,13 L86,28 L86,38 L56,53 L26,38 Z" fill="#fff"></path>
            </g>
          </g>
        </svg>
        rbxslicer
      </div>
      <div class="breadcrumb">
        <strong>${this.printerLabel || '—'}</strong>
        <span class="sep">·</span>
        <span>${this.fileLabel || '—'}</span>
      </div>
      <div class="actions">
        <icon-button variant="chrome" icon="bell" label="Notifications"></icon-button>
      </div>
    `;
  }
}

customElements.define('window-chrome', WindowChrome);
