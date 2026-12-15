import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import { nativeSelectBase, fieldLabelStyles } from '../design-system/native-select-styles.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/** @typedef {import('../bridge/bridge-contract.js').ModelLibrarySummary} ModelLibrarySummary */

/**
 * Asks which open library to add a model to, shown by `model-library-mode.js`'s "Add model"
 * action only when more than one writable library is open (with exactly one, it's skipped
 * entirely and that library is targeted directly — no need to ask). Shell mechanics copied from
 * `new-material-modal.js` (scrim / dialog / header / body / footer, `willUpdate` reset,
 * Escape-to-close), not its two-step "fresh vs. copy" content.
 *
 * Makes no bridge call itself (Rule B-5/L-7): emits `close` and `library-chosen`
 * `{detail: {libraryId}}` — the parent owns the actual `bridge.addModel(libraryId)` round trip
 * (which pops the native file dialog and performs the import).
 *
 * `libraries` is a plain `<select>` (value=id, label=name), not a ported `Select` component —
 * the same documented value≠label exception `new-material-modal.js`'s copy-from picker uses
 * (see `rbxslicer-ui/CLAUDE.md`'s component map).
 */
class AddModelLibraryModal extends LitElement {
  static properties = {
    open: { type: Boolean },
    /** @type {ModelLibrarySummary[]} */
    libraries: { type: Array },
    /** Optional copy overrides — the defaults are Library mode's "Add model" wording. */
    heading: { type: String },
    message: { type: String },
    confirmLabel: { type: String },
    cancelLabel: { type: String },
    _libraryId: { state: true },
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
      width: 400px;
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
      padding: 8px 24px 16px;
      display: flex;
      flex-direction: column;
      gap: 5px;
    }

    .field-label {
      ${fieldLabelStyles}
    }

    select {
      ${nativeSelectBase}
      width: 100%;
      padding: 5px 10px;
    }

    .message {
      margin: 0;
      font-size: var(--fs-12);
      color: var(--text-2);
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
    new ModalScrimController(this, () => !!this.open);
    this.open = false;
    this.libraries = /** @type {ModelLibrarySummary[]} */ ([]);
    this._libraryId = '';
    this.heading = 'Add model to which library?';
    this.message = '';
    this.confirmLabel = 'Add';
    this.cancelLabel = 'Cancel';
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Default to the first library every time the picker opens, so a previous pick never leaks
   *  into the next add. */
  willUpdate(changed) {
    if (changed.has('open') && this.open) {
      this._libraryId = this._sortedLibraries[0]?.id ?? '';
    }
  }

  updated(changed) {
    if (changed.has('open') && this.open) {
      this.renderRoot.querySelector('select')?.focus();
    }
  }

  get _sortedLibraries() {
    return [...this.libraries].sort((a, b) => a.name.localeCompare(b.name));
  }

  #onKeydown(e) {
    if (this.open && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  #onLibraryChange(e) {
    this._libraryId = e.target.value;
  }

  #onAddClick() {
    if (!this._libraryId) return;
    this.dispatchEvent(new CustomEvent('library-chosen', {
      detail: { libraryId: this._libraryId },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.open) return html``;
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label="Add model">
          <div class="header">
            <h2 class="title">${this.heading}</h2>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>
          <div class="body">
            ${this.message ? html`<p class="message">${this.message}</p>` : ''}
            <span class="field-label">Library</span>
            <select @change=${this.#onLibraryChange}>
              ${this._sortedLibraries.map((lib) => html`
                <option value=${lib.id} ?selected=${lib.id === this._libraryId}>${lib.name}</option>
              `)}
            </select>
          </div>
          <div class="footer">
            <rbx-button variant="outlined" @click=${this.#close}>${this.cancelLabel}</rbx-button>
            <rbx-button variant="primary" ?disabled=${!this._libraryId} @click=${this.#onAddClick}>${this.confirmLabel}</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('add-model-library-modal', AddModelLibraryModal);
