import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/notifications-popover.js';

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
 * The bell toggles a `<notifications-popover>` over `notifications` (a list the page is given, newest
 * first) and wears an unread badge. Closing the pop-over fires `notifications-seen`; the popover's own
 * `notification-dismiss`/`notifications-clear`/`notification-open` events bubble up unchanged for
 * `app-root.js` to act on (Rule L-7) — this component never calls the bridge.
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
    _open: { state: true },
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

    .anchor {
      position: relative;
    }

    .badge {
      position: absolute;
      top: -2px;
      right: -3px;
      min-width: 14px;
      height: 14px;
      padding: 0 4px;
      box-sizing: border-box;
      border-radius: var(--r-pill);
      background: var(--brand);
      color: #fff;
      font-size: var(--fs-9);
      font-weight: var(--fw-semibold);
      line-height: 14px;
      text-align: center;
      box-shadow: 0 0 0 1.5px var(--surface-3);
      pointer-events: none;
    }

    notifications-popover {
      position: absolute;
      top: calc(100% + 8px);
      right: -6px;
      z-index: 900;
    }
  `;

  constructor() {
    super();
    this.notifications = [];
    this._open = false;
  }

  #toggle() {
    if (this._open) this.#close();
    else this._open = true;
  }

  #close() {
    if (!this._open) return;
    this._open = false;
    this.dispatchEvent(new CustomEvent('notifications-seen', { bubbles: true, composed: true }));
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
    this.#resizeObserver.observe(this.renderRoot.querySelector('.anchor'));
  }

  updated() {
    this.#reportHotspots();
  }

  #resizeObserver = null;
  #lastHotspots = '';

  /** Tells `app-root.js` where this component's clickable parts are, whenever that changes. */
  #reportHotspots = () => {
    const anchor = this.renderRoot?.querySelector('.anchor');
    if (!anchor) return;
    const r = anchor.getBoundingClientRect();
    if (r.width === 0 || r.height === 0) return; // not laid out yet; the resize observer calls again once it is
    const hotspots = [{ id: 'notifications', x: Math.round(r.x), y: Math.round(r.y), width: Math.round(r.width), height: Math.round(r.height) }];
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
    if (id === 'notifications') this.#toggle();
    else if (id === 'titlebar') this.#close();
  }

  #onOpen(e) {
    // Let the row's own event carry on up to app-root, and close the pop-over behind it.
    this.#close();
  }

  render() {
    const list = this.notifications || [];
    const unread = list.filter((n) => n.unread).length;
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
        <div class="anchor" data-notifications-anchor>
          <icon-button variant="chrome" icon="bell" ?active=${this._open}
            label=${unread ? `Notifications, ${unread} unread` : 'Notifications'}
            @click=${this.#toggle}></icon-button>
          ${unread > 0 ? html`<span class="badge" aria-hidden="true">${unread > 9 ? '9+' : unread}</span>` : ''}
          <notifications-popover ?open=${this._open} .notifications=${list}
            @popover-close=${this.#close} @notification-open=${this.#onOpen}></notifications-popover>
        </div>
      </div>
    `;
  }
}

customElements.define('window-chrome', WindowChrome);
