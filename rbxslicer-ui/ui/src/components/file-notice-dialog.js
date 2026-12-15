import { LitElement, html, css } from 'lit';
import '../design-system/rbx-button.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/**
 * @typedef {object} FileNotice
 * @property {string} title
 * @property {string} message
 */

/**
 * OK-only notice for a file the OS asked the app to open but that can't be opened — the
 * definition types rbxslicer associates (materials, print heads, print profiles, printers) but has
 * no import path for yet. Informational, so no secondary action. Same shell as
 * `material-notice-dialog.js`, which is tied to reel data and can't carry a generic message.
 *
 * Fires `close` (bubbles, composed) on OK/Escape/Enter/scrim click; the owner drops the notice then.
 */
class FileNoticeDialog extends LitElement {
  static properties = {
    /** @type {FileNotice | null} */
    notice: { type: Object },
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
      z-index: 1100;
    }

    .dialog {
      background: var(--surface);
      border-radius: var(--r-lg);
      width: 440px;
      max-width: calc(100vw - 40px);
      box-shadow: var(--shadow-modal);
      outline: none;
    }

    .title {
      margin: 0;
      padding: 20px 24px 8px;
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      line-height: var(--lh-tight);
      color: var(--text);
    }

    .body {
      padding: 4px 24px 16px;
      font-size: var(--fs-13);
      color: var(--text-3);
      line-height: 1.5;
      overflow-wrap: anywhere;
    }

    .footer {
      display: flex;
      justify-content: flex-end;
      padding: 8px 24px 20px;
    }
  `;

  #boundKeydown = (e) => this.#onKeydown(e);

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    window.removeEventListener('keydown', this.#boundKeydown);
  }

  #onKeydown(e) {
    if (this.notice && (e.key === 'Escape' || e.key === 'Enter')) this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  constructor() {
    super();
    new ModalScrimController(this, () => !!this.notice);
  }

  render() {
    const n = this.notice;
    if (!n) return html``;

    return html`
      <div class="scrim" @click=${(e) => e.target === e.currentTarget && this.#close()}>
        <div class="dialog" role="alertdialog" aria-labelledby="t" aria-describedby="b">
          <h2 class="title" id="t">${n.title}</h2>
          <div class="body" id="b">${n.message}</div>
          <div class="footer">
            <rbx-button variant="primary" @click=${this.#close}>OK</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('file-notice-dialog', FileNoticeDialog);
