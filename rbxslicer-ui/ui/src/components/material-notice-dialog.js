import { LitElement, html, css } from 'lit';
import '../design-system/rbx-button.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/** @typedef {import('../bridge/bridge-contract.js').MaterialNotice} MaterialNotice */

/**
 * OK-only notice shown when a reel's EEPROM added a material to the library — either a new user
 * material (unknown reel id) or an override of a bundled one (the reel carries tuned values).
 * Informational: there is nothing to confirm or cancel, so no secondary action.
 *
 * Fires `close` (bubbles, composed) on OK/Escape/scrim click; the owner drops the notice then.
 */
class MaterialNoticeDialog extends LitElement {
  static properties = {
    /** @type {MaterialNotice | null} */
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

    const created = n.kind === 'CREATED';
    const title = created ? 'New material added' : 'Material override created';
    const message = created
      ? html`Reel ${n.reelNumber + 1} on <b>${n.printerName}</b> holds a material that isn't in your
          library. <b>${n.materialName}</b> was added to your materials from the reel's data.`
      : html`Reel ${n.reelNumber + 1} on <b>${n.printerName}</b> carries modified settings for
          <b>${n.materialName}</b>. An override was saved to your materials so slicing uses the
          reel's values; delete the override in Materials to restore the default.`;

    return html`
      <div class="scrim" @click=${(e) => e.target === e.currentTarget && this.#close()}>
        <div class="dialog" role="alertdialog" aria-labelledby="t" aria-describedby="b">
          <h2 class="title" id="t">${title}</h2>
          <div class="body" id="b">${message}</div>
          <div class="footer">
            <rbx-button variant="primary" @click=${this.#close}>OK</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('material-notice-dialog', MaterialNoticeDialog);
