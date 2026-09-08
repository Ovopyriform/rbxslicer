import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/text-input.js';
import '../design-system/colour-field.js';

/** @typedef {import('../bridge/bridge-contract.js').ModelLibrarySummary} ModelLibrarySummary */
/** @typedef {import('../bridge/bridge-contract.js').LibraryPatch} LibraryPatch */

/**
 * Library info dialog, with a view mode and an edit mode. Ports `Library.jsx`'s
 * `LibraryInfoModal` — a fourth independent copy of the scrim/header/body/footer shell
 * `feedback/Modal.jsx` isn't ported as (see `material-detail-dialog.js`, `new-material-modal.js`,
 * `model-detail-dialog.js`); consolidating all four into one shared `Modal` component is its own
 * future increment, already flagged in `rbxslicer-ui/CLAUDE.md`'s component map. Row shape
 * (`.row` at `104px 1fr`, no override chips) is lifted from `material-detail-dialog.js`'s `_row`
 * rather than `model-detail-dialog.js`'s stacked `_kv`, matching the design source's own two-column
 * `row(label, value)` helper for this modal.
 *
 * `_draft` is the only mutable buffer — {@link library} itself is never mutated (Rule L-10, Rule
 * P-1): every render reads through {@link _view} (`_draft ?? library`). This component makes
 * **no bridge calls**; it emits `library-save` `{libraryId, patch}`, `library-reveal` `{libraryId}`
 * and `close` — the parent (`model-library-mode`) owns the actual round-trips and feeds
 * `library`/`saving`/`errorMessage` back down. Closing (ejecting) a library is deliberately not an
 * action of this dialog — the design's `LibraryInfoModal` footer has no eject button; that stays a
 * sidebar-row-only action (`model-library-mode.js`'s hover actions), matching the source exactly.
 *
 * Only `name`/`description`/`colour` are editable. Location (`Bundled`, or the archive's absolute
 * path for a `USER` library) and Status (`Read/write`/`Read only`) are always read-only — there is
 * no wire field or Java mutator for either. `<colour-field>` speaks a bare uppercase "RRGGBB"; the
 * manifest (and this dialog's own patch) speaks "#RRGGBB" — converted at the two call sites below
 * (`_colourRow`'s edit branch and `#onColourChange`), the same boundary `material-detail-dialog.js`
 * doesn't need since `MaterialSummary#displayColourHex` is already bare.
 */
