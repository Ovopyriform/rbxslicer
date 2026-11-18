import { LitElement, html, css, nothing } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import './rbx-icon.js';
import './icon-button.js';
import './rbx-button.js';

/** Tone → glyph tile colours and default glyph, on the semantic token pairs. */
const TONES = {
  danger: { fg: 'var(--danger)', bg: 'var(--danger-bg)', icon: 'warningTriangle' },
  warning: { fg: 'var(--warning-text)', bg: 'var(--warning-bg)', icon: 'warningTriangle' },
  success: { fg: 'var(--success-text)', bg: 'var(--success-bg)', icon: 'check' },
  info: { fg: 'var(--info-text)', bg: 'var(--info-bg)', icon: 'infoCircle' },
  neutral: { fg: 'var(--text-2)', bg: 'var(--surface-3)', icon: 'bell' },
};

/**
 * "4 min ago", "2 h ago", "Yesterday" — how long ago `createdAt` was, as the design's list reads it.
 *
 * @param {number} createdAt epoch ms
 * @param {number} [now] epoch ms
 * @returns {string}
 */
export function relativeTime(createdAt, now = Date.now()) {
  const minutes = Math.floor(Math.max(now - createdAt, 0) / 60000);
  if (minutes < 1) return 'Just now';
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  const days = Math.floor(hours / 24);
  return days === 1 ? 'Yesterday' : `${days} days ago`;
}

/**
 * `<notifications-popover open .notifications=${list}>` — the bell's pop-over: recent print and
 * printer events, clearable one at a time or all at once. Ported from
 * `components/feedback/NotificationsPopover.jsx`; prop names follow its `.d.ts`.
 *
 * It owns nothing: `window-chrome.js` decides when it is open and what the list is. It fires
 * (all bubbling and composed, Rule L-7) `notification-dismiss` `{id}`, `notifications-clear`,
 * `notification-open` `{notification}` and `popover-close` (Escape, or a mousedown outside it and
 * outside any element marked `data-notifications-anchor`, which is how the bell that opened it
 * toggles it instead of fighting it).
 *
 * Unread rows carry the brand dot. The per-row clear stays in the layout, dimmed until hover, so
 * the keyboard can reach it. "Clear all" is the quiet `toolbar` button, not destructive red.
 */
class NotificationsPopover extends LitElement {
  static properties = {
    open: { type: Boolean, reflect: true },
    /** @type {import('../bridge/bridge-contract.js').AppNotification[]} */
    notifications: { type: Array },
    width: { type: Number },
  };

  static styles = css`
    :host {
      display: block;
    }

    :host(:not([open])) {
      display: none;
    }

    .popover {
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-lg);
      box-shadow: var(--shadow-modal);
      overflow: hidden;
      display: flex;
      flex-direction: column;
      text-align: left;
      max-width: calc(100vw - 24px);
    }

    header {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 12px 12px 10px 16px;
      border-bottom: var(--hairline) solid var(--border);
    }

    .title {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .count {
      font-size: var(--fs-10);
      font-weight: var(--fw-medium);
      color: var(--brand-text);
      background: var(--brand-bg);
      border-radius: var(--r-pill);
      padding: 1px 7px;
    }

    .spacer {
      flex: 1;
    }

    ul {
      margin: 0;
      padding: 6px;
      max-height: 420px;
      overflow-y: auto;
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    li {
      list-style: none;
      position: relative;
      display: grid;
      grid-template-columns: 28px 1fr 22px;
      gap: 10px;
      align-items: start;
      padding: 10px 10px 10px 16px;
      border-radius: var(--r-md);
    }

    li:hover {
      background: var(--surface-2);
    }

    .unread {
      position: absolute;
      left: 5px;
      top: 20px;
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: var(--brand);
    }

    .glyph {
      width: 28px;
      height: 28px;
      border-radius: var(--r-sm);
      display: flex;
      align-items: center;
      justify-content: center;
    }

    .row {
      border: none;
      background: none;
      padding: 0;
      margin: 0;
      font: inherit;
      color: inherit;
      text-align: left;
      cursor: pointer;
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: 2px;
      border-radius: 4px;
    }

    .row:focus-visible {
      outline: 1.5px solid var(--info);
      outline-offset: 2px;
    }

    .row-title {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      color: var(--text);
      line-height: var(--lh-tight);
    }

    .row-body {
      font-size: var(--fs-12);
      color: var(--text-2);
      line-height: var(--lh-help);
    }

    .row-meta {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 2px;
    }

    icon-button.clear {
      margin-top: 3px;
      opacity: 0.55;
    }

    li:hover icon-button.clear,
    icon-button.clear:focus-within {
      opacity: 1;
    }

    .empty {
      padding: 36px 24px 40px;
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 6px;
    }

    .empty .tick {
      width: 36px;
      height: 36px;
      border-radius: 50%;
      background: var(--surface-2);
      color: var(--text-3);
      display: flex;
      align-items: center;
      justify-content: center;
      margin-bottom: 4px;
    }

    .empty .headline {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .empty .hint {
      font-size: var(--fs-12);
      color: var(--text-3);
      max-width: 240px;
      line-height: var(--lh-help);
    }
  `;

