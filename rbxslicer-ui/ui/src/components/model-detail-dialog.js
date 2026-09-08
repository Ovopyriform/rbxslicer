import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/tag-pill.js';
import '../design-system/text-input.js';
import './model-preview.js';
import { formatFileSize, formatDateAdded, formatDimensions, formatVolume } from './model-format.js';

/** @typedef {import('../bridge/bridge-contract.js').ModelSummary} ModelSummary */
/** @typedef {import('../bridge/bridge-contract.js').ModelPatch} ModelPatch */

/**
 * Model detail dialog, with a view mode and an edit mode. Ports `Library.jsx`'s
 * `ModelDetailModal` — reuses `new-material-modal.js`'s scrim/header/body/footer shell shape (a
 * third copy of it; consolidating all three into one shared `Modal` component is its own future
 * increment, already flagged in `rbxslicer-ui/CLAUDE.md`'s component map).
 *
 * `_draft` is the only mutable buffer — {@link model} itself is never mutated (Rule L-10, Rule
 * P-1): every render reads through {@link _view} (`_draft ?? model`). This component makes **no
 * bridge calls**; it emits `model-save` `{libraryId, modelId, patch}` and `close` — the parent
 * (`model-library-mode`) owns the actual round-trip and feeds `model`/`saving`/`errorMessage`
 * back down.
 *
 * Only `displayName`/`description` are editable — categories render read-only in both modes,
 * matching the design source, which never exposes a categories editor either. The design's
 * Dimensions/Volume rows and its `Art`/`BedScene` 3D preview are no longer dropped: `<model-preview>`
 * renders the model's real mesh (fetched from `app://model-mesh/<libraryId>/<modelId>`, parsed
 * client-side into a three.js `BufferGeometry`) in place of the static `modelCube` glyph, and its
 * `mesh-loaded` event (`{bounds, volume, triangleCount}`) feeds the Dimensions/Volume rows below —
 * see `#onMeshLoaded`. What the design still has that this doesn't: real card/list thumbnails (the
 * grid and list views keep the glyph — rendering all of them needs offscreen render-and-cache
 * machinery, its own increment), print history, and library management; its "Add to project"
 * primary action renders permanently disabled for the same reason as before — no Workspace mode or
 * project bridge exists yet (Rule L-9's source guidance: "the app never hides an unavailable
 * action").
 */
class ModelDetailDialog extends LitElement {
  static properties = {
    /** @type {ModelSummary | null} */
    model: { type: Object },
    /** Set by model-library-mode while a save is in flight. */
    saving: { type: Boolean },
    /** Set by model-library-mode when a write is rejected; the draft is preserved regardless. */
    errorMessage: { type: String },
    _editing: { state: true },
    /** @type {{displayName: string, description: string} | null} */
    _draft: { state: true },
    /** Set from `<model-preview>`'s `mesh-loaded` event; `null` until that model's geometry has
     *  loaded. @type {import('./mesh-geometry.js').MeshBounds | null} */
    _dimensions: { state: true },
    /** Volume in mm³ from the same `mesh-loaded` event, or `null`. @type {number | null} */
    _volume: { state: true },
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
      width: 760px;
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

    .subtitle {
      display: flex;
      align-items: center;
      gap: 6px;
      margin-top: 4px;
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .subtitle .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      flex-shrink: 0;
    }

    .body {
      padding: 8px 24px 16px;
      overflow-y: auto;
      display: grid;
      grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr);
      gap: 18px;
    }