class LibraryInfoDialog extends LitElement {
  static properties = {
    /** @type {ModelLibrarySummary | null} */
    library: { type: Object },
    /** Set by model-library-mode while a save is in flight. */
    saving: { type: Boolean },
    /** Set by model-library-mode when a write is rejected; the draft is preserved regardless. */
    errorMessage: { type: String },
    _editing: { state: true },
    /** @type {{name: string, description: string, colour: ?string} | null} */
    _draft: { state: true },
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
      width: 620px;
      max-width: calc(100vw - 40px);
      max-height: 80vh;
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
      display: inline-flex;
      align-items: center;
      gap: 8px;
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }
    .title .dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      flex-shrink: 0;
    }

    .body {
      padding: 8px 24px 16px;
      overflow-y: auto;
    }

    .columns {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 28px;
      align-items: start;
    }

    .row {
      display: grid;
      grid-template-columns: 104px 1fr;
      gap: 10px;
      align-items: center;
      padding: 4px 0;
      border-bottom: var(--hairline) solid var(--border);
    }

    .row-label {
      font-size: var(--fs-11);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
    }

    .row-value {
      display: flex;
      align-items: center;
      gap: 8px;
      min-height: 34px;
      font-size: var(--fs-12);
      color: var(--text);
    }
    .row-value.mono {
      font-family: var(--font-mono);
    }
    .row-value.path {
      word-break: break-all;
    }

    .colour-dot {
      width: 12px;
      height: 12px;
      border-radius: 3px;
      flex-shrink: 0;
      box-shadow: inset 0 0 0 1px var(--border-2);
    }

    textarea {
      width: 100%;
      min-height: 60px;
      resize: vertical;
      box-sizing: border-box;
      font: inherit;
      font-size: var(--fs-12);
      line-height: var(--lh-help);
      color: var(--text);
      background: var(--surface-2);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      padding: 6px 8px;
      margin: 5px 0 5px -10px;
    }
    textarea:focus-visible {
      outline: none;
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }

    .error {
      font-size: var(--fs-12);
      color: var(--danger);
      padding: 0 24px 8px;
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      background: var(--surface-2);
    }

    .footer-actions {
      display: flex;
      gap: 8px;
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    this.library = null;
    this.saving = false;
    this.errorMessage = '';
    this._editing = false;
    this._draft = null;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Reset edit state whenever a different library is opened (or the dialog is closed) —
   *  including a refreshed copy of the *same* id after a successful save, which is what exits
   *  edit mode on success (mirrors material-detail-dialog.js's willUpdate). */
  willUpdate(changed) {
    if (changed.has('library')) {
      this._editing = false;
      this._draft = null;
    }
  }

  updated(changed) {
    if (changed.has('library') && this.library) {
      this.renderRoot.querySelector('.dialog')?.focus();
    }
  }

  /** `_draft ?? library` — every render helper reads through this so entering edit mode needs no
   *  parallel set of edit-only helpers (Rule L-10). */
  get _view() {
    return this._draft ?? this.library;
  }

  /** The dot colour a row without its own manifest `colour` falls back to — matches
   *  `model-library-mode.js`'s existing sidebar/grid fallback, so a library reads identically in
   *  both places whether or not it has ever had a colour set. */
  get _fallbackDot() {
    return this.library.origin === 'BUNDLED' ? 'var(--text-4)' : 'var(--info)';
  }

  #onKeydown(e) {
    if (this.library && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  #startEdit() {
    this._draft = {
      name: this.library.name,
      description: this.library.description ?? '',
      colour: this.library.colour ?? null,
    };
    this._editing = true;
  }

  #cancelEdit() {
    this._editing = false;
    this._draft = null;
  }

  #onNameChange(e) {
    this._draft = { ...this._draft, name: e.detail.value };
  }

  #onDescriptionInput(e) {
    this._draft = { ...this._draft, description: e.target.value };
  }

  #onColourChange(e) {
    this._draft = { ...this._draft, colour: `#${e.detail.value}` };
  }

  #onSaveClick() {
    if (!this._draft || !this._draft.name.trim()) return;
    this.dispatchEvent(new CustomEvent('library-save', {
      detail: {
        libraryId: this.library.id,
        patch: /** @type {LibraryPatch} */ ({
          name: this._draft.name,
          description: this._draft.description,
          colour: this._draft.colour,
        }),
      },
      bubbles: true,
      composed: true,
    }));
  }

  #onRevealClick() {
    this.dispatchEvent(new CustomEvent('library-reveal', {
      detail: { libraryId: this.library.id },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.library) return html``;
    const l = this._view;
    const dot = l.colour ?? this._fallbackDot;
    const bundled = this.library.origin === 'BUNDLED';

    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label=${l.name}>
          <div class="header">
            <h2 class="title">
              <span class="dot" style="background:${dot}"></span>
              ${l.name}
            </h2>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>

          ${this.errorMessage ? html`<div class="error">${this.errorMessage}</div>` : ''}

          <div class="body">
            <div class="columns">
              ${this._nameRow()}
              ${this._colourRow()}
            </div>
            ${this._descriptionRow()}
            <div class="columns">
              ${this._row('Location', bundled
                ? 'Bundled'
                : html`<span class="mono path">${this.library.path}</span>`)}
              ${this._row('Status', this.library.writable ? 'Read/write' : 'Read only')}
            </div>
          </div>

          <div class="footer">
            ${this._editing ? html`
              <span></span>
              <div class="footer-actions">
                <rbx-button variant="outlined" @click=${this.#cancelEdit}>Cancel</rbx-button>
                <rbx-button variant="primary" ?disabled=${this.saving || !this._draft.name.trim()} @click=${this.#onSaveClick}>
                  ${this.saving ? 'Saving…' : 'Save changes'}
                </rbx-button>
              </div>
            ` : html`
              <rbx-button variant="outlined" @click=${this.#close}>Close</rbx-button>
              <div class="footer-actions">
                <rbx-button variant="outlined" ?disabled=${bundled} title=${bundled ? 'Bundled libraries have no file on disk' : ''} @click=${this.#onRevealClick}>
                  <rbx-icon name="folder" size="12"></rbx-icon>
                  Reveal in Finder
                </rbx-button>
                <rbx-button variant="primary" ?disabled=${!this.library.writable} title=${this.library.writable ? '' : 'Not editable — read-only library'} @click=${this.#startEdit}>
                  Edit library
                </rbx-button>
              </div>
            `}
          </div>
        </div>
      </div>
    `;
  }

  _row(label, value) {
    return html`
      <div class="row">
        <div class="row-label">${label}</div>
        <div class="row-value">${value}</div>
      </div>
    `;
  }

  _nameRow() {
    const l = this._view;
    return this._row('Name', this._editing
      ? html`<text-input .value=${l.name} style="margin-left:-10px; --text-input-font-size: var(--fs-12)" @input-change=${this.#onNameChange}></text-input>`
      : l.name);
  }

  _colourRow() {
    const l = this._view;
    const dot = l.colour ?? this._fallbackDot;
    return this._row('Colour', this._editing
      ? html`<colour-field .value=${(l.colour ?? '888780').replace(/^#/, '')} @colour-change=${this.#onColourChange}></colour-field>`
      : html`
          <span class="colour-dot" style="background:${dot}"></span>
          <span class="mono">${l.colour ? l.colour.toUpperCase() : '—'}</span>
        `);
  }

  _descriptionRow() {
    const l = this._view;
    return html`
      <div class="row">
        <div class="row-label">Description</div>
        ${this._editing
          ? html`<textarea rows="3" .value=${l.description ?? ''} @input=${this.#onDescriptionInput}></textarea>`
          : html`<div class="row-value">${l.description || '—'}</div>`}
      </div>
    `;
  }
}

customElements.define('library-info-dialog', LibraryInfoDialog);
