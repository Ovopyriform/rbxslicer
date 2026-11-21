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
 * Presentational — makes no bridge call (Rule B-5/L-7). It shows one project's slice, and is scoped
 * to that project: it fills its positioned parent (the Workspace content area, not the window), so
 * the printers panel and project list stay usable and undimmed — slices of different projects run
 * side by side, and the user may switch printer or project at any time. The parent renders it only
 * for the active project, so switching away removes it and switching back shows it again; the
 * views behind it disable themselves (`inert`). While it runs (`error` empty) its one action is
 * Cancel, firing `cancel`; there is no Hide. After a failure (`error` set) it offers Close (also
 * the close icon, scrim click and Escape), firing `close`. The parent closes it itself when the
 * slice ends successfully or is cancelled.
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

    /* Fills the parent (workspace-mode's .content), not the window — no dimming of its own: the
       view underneath is inert and dims itself. */
    .scrim {
      position: absolute;
      inset: 0;
      display: flex;
      align-items: center;
      justify-content: center;
      z-index: 5;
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
    if (this.open && this.error && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #cancel() {
    this.dispatchEvent(new CustomEvent('cancel', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target !== e.currentTarget || !this.error) return;
    this.#close();
  }

  render() {
    if (!this.open) return html``;
    const failed = !!this.error;
    const fraction = Math.min(1, Math.max(0, this.progress?.progress ?? 0));
    const label = this.cancelling ? 'Cancelling…' : PHASE_LABEL[this.progress?.phase] ?? 'Starting…';
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" tabindex="-1"
          aria-label=${failed ? 'Slice failed' : 'Slicing'}>
          <div class="header">
            <h2 class="title">${failed ? 'Slice failed' : 'Slicing'}</h2>
            ${failed
              ? html`<icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>`
              : ''}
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
              : html`<rbx-button variant="outlined" ?disabled=${this.cancelling} @click=${this.#cancel}>Cancel</rbx-button>`}
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('slice-progress-modal', SliceProgressModal);
