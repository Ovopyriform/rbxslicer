import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/progress-bar.js';
import '../design-system/rbx-button.js';

/** @typedef {import('../bridge/bridge-contract.js').SliceProgress} SliceProgress */

const PHASE_LABEL = {
  PREPARE: 'Preparing the project',
  SLICE: 'Slicing',
  POSTPROCESS: 'Post-processing g-code',
  WRITE: 'Saving into the project',
};

/**
 * Shown by `workspace-mode.js` while the Prepare view's Slice action runs. Shell mechanics
 * (scrim/header/body/footer) are copied from `add-project-modal.js` — another independent
 * reimplementation of `Modal.jsx`'s shape, net-new capability with no design-source component of
 * its own.
 *
 * Presentational — makes no bridge call (Rule B-5/L-7). It shows one project's slice. While it
 * runs (`error` empty) it offers Cancel, firing `cancel`, and Hide (also scrim click and Escape),
 * firing `hide`: slices of different projects run side by side, so a slice must never trap the
 * user from preparing another project — hidden, it keeps running and the project's row in the
 * printers panel shows its progress. After a failure (`error` set) it offers Close, firing
 * `close`. The parent closes it itself when the slice ends successfully or is cancelled.
 */
class SliceProgressModal extends LitElement {
  static properties = {
    open: { type: Boolean },
    /** @type {?SliceProgress} this project's entry in the push's `slices` map; `null` until the first tick */
    progress: { type: Object },
    /** A failure message; non-empty switches the dialog from "running" to "failed". */
    error: { type: String },
    /** A cancel was requested and the slice hasn't stopped yet. */
    cancelling: { type: Boolean },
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
      z-index: 1000;
    }

    .dialog {
      background: var(--surface);
      border-radius: var(--r-lg);
      width: 420px;
      max-width: calc(100vw - 40px);
      overflow: hidden;
      display: flex;
      flex-direction: column;
      box-shadow: var(--shadow-modal);
      outline: none;
    }

    .header {
      padding: 20px 24px 12px;
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
    }

    .title {
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }

    .body {
      padding: 8px 24px 20px;
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .phase {
      display: flex;
      justify-content: space-between;
      font-size: var(--fs-12);
      color: var(--text-2);
    }

    .error {
      font-size: var(--fs-12);
      color: var(--danger);
      white-space: pre-wrap;
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: flex-end;
      gap: 8px;
      background: var(--surface-2);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    this.open = false;
    this.progress = null;
    this.error = '';
    this.cancelling = false;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  updated(changed) {
    if (changed.has('open') && this.open) this.renderRoot.querySelector('.dialog')?.focus();
  }

  #onKeydown(e) {
    if (!this.open || e.key !== 'Escape') return;
    if (this.error) this.#close();
    else this.#hide();
  }

  #hide() {
    this.dispatchEvent(new CustomEvent('hide', { bubbles: true, composed: true }));
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #cancel() {
    this.dispatchEvent(new CustomEvent('cancel', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target !== e.currentTarget) return;
    if (this.error) this.#close();
    else this.#hide();
  }

  render() {
    if (!this.open) return html``;
    const failed = !!this.error;
    const fraction = Math.min(1, Math.max(0, this.progress?.progress ?? 0));
    const label = this.cancelling ? 'Cancelling…' : PHASE_LABEL[this.progress?.phase] ?? 'Starting…';
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1"
          aria-label=${failed ? 'Slice failed' : 'Slicing'}>
          <div class="header">
            <h2 class="title">${failed ? 'Slice failed' : 'Slicing'}</h2>
            ${failed
              ? html`<icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>`
              : html`<icon-button variant="ghost" icon="close" label="Hide — keeps slicing" @click=${this.#hide}></icon-button>`}
          </div>
          <div class="body">
            ${failed
              ? html`<div class="error" role="alert">${this.error}</div>`
              : html`
                <div class="phase" role="status">
                  <span>${label}</span><span>${Math.round(fraction * 100)}%</span>
                </div>
                <progress-bar .value=${fraction * 100} tone="brand"></progress-bar>`}
          </div>
          <div class="footer">
            ${failed
              ? html`<rbx-button variant="outlined" @click=${this.#close}>Close</rbx-button>`
              : html`
                <rbx-button variant="outlined" @click=${this.#hide}>Hide</rbx-button>
                <rbx-button variant="outlined" ?disabled=${this.cancelling} @click=${this.#cancel}>Cancel</rbx-button>`}
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('slice-progress-modal', SliceProgressModal);
