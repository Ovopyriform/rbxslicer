import { LitElement, html, css } from 'lit';
import './rbx-button.js';
import './icon-button.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/**
 * `<eject-confirm open heading="Eject print head?">…body…</eject-confirm>` — the confirmation
 * modal in front of an eject, ported from `EjectConfirm` in the design's `Monitor.jsx`: a
 * `Modal.jsx` at width 420 with Cancel (outlined) / Eject (primary) footer, the default slot as
 * its body.
 *
 * Fires `confirm` on Eject and `cancel` on Cancel, the header's close button, Escape or a scrim
 * click (none of them bubble — listen on the element). It owns no state: the host sets `open`
 * and closes it again itself, so a failed eject can keep the page up without a stale dialog.
 *
 * `busy` disables both buttons while the host's command is in flight, so a double click can't
 * send the eject twice. Cancel is focused on open (Rule A-4) — the safe default for a command
 * that can't be undone.
 */
class EjectConfirm extends LitElement {
  static properties = {
    open: { type: Boolean, reflect: true },
    heading: { type: String },
    busy: { type: Boolean },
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
      width: 420px;
      max-width: calc(100vw - 40px);
      max-height: 80vh;
      overflow: hidden;
      display: flex;
      flex-direction: column;
      box-shadow: var(--shadow-modal);
    }

    .header {
      padding: 20px 24px 12px;
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
    }

    h2 {
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }

    .body {
      padding: 8px 24px 16px;
      overflow-y: auto;
      font-size: var(--fs-13);
      color: var(--text-2);
      line-height: 1.5;
      text-wrap: pretty;
    }

    ::slotted(strong) {
      color: var(--text);
      font-weight: var(--fw-medium);
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      gap: 8px;
      justify-content: flex-end;
      align-items: center;
      background: var(--surface-2);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => {
    if (this.open && e.key === 'Escape') this.#cancel();
  };

  constructor() {
    super();
    new ModalScrimController(this, () => !!this.open);
    this.open = false;
    this.heading = '';
    this.busy = false;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    window.removeEventListener('keydown', this.#boundKeydown);
  }

  updated(changed) {
    if (!changed.has('open') || !this.open) return;
    const cancel = this.renderRoot.querySelector('.js-cancel');
    // rbx-button renders its focusable <button> asynchronously and doesn't delegate focus to it,
    // so wait for the render and focus the inner button directly.
    cancel?.updateComplete.then(() => cancel.shadowRoot.querySelector('button')?.focus());
  }

  #cancel() {
    if (this.busy) return;
    this.dispatchEvent(new CustomEvent('cancel'));
  }

  #confirm() {
    if (this.busy) return;
    this.dispatchEvent(new CustomEvent('confirm'));
  }

  render() {
    if (!this.open) return html``;
    return html`
      <div class="scrim" @click=${(e) => e.target === e.currentTarget && this.#cancel()}>
        <div class="dialog" role="alertdialog" aria-modal="true" aria-label=${this.heading}>
          <div class="header">
            <h2>${this.heading}</h2>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#cancel}></icon-button>
          </div>
          <div class="body"><slot></slot></div>
          <div class="footer">
            <rbx-button class="js-cancel" variant="outlined" ?disabled=${this.busy} @click=${this.#cancel}>Cancel</rbx-button>
            <rbx-button class="js-eject" variant="primary" ?disabled=${this.busy} @click=${this.#confirm}>Eject</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('eject-confirm', EjectConfirm);