  constructor() {
    super();
    this.open = false;
    this.notifications = [];
    this.width = 360;
    this._onKey = (e) => {
      if (e.key === 'Escape') this.#emit('popover-close');
    };
    this._onDown = (e) => {
      const path = e.composedPath();
      if (path.includes(this)) return;
      if (path.some((n) => n instanceof Element && n.hasAttribute('data-notifications-anchor'))) return;
      this.#emit('popover-close');
    };
  }

  updated(changed) {
    if (!changed.has('open')) return;
    if (this.open) {
      window.addEventListener('keydown', this._onKey);
      window.addEventListener('mousedown', this._onDown);
    } else {
      this.#unlisten();
    }
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#unlisten();
  }

  #unlisten() {
    window.removeEventListener('keydown', this._onKey);
    window.removeEventListener('mousedown', this._onDown);
  }

  #emit(name, detail) {
    this.dispatchEvent(new CustomEvent(name, { detail, bubbles: true, composed: true }));
  }

  #renderRow(n) {
    const tone = TONES[n.tone] || TONES.neutral;
    const meta = [n.printer, relativeTime(n.createdAt)].filter(Boolean).join(' · ');
    return html`
      <li>
        ${n.unread ? html`<span class="unread" role="img" aria-label="Unread"></span>` : nothing}
        <span class="glyph" aria-hidden="true" style="background:${tone.bg};color:${tone.fg}">
          <rbx-icon name=${n.icon || tone.icon} size="14"></rbx-icon>
        </span>
        <button type="button" class="row" @click=${() => this.#emit('notification-open', { notification: n })}>
          <span class="row-title">${n.title}</span>
          ${n.body ? html`<span class="row-body">${n.body}</span>` : nothing}
          <span class="row-meta">${meta}</span>
        </button>
        <icon-button class="clear" variant="sidebar" icon="close" size="11"
          label=${`Clear "${n.title}"`}
          @click=${() => this.#emit('notification-dismiss', { id: n.id })}></icon-button>
      </li>
    `;
  }

  render() {
    if (!this.open) return nothing;
    const list = this.notifications || [];
    const unread = list.filter((n) => n.unread).length;
    return html`
      <div class=${classMap({ popover: true })} role="dialog" aria-label="Notifications"
        style=${`width:${this.width}px`}>
        <header>
          <span class="title">Notifications</span>
          ${unread > 0 ? html`<span class="count">${unread} new</span>` : nothing}
          <span class="spacer"></span>
          <rbx-button variant="toolbar" ?disabled=${list.length === 0}
            @click=${() => this.#emit('notifications-clear')}>Clear all</rbx-button>
        </header>
        ${list.length === 0
          ? html`
            <div class="empty">
              <span class="tick" aria-hidden="true"><rbx-icon name="check" size="16"></rbx-icon></span>
              <span class="headline">You're all caught up</span>
              <span class="hint">Finished prints, failures and printer alerts will show up here.</span>
            </div>`
          : html`<ul>${list.map((n) => this.#renderRow(n))}</ul>`}
      </div>
    `;
  }
}

customElements.define('notifications-popover', NotificationsPopover);
