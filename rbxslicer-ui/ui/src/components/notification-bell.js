import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/notifications-popover.js';

/**
 * `<notification-bell .notifications=${list} placement="below|above">` — the bell, its unread badge and
 * the `<notifications-popover>` it toggles. Hosted by `window-chrome` (title bar, macOS) and by
 * `status-bar` (bottom right, Windows/Linux).
 *
 * Closing the pop-over fires `notifications-seen`; the popover's own `notification-dismiss`/
 * `notifications-clear`/`notification-open` events bubble up unchanged for `app-root.js` to act on
 * (Rule L-7) — this component never calls the bridge.
 *
 * `placement` is which side of the bell the pop-over opens on: `below` for the title bar, `above` for
 * the status bar. The pop-over is `position: fixed` and placed from the bell's rect when it opens, not
 * absolute inside the bell, because the status bar clips its overflow.
 *
 * `toggle()`/`close()` are public because the title bar strip never delivers presses to the page — the
 * shell relays them (Rule J-10, see `window-chrome.js`).
 *
 * Rules honoured:
 * - L-1: Shadow DOM on by default
 */
class NotificationBell extends LitElement {
  static properties = {
    /** @type {import('../bridge/bridge-contract.js').AppNotification[]} */
    notifications: { type: Array },
    placement: { type: String, reflect: true },
    _open: { state: true },
  };

  static styles = css`
    :host {
      display: inline-block;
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
      box-shadow: 0 0 0 1.5px var(--badge-ring, var(--surface-3));
      pointer-events: none;
    }

    notifications-popover {
      position: fixed;
      z-index: 900;
    }
  `;

  constructor() {
    super();
    this.notifications = [];
    this.placement = 'below';
    this._open = false;
  }

  get open() {
    return this._open;
  }

  toggle() {
    if (this._open) this.close();
    else this._open = true;
  }

  close() {
    if (!this._open) return;
    this._open = false;
    this.dispatchEvent(new CustomEvent('notifications-seen', { bubbles: true, composed: true }));
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('resize', this.#place);
  }

  disconnectedCallback() {
    window.removeEventListener('resize', this.#place);
    super.disconnectedCallback();
  }

  updated(changed) {
    if (changed.has('_open') || changed.has('placement')) this.#place();
  }

  /** Puts the pop-over's right edge level with the bell's, 8px off the side it opens on. */
  #place = () => {
    const popover = this.renderRoot?.querySelector('notifications-popover');
    const anchor = this.renderRoot?.querySelector('.anchor');
    if (!popover || !anchor || !this._open) return;
    const r = anchor.getBoundingClientRect();
    popover.style.right = `${Math.round(document.documentElement.clientWidth - r.right - 6)}px`;
    if (this.placement === 'above') {
      popover.style.top = 'auto';
      popover.style.bottom = `${Math.round(document.documentElement.clientHeight - r.top + 8)}px`;
    } else {
      popover.style.bottom = 'auto';
      popover.style.top = `${Math.round(r.bottom + 8)}px`;
    }
  };

  #onOpen() {
    // Let the row's own event carry on up to app-root, and close the pop-over behind it.
    this.close();
  }

  render() {
    const list = this.notifications || [];
    const unread = list.filter((n) => n.unread).length;
    return html`
      <div class="anchor" data-notifications-anchor>
        <icon-button variant="chrome" icon="bell" ?active=${this._open}
          label=${unread ? `Notifications, ${unread} unread` : 'Notifications'}
          @click=${this.toggle}></icon-button>
        ${unread > 0 ? html`<span class="badge" aria-hidden="true">${unread > 9 ? '9+' : unread}</span>` : ''}
        <notifications-popover ?open=${this._open} .notifications=${list}
          @popover-close=${this.close} @notification-open=${this.#onOpen}></notifications-popover>
      </div>
    `;
  }
}

customElements.define('notification-bell', NotificationBell);
