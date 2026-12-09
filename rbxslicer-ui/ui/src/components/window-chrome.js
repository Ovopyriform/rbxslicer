import { LitElement, html, css } from 'lit';
import './notification-bell.js';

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
 * The bell is a `<notification-bell>` over `notifications` (a list the page is given, newest first). Its
 * events bubble up unchanged for `app-root.js` to act on (Rule L-7) — this component never calls the
 * bridge. `showBell` is false where the bell lives in the status bar instead (Windows/Linux).
 *
 * Presses in the title bar strip never reach the page (JBR's native title bar takes them, Rule J-10), so
 * the bell cannot hear its own clicks. The component reports where it is (`titlebar-hotspots`) and
 * `app-root.js` hands that to Java, which relays a press on it back as a call to `press('notifications')`,
 * and a press anywhere else in the strip as `press('titlebar')`, which closes the pop-over.
 *
 * Rules honoured:
 * - L-1: Shadow DOM on by default
 * - L-2: printerLabel/fileLabel are bridge-settable properties
 */
class WindowChrome extends LitElement {
  static properties = {
    printerLabel: { type: String },
    fileLabel: { type: String },
    /** @type {import('../bridge/bridge-contract.js').AppNotification[]} */
    notifications: { type: Array },
    showBell: { type: Boolean },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: 12px;
      /* The insets keep content clear of the traffic lights while the background runs under them. */
      padding: 0 calc(14px + var(--titlebar-inset-right, 0px)) 0 calc(14px + var(--titlebar-inset-left, 0px));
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

  constructor() {
    super();
    this.notifications = [];
    this.showBell = true;
  }

  #bell() {
    return this.renderRoot?.querySelector('notification-bell');
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('resize', this.#reportHotspots);
  }

  disconnectedCallback() {
    window.removeEventListener('resize', this.#reportHotspots);
    this.#resizeObserver?.disconnect();
    super.disconnectedCallback();
  }

  firstUpdated() {
    // The strip's insets (and so where the actions sit) change with the host's width.
    this.#resizeObserver = new ResizeObserver(this.#reportHotspots);
    this.#resizeObserver.observe(this);
    this.#observeBell();
  }

  updated() {
    this.#observeBell();
    this.#reportHotspots();
  }

  #resizeObserver = null;
  #observedBell = null;

  /** The bell may come and go with `showBell`; keep the observer on whichever one is there. */
  #observeBell() {
    const bell = this.#bell();
    if (bell === this.#observedBell || !this.#resizeObserver) return;
    if (this.#observedBell) this.#resizeObserver.unobserve(this.#observedBell);
    if (bell) this.#resizeObserver.observe(bell);
    this.#observedBell = bell;
  }

  #lastHotspots = '';

  /** Tells `app-root.js` where this component's clickable parts are, whenever that changes. */
  #reportHotspots = () => {
    if (!this.renderRoot) return;
    const bell = this.#bell();
    let hotspots = []; // no bell here (it is in the status bar): nothing in the strip is clickable
    if (bell) {
      const r = bell.getBoundingClientRect();
      if (r.width === 0 || r.height === 0) return; // not laid out yet; the resize observer calls again once it is
      hotspots = [{ id: 'notifications', x: Math.round(r.x), y: Math.round(r.y), width: Math.round(r.width), height: Math.round(r.height) }];
    }
    const key = JSON.stringify(hotspots);
    if (key === this.#lastHotspots) return;
    this.#lastHotspots = key;
    this.dispatchEvent(new CustomEvent('titlebar-hotspots', { detail: { hotspots }, bubbles: true, composed: true }));
  };

  /**
   * A press the shell saw in the title bar strip (which never delivers it to us itself): on one of the
   * reported hotspots, or `titlebar` for anywhere else in it.
   *
   * @param {string} id
   */
  press(id) {
    if (id === 'notifications') this.#bell()?.toggle();
    else if (id === 'titlebar') this.#bell()?.close();
  }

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
        ${this.showBell ? html`<notification-bell .notifications=${this.notifications}></notification-bell>` : ''}
      </div>
    `;
  }
}

customElements.define('window-chrome', WindowChrome);
