import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/tag-pill.js';
import '../design-system/text-input.js';
import './model-preview.js';
import { formatFileSize, formatDateAdded, formatDimensions } from './model-format.js';
import { ModalScrimController } from '../state/modal-scrim.js';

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
 * `Art`/`BedScene` 3D preview is no longer dropped: `<model-preview>` renders the model's real
 * mesh (fetched from `app://model-mesh/<libraryId>/<modelId>`, parsed client-side into a three.js
 * `BufferGeometry`) in place of the static `modelCube` glyph, and its `mesh-loaded` event
 * (`{bounds, volume, triangleCount}`) feeds the Dimensions row below — see `#onMeshLoaded`. File
 * name and Volume are omitted from the kv-grid by product request.
 *
 * A camera icon-button floats over the preview's bottom-right corner (`.snapshot-btn`), disabled
 * under the same `!this.model.mutable` guard (and title) as the Edit button — a bundled or
 * read-only-library model can't be given a thumbnail any more than it can be renamed. Clicking it
 * calls `<model-preview>#captureSnapshot()` and emits `model-thumbnail-save`
 * `{libraryId, modelId, imageDataUrl}` for `model-library-mode.js` to write (same "this dialog
 * makes no bridge calls" convention `model-save` follows — see `#onSnapshotClick`). That's also
 * what backs real card/list thumbnails now: `model-library-mode.js`'s grid/list rows render the
 * saved PNG (`app://model-thumbnail/<libraryId>/<id>`, gated on a row's own `hasThumbnail` flag)
 * in place of the `modelCube` glyph once one has been saved — a user-driven snapshot rather than
 * the offscreen render-and-cache-every-model machinery a fully automatic thumbnail would need.
 * (Bundled models, which can't be snapshotted, ship pre-rendered thumbnails instead — see
 * `scripts/render-bundled-thumbnails.mjs`.)
 * Print history and library management are still not part of this dialog. Its "Add to project"
 * primary action is live whenever `canAddToProject` is set (a saved active project exists): it
 * emits `model-add-to-project` `{libraryId, modelId}` for `model-library-mode.js` to send, same
 * "no bridge calls here" convention as the saves above. Otherwise it stays disabled with
 * `addToProjectReason` as its title (Rule L-9's source guidance: "the app never hides an
 * unavailable action").
 */
class ModelDetailDialog extends LitElement {
  static properties = {
    /** @type {ModelSummary | null} */
    model: { type: Object },
    /** Set by model-library-mode while a save is in flight. */
    saving: { type: Boolean },
    /** Whether the active printer has a saved active project to add to; set by model-library-mode. */
    canAddToProject: { type: Boolean },
    /** The disabled "Add to project" button's title — why there's nothing to add to. */
    addToProjectReason: { type: String },
    /** Set by model-library-mode when a write is rejected; the draft is preserved regardless. */
    errorMessage: { type: String },
    _editing: { state: true },
    /** @type {{displayName: string, description: string} | null} */
    _draft: { state: true },
    /** Set from `<model-preview>`'s `mesh-loaded` event; `null` until that model's geometry has
     *  loaded. @type {import('./mesh-geometry.js').MeshBounds | null} */
    _dimensions: { state: true },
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
      position: relative;
      aspect-ratio: 1 / 1;
      background: linear-gradient(180deg, var(--thumb-from) 0%, var(--thumb-to) 100%);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-4);
    }

    .snapshot-btn {
      position: absolute;
      bottom: 8px;
      right: 8px;
      background: rgba(255, 255, 255, 0.7);
      backdrop-filter: blur(4px);
      border-radius: var(--r-sm);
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
    new ModalScrimController(this, () => !!this.model);
    this.model = null;
    this.saving = false;
    this.errorMessage = '';
    this._editing = false;
    this._draft = null;
    this._dimensions = null;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Set right when {@link #onSaveClick} dispatches `model-save`, so the very next `model`
   *  reassignment (that save's own round trip) is recognized as "the edit was submitted" and
   *  closes edit mode — as opposed to some other write (e.g. a thumbnail save while mid-edit)
   *  refreshing `model` out from under an in-progress, unsubmitted draft. Cleared on consumption
   *  in {@link #willUpdate}, and also cleared at the top of {@link #onSnapshotClick} — a snapshot
   *  click is never "I submitted my edit", which matters when a *previous* save attempt failed
   *  (failure never reassigns `model`, so without this the stale flag would wrongly close edit
   *  mode on the next unrelated same-model refresh). */
  #awaitingOwnSave = false;

  /** Reset edit state whenever `model` is reassigned. A genuinely *different* model (compared by
   *  `(libraryId, id)`, not object identity) always resets both edit state and geometry
   *  (`_dimensions`) — `<model-preview>` re-fetches on its own when `modelId` changes. A
   *  same-model refresh (`model-library-mode.js#write` always hands down a fresh object from the
   *  server response, never mutates the existing one) only resets edit state when it's *this*
   *  dialog's own save that caused it (see {@link #awaitingOwnSave}) — any other same-model write
   *  (a thumbnail save while mid-edit) must not silently discard an unsubmitted draft. Geometry
   *  is never cleared on a same-model refresh either way: the mesh hasn't changed, and
   *  `<model-preview>` won't even re-fetch it (its `libraryId`/`modelId` properties are unchanged
   *  primitives), so nothing would ever repopulate a cleared value. */
  willUpdate(changed) {
    if (changed.has('model')) {
      const previous = changed.get('model');
      const sameModel = previous && this.model
        && previous.libraryId === this.model.libraryId && previous.id === this.model.id;

      if (!sameModel) {
        this._editing = false;
        this._draft = null;
        this._dimensions = null;
      } else if (this.#awaitingOwnSave) {
        this._editing = false;
        this._draft = null;
      }
      this.#awaitingOwnSave = false;
    }
  }

  /** `<model-preview>`'s `mesh-loaded` event feeds the Dimensions row below. */
  #onMeshLoaded(e) {
    this._dimensions = e.detail.bounds;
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

  /** Captures `<model-preview>`'s current frame (see its own `captureSnapshot()` javadoc) and
   *  emits it for `model-library-mode.js` to write — this dialog makes no bridge calls of its own
   *  (Rule L-7/B-5), same convention as `#onSaveClick` below. A `null` capture (preview not yet
   *  rendered) is a silent no-op rather than an error state — the button simply does nothing
   *  useful yet, matching Rule L-9's "never hide", not "always succeeds". */
  #onSnapshotClick() {
    this.#awaitingOwnSave = false; // a snapshot click is never "I submitted my edit" — see the field's javadoc
    const imageDataUrl = this.renderRoot.querySelector('model-preview')?.captureSnapshot();
    if (!imageDataUrl) return;
    this.dispatchEvent(new CustomEvent('model-thumbnail-save', {
      detail: { libraryId: this.model.libraryId, modelId: this.model.id, imageDataUrl },
      bubbles: true,
      composed: true,
    }));
  }

  #onSaveClick() {
    if (!this._draft || !this._draft.displayName.trim()) return;
    this.#awaitingOwnSave = true;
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
              <icon-button
                class="snapshot-btn"
                variant="ghost"
                icon="camera"
                label=${this.model.mutable ? 'Save snapshot as thumbnail' : 'Not editable — open a writable library to edit models'}
                ?disabled=${this.saving || !this.model.mutable}
                @click=${this.#onSnapshotClick}
              ></icon-button>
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
                  ${this._dimensions ? this._kv('Dimensions', formatDimensions(this._dimensions)) : ''}
                  ${this._kv('Format', (this.model.format ?? '').toUpperCase())}
                  ${this._kv('File size', formatFileSize(this.model.fileSizeBytes))}
                  ${this._kv('Added', formatDateAdded(this.model.dateAdded))}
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
                <rbx-button variant="primary" ?disabled=${!this.canAddToProject || this.saving}
                  title=${this.canAddToProject ? '' : (this.addToProjectReason || 'No active project')}
                  @click=${this.#onAddToProjectClick}>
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

  #onAddToProjectClick() {
    this.dispatchEvent(new CustomEvent('model-add-to-project', {
      detail: { libraryId: this.model.libraryId, modelId: this.model.id },
      bubbles: true,
      composed: true,
    }));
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