    .preview {
      aspect-ratio: 4 / 3;
      background: linear-gradient(180deg, var(--thumb-from) 0%, var(--thumb-to) 100%);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-4);
    }

    .fields {
      display: grid;
      gap: 14px;
      align-content: start;
    }

    .field {
      display: grid;
      gap: 2px;
    }

    .field-label {
      font-size: var(--fs-11);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps-tight);
    }

    .field-value {
      font-size: var(--fs-12);
      color: var(--text);
      padding: 6px 0;
      line-height: var(--lh-help);
    }
    .field-value.desc {
      color: var(--text-2);
    }

    textarea {
      width: 100%;
      min-height: 76px;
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
    }
    textarea:focus-visible {
      outline: none;
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }

    .tags {
      display: flex;
      gap: 4px;
      flex-wrap: wrap;
    }

    .kv-grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 12px;
      padding-top: 2px;
      border-top: var(--hairline) solid var(--border);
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
    this.model = null;
    this.saving = false;
    this.errorMessage = '';
    this._editing = false;
    this._draft = null;
    this._dimensions = null;
    this._volume = null;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Reset edit state — and any geometry from the *previous* model — whenever a different model
   *  is opened (or the dialog is closed). `<model-preview>` re-fetches on its own when `modelId`
   *  changes; this just clears the stale Dimensions/Volume rows until its next `mesh-loaded`. */
  willUpdate(changed) {
    if (changed.has('model')) {
      this._editing = false;
      this._draft = null;
      this._dimensions = null;
      this._volume = null;
    }
  }

  /** `<model-preview>`'s `mesh-loaded` event feeds the Dimensions/Volume rows below. */
  #onMeshLoaded(e) {
    this._dimensions = e.detail.bounds;
    this._volume = e.detail.volume;
  }

  updated(changed) {
    if (changed.has('model') && this.model) {
      this.renderRoot.querySelector('.dialog')?.focus();
    }
  }

  /** `_draft ?? model` — every render helper reads through this so entering edit mode needs no
   *  parallel set of edit-only helpers (Rule L-10). */
  get _view() {
    return this._draft ?? this.model;
  }

  #onKeydown(e) {
    if (this.model && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  #startEdit() {
    this._draft = { displayName: this.model.displayName, description: this.model.description ?? '' };
    this._editing = true;
  }

  #cancelEdit() {
    this._editing = false;
    this._draft = null;
  }

  #onNameChange(e) {
    this._draft = { ...this._draft, displayName: e.detail.value };
  }

  #onDescriptionInput(e) {
    this._draft = { ...this._draft, description: e.target.value };
  }

  #onSaveClick() {
    if (!this._draft || !this._draft.displayName.trim()) return;
    this.dispatchEvent(new CustomEvent('model-save', {
      detail: {
        libraryId: this.model.libraryId,
        modelId: this.model.id,
        patch: /** @type {ModelPatch} */ ({
          displayName: this._draft.displayName,
          description: this._draft.description,
        }),
      },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.model) return html``;
    const m = this._view;
    // Library identity is never part of the editable draft — always read it off the real
    // model, not `m` (`_draft` only carries `displayName`/`description`).
    const libDot = this.model.origin === 'BUNDLED' ? 'var(--text-4)' : 'var(--info)';

    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label=${m.displayName}>
          <div class="header">
            <div>
              <h2 class="title">
                <rbx-icon name="modelCube" size="13"></rbx-icon>
                ${m.displayName}
              </h2>
              <div class="subtitle">
                <span class="dot" style="background:${libDot}"></span>
                ${this.model.libraryName}
              </div>
            </div>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>

          ${this.errorMessage ? html`<div class="error">${this.errorMessage}</div>` : ''}

          <div class="body">
            <div class="preview">
              <model-preview
                .libraryId=${this.model.libraryId}
                .modelId=${this.model.id}
                @mesh-loaded=${this.#onMeshLoaded}
              ></model-preview>
            </div>
            <div class="fields">
              <div class="field">
                <span class="field-label">Name</span>
                ${this._editing
                  ? html`<text-input .value=${m.displayName} style="--text-input-font-size: var(--fs-12); margin-left: -10px" @input-change=${this.#onNameChange}></text-input>`
                  : html`<div class="field-value">${m.displayName}</div>`}
              </div>
              <div class="field">
                <span class="field-label">Description</span>
                ${this._editing
                  ? html`<textarea rows="4" .value=${m.description ?? ''} @input=${this.#onDescriptionInput}></textarea>`
                  : html`<div class="field-value desc">${m.description || 'No description.'}</div>`}
              </div>
              <div class="field">
                <span class="field-label">Categories</span>
                <div class="tags">
                  ${(this.model.categories ?? []).map((c) => html`<tag-pill>${c}</tag-pill>`)}
                </div>
              </div>
              ${!this._editing ? html`
                <div class="kv-grid">
                  ${this._kv('File', this.model.originalFileName)}
                  ${this._kv('Format', (this.model.format ?? '').toUpperCase())}
                  ${this._kv('File size', formatFileSize(this.model.fileSizeBytes))}
                  ${this._kv('Added', formatDateAdded(this.model.dateAdded))}
                  ${this._dimensions ? this._kv('Dimensions', formatDimensions(this._dimensions)) : ''}
                  ${this._volume != null ? this._kv('Volume', formatVolume(this._volume)) : ''}
                </div>
              ` : ''}
            </div>
          </div>

          <div class="footer">
            ${this._editing ? html`
              <span></span>
              <div class="footer-actions">
                <rbx-button variant="outlined" @click=${this.#cancelEdit}>Cancel</rbx-button>
                <rbx-button variant="primary" ?disabled=${this.saving || !this._draft.displayName.trim()} @click=${this.#onSaveClick}>
                  ${this.saving ? 'Saving…' : 'Save changes'}
                </rbx-button>
              </div>
            ` : html`
              <rbx-button variant="outlined" @click=${this.#close}>Close</rbx-button>
              <div class="footer-actions">
                <rbx-button variant="outlined" ?disabled=${!this.model.mutable} title=${this.model.mutable ? '' : 'Not editable — open a writable library to edit models'} @click=${this.#startEdit}>
                  <rbx-icon name="pencil" size="11"></rbx-icon>
                  Edit
                </rbx-button>
                <rbx-button variant="primary" disabled title="Not available yet">
                  <rbx-icon name="plus" size="11"></rbx-icon>
                  Add to project
                </rbx-button>
              </div>
            `}
          </div>
        </div>
      </div>
    `;
  }

  _kv(label, value) {
    return html`
      <div class="field">
        <span class="field-label">${label}</span>
        <div class="field-value">${value}</div>
      </div>
    `;
  }
}

customElements.define('model-detail-dialog', ModelDetailDialog);
