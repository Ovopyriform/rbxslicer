import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import '../design-system/rbx-icon.js';
import '../design-system/rbx-button.js';
import '../design-system/segmented-control.js';
import '../design-system/tag-pill.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';
import './model-card.js';
import './model-detail-dialog.js';
import './library-info-dialog.js';
import './add-model-library-modal.js';
import './add-library-modal.js';
import { formatFileSize, formatDateAdded } from './model-format.js';
import { thumbnailUrl } from './mesh-geometry.js';
import { cssColour } from '../design-system/css-colour.js';

/** @typedef {import('../bridge/bridge-contract.js').ModelLibrarySummary} ModelLibrarySummary */
/** @typedef {import('../bridge/bridge-contract.js').ModelSummary} ModelSummary */

const SORTS = ['Name', 'Date added', 'Size', 'Library'];

/**
 * The Library mode: every model across every open `.rbxmlib` library, fetched once from Java via
 * {@link bridge.getModelLibraries} and rendered as a grid or list, with search, faceting and sort
 * all done client-side (Rule B-5 — Java marshals data, the UI filters it). Ports the design
 * system's `LibraryScreen` (`ui_kits/rbxslicer/Library.jsx`).
 *
 * `_filter` selects a single facet at a time (`'all'`, `'fav'`, `'lib:<id>'`, `'cat:<name>'`),
 * following `materials-mode.js`'s established convention — a model belongs to exactly one
 * library, so that facet is naturally exclusive; categories are multi-valued in the data, but the
 * sidebar still lets only one be selected at a time, matching the design's own single-select
 * "By tag" facet.
 *
 * Model identity is a `(libraryId, id)` pair, not a single id — a model id is only unique within
 * its own library. Every lookup, every write, and `_selected`'s re-pointing after a write all
 * carry both.
 *
 * "Add library" and "Add model" are both wired. "Add library" (`#onAddLibraryClick`) opens
 * `<add-library-modal>` to ask "Create new library" or "Open existing library" first — there is no
 * design-source component for this chooser (net-new capability, same footing as
 * `CMD_OPEN_EXTERNAL_URL`). Choosing open (`#openLibrary`/`bridge.openLibrary`) pops a native file
 * chooser restricted to `.rbxmlib` files (`AppBridge#handleOpenLibrary`) and opens the selection as
 * a user library via `ModelLibraryManager#openLibrary`; choosing create (`#createLibrary`/
 * `bridge.createLibrary`) pops a native SAVE-mode chooser (`AppBridge#handleCreateLibrary`) and
 * creates a new empty library named from the typed filename via `ModelLibraryManager#createLibrary`.
 * Both share `_addLibraryError`, and both select the new library in the sidebar afterward
 * (`#applyLibraryState` points `_filter` at `lib:<id>`) — the response's `libraryId` field names
 * it regardless of whether it also became `ModelLibraryManager`'s *active* library, a related but
 * separate notion (`register()` only auto-activates when nothing else is active). The File menu's
 * "New library…"/"Open library…" items reach the same two native dialogs, but pop them *before*
 * navigating here — `app-shell.js#openLibrary` calls `bridge.createLibrary`/`bridge.openLibrary`
 * itself, switches to Library mode only on success (so a cancelled dialog never navigates away
 * from wherever the user was), then hands the result to {@link applyOpenedLibrary} (or a failure
 * to {@link showAddLibraryError}) once this mode is mounted. "Add model" (`#onAddModelClick`/`#addModel`/
 * `bridge.addModel`) is enabled whenever at least one open library is writable: with exactly one,
 * it's targeted directly; with more than one, `<add-model-library-modal>` asks which one first
 * (a plain `<select>`, not a ported `Select` component — the same documented value≠label
 * exception `new-material-modal.js`'s copy-from picker uses). Either way, a native file chooser
 * restricted to `.stl`/`.obj`/`.step`/`.stp` (`AppBridge#handleAddModel`, `ModelLibrary#addModel`'s own
 * supported-format guard as defense in depth) picks the file, imported with a blank description —
 * editable afterward via the existing detail-dialog save flow, matching
 * `ModelLibraryTestApp`'s own "Add to selected…" debug action. A cancelled dialog, for either
 * action, is a silent no-op, matching the design's own dismiss-without-error convention. Library
 * **info** and **eject** are also ported: each "By library" row exposes hover-revealed `infoCircle`/`close` (the project rows' "x") actions
 * (`SidebarItem.jsx`'s `actions` prop — see `_renderItem`), and info opens `<library-info-dialog>`
 * (`Library.jsx`'s `LibraryInfoModal`). Eject calls `bridge.closeLibrary` directly, no confirm —
 * non-destructive (the archive file is untouched; for a user library, only the open set and the
 * persisted registry row are dropped). A bundled library can be ejected too — it persists a
 * "don't reopen this one" preference on the Java side (`ModelLibraryManager#closeLibrary`) and
 * disappears from the sidebar for the rest of the session; there is no re-add affordance in this
 * UI yet, so ejecting one is currently one-way from the user's perspective (Rule L-9: the row's
 * eject action itself is never disabled, matching the design's own always-enabled trailing action).
 */
class ModelLibraryMode extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    /** @type {ModelLibrarySummary[]} */
    _libraries: { state: true },
    /** @type {ModelSummary[]} */
    _models: { state: true },
    _activeLibraryId: { state: true },
    _status: { state: true }, // 'loading' | 'ok' | 'error'
    _errorMessage: { state: true },
    _query: { state: true },
    _filter: { state: true },
    _view: { state: true }, // 'grid' | 'list'
    _sort: { state: true },
    /** @type {ModelSummary | null} */
    _selected: { state: true },
    _saving: { state: true },
    _writeError: { state: true },
    _favouriteError: { state: true },
    /** Library id whose info dialog is open, or `null`. */
    _libraryInfo: { state: true },
    _addLibraryModalOpen: { state: true },
    _addLibraryError: { state: true },
    _librarySaving: { state: true },
    _libraryWriteError: { state: true },
    _addModelPickerOpen: { state: true },
    /** @type {ModelLibrarySummary[]} */
    _addModelPickerLibraries: { state: true },
    _addModelError: { state: true },
  };

  static styles = css`
    :host {
      flex: 1;
      display: grid;
      grid-template-columns: var(--w-sidebar) 1fr;
      overflow: hidden;
      min-height: 0;
      background: var(--surface);
    }

    .sidebar {
      border-right: var(--hairline) solid var(--border);
      background: var(--surface);
      display: flex;
      flex-direction: column;
      min-height: 0;
      overflow: hidden;
    }

    .sidebar-scroll {
      flex: 1;
      min-height: 0;
      overflow-y: auto;
    }

    .sidebar-footer {
      flex-shrink: 0;
      padding: var(--sp-4);
      border-top: var(--hairline) solid var(--border);
      display: grid;
      gap: var(--sp-3);
    }
    .sidebar-footer rbx-button {
      width: 100%;
    }
    .sidebar-footer .footer-error {
      font-size: var(--fs-12);
      color: var(--danger);
    }

    .search {
      display: flex;
      align-items: center;
      gap: var(--sp-3);
      margin: var(--sp-6) var(--sp-4) 0;
      padding: var(--sp-3) var(--sp-5);
      background: var(--surface-2);
      border-radius: var(--r-md);
      color: var(--text-3);
    }

    .search input {
      flex: 1;
      min-width: 0;
      border: none;
      background: none;
      outline: none;
      font: inherit;
      font-size: var(--fs-12);
      color: var(--text);
    }

    .block {
      padding: var(--sp-6) var(--sp-4) var(--sp-4);
      border-bottom: var(--hairline) solid var(--border);
    }

    .block-title {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
      padding: var(--sp-2) var(--sp-5) var(--sp-4);
    }

    .item {
      display: flex;
      align-items: center;
      gap: var(--sp-4);
      padding: var(--sp-3) var(--sp-5);
      font-size: var(--fs-12);
      border-radius: var(--r-sm);
      cursor: pointer;
      user-select: none;
      color: var(--text-2);
    }
    .item:hover {
      background: var(--surface-2);
      color: var(--text);
    }
    .item.active {
      background: var(--surface-2);
      color: var(--text);
      font-weight: var(--fw-medium);
    }

    .item .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      flex-shrink: 0;
    }

    .item .label {
      flex: 1;
      min-width: 0;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    /* Trailing slot: a count by default, swapped for hover/focus-revealed action buttons when
       the row has any (the "By library" facet only) — SidebarItem.jsx's own composition. Both
       are kept in the DOM and toggled via opacity (not display), so the actions stay reachable
       by Tab even before they're visually revealed (Rule A-4). */
    .item .trailing {
      position: relative;
      display: flex;
      align-items: center;
      justify-content: flex-end;
      gap: 2px;
      flex-shrink: 0;
      min-width: 42px;
      height: 14px;
      margin-right: -4px;
    }

    .item .count {
      font-size: var(--fs-11);
      color: var(--text-4);
    }
    .item.active .count {
      color: var(--text-3);
    }
    .item:hover .count,
    .item:focus-within .count {
      opacity: 0;
    }

    .item .actions {
      position: absolute;
      inset: 0;
      display: flex;
      align-items: center;
      justify-content: flex-end;
      gap: 2px;
      opacity: 0;
      pointer-events: none;
    }
    .item:hover .actions,
    .item:focus-within .actions {
      opacity: 1;
      pointer-events: auto;
    }

    .item-action {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 20px;
      height: 20px;
      flex-shrink: 0;
      border-radius: var(--r-sm);
      cursor: pointer;
      color: var(--text-3);
    }
    .item-action:hover {
      background: var(--surface-3);
      color: var(--text);
    }
    .item-action:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .item-action[aria-disabled='true'] {
      opacity: 0.4;
      cursor: default;
    }

    .main {
      display: flex;
      flex-direction: column;
      overflow: hidden;
      min-width: 0;
    }

    .toolbar {
      display: flex;
      align-items: center;
      gap: var(--sp-6);
      padding: var(--sp-6) var(--sp-9);
      border-bottom: var(--hairline) solid var(--border);
      flex-shrink: 0;
    }

    .toolbar h2 {
      font-size: var(--fs-16);
      font-weight: var(--fw-medium);
      margin: 0;
      color: var(--text);
    }

    .toolbar .meta {
      font-size: var(--fs-12);
      color: var(--text-3);
    }

    .toolbar .fav-error {
      font-size: var(--fs-12);
      color: var(--danger);
    }

    .toolbar .spacer {
      flex: 1;
    }

    .toolbar select {
      ${nativeSelectBase}
      padding: 5px 10px;
    }

    .content {
      flex: 1;
      overflow-y: auto;
      padding: var(--sp-9);
    }

    .grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
      gap: var(--sp-7);
    }

    .card-thumb {
      width: 100%;
      height: 100%;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-4);
    }
    .card-thumb img {
      width: 100%;
      height: 100%;
      object-fit: cover;
      display: block;
    }

    .lib-chip {
      position: absolute;
      top: 6px;
      left: 6px;
      display: inline-flex;
      align-items: center;
      gap: 5px;
      padding: 2px 6px;
      border-radius: var(--r-sm);
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      font-size: var(--fs-11);
      color: var(--text-3);
      white-space: nowrap;
      max-width: calc(100% - 12px);
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .lib-chip .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      flex-shrink: 0;
    }

    table {
      width: 100%;
      border-collapse: collapse;
      font-size: var(--fs-12);
    }

    th {
      text-align: left;
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      padding: var(--sp-4) var(--sp-6);
      border-bottom: var(--hairline) solid var(--border);
    }

    tbody tr {
      cursor: pointer;
    }
    tbody tr:hover {
      background: var(--surface-2);
    }

    td {
      padding: var(--sp-6);
      border-bottom: var(--hairline) solid var(--border);
      vertical-align: middle;
    }

    .row-thumb {
      width: 36px;
      height: 36px;
      background: var(--surface-2);
      border-radius: var(--r-sm);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-4);
      overflow: hidden;
    }
    .row-thumb img {
      width: 100%;
      height: 100%;
      object-fit: cover;
      display: block;
    }

    .name {
      font-weight: var(--fw-medium);
      color: var(--text);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .row-tags {
      display: flex;
      gap: 4px;
      flex-wrap: wrap;
    }

    .state {
      flex: 1;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-3);
      font-size: var(--fs-12);
    }
    .state.error {
      color: var(--danger);
    }

    .fav-th {
      width: 46px;
    }

    .fav-cell {
      text-align: right;
      width: 34px;
    }

    .fav {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 22px;
      height: 22px;
      border-radius: var(--r-sm);
      cursor: pointer;
      color: var(--text-4);
    }
    tbody tr:hover .fav {
      color: var(--text-3);
    }
    .fav.on,
    tbody tr:hover .fav.on {
      color: var(--brand);
    }
    .fav:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
  `;

  /** Debounce timer id for {@link #onSearchInput} — see that method's own javadoc. */
  #searchDebounceId = null;

  /** Applies a refreshed {@link import('../bridge/bridge-contract.js').ModelLibraryState}'s three
   *  shared fields — the common replacement every read/write below does after a successful bridge
   *  round trip. Callers layer their own additional bookkeeping (status, `_selected`, `_filter`,
   *  error state) around this. */
  #setLibraryState(state) {
    this._libraries = state.libraries;
    this._models = state.models;
    this._activeLibraryId = state.activeLibraryId;
  }

  constructor() {
    super();
    this._libraries = /** @type {ModelLibrarySummary[]} */ ([]);
    this._models = /** @type {ModelSummary[]} */ ([]);
    this._activeLibraryId = null;
    this._status = 'loading';
    this._errorMessage = '';
    this._query = '';
    this._filter = 'all';
    this._view = 'grid';
    this._sort = 'Name';
    this._selected = null;
    this._saving = false;
    this._writeError = '';
    this._favouriteError = '';
    this._libraryInfo = null;
    this._addLibraryModalOpen = false;
    this._addLibraryError = '';
    this._librarySaving = false;
    this._libraryWriteError = '';
    this._addModelPickerOpen = false;
    this._addModelPickerLibraries = /** @type {ModelLibrarySummary[]} */ ([]);
    this._addModelError = '';
  }

  connectedCallback() {
    super.connectedCallback();
    this._load();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    clearTimeout(this.#searchDebounceId);
  }

  async _load() {
    this._status = 'loading';
    try {
      const state = await bridge.getModelLibraries();
      this.#setLibraryState(state);
      this._status = 'ok';
    } catch (err) {
      console.error('getModelLibraries failed:', err);
      // In dev mode (Vite server, no live Java), degrade gracefully — mirrors
      // materials-mode.js's own handshake/load fallback, deliberately not extended to writes.
      if (window.location.hostname === 'localhost') {
        console.info('Running without live Java backend — model library will be empty');
        this._libraries = [];
        this._models = [];
        this._activeLibraryId = null;
        this._status = 'ok';
        return;
      }
      this._errorMessage = err.message;
      this._status = 'error';
    }
  }

  // ── Search + facets (client-side; Java only marshals the raw set) ────────

  get _searched() {
    const q = this._query.trim().toLowerCase();
    if (!q) return this._models;
    return this._models.filter((m) => {
      const haystack = [m.displayName, m.originalFileName, m.description, m.libraryName, ...m.categories]
        .filter(Boolean)
        .join(' ')
        .toLowerCase();
      return haystack.includes(q);
    });
  }

  /** Applies `_filter` to an already-searched row set. */
  _filterRows(rows) {
    if (this._filter === 'all') return rows;
    if (this._filter === 'fav') return rows.filter((m) => m.favourite);
    const [facet, value] = this._filter.split(':');
    if (facet === 'lib') return rows.filter((m) => m.libraryId === value);
    if (facet === 'cat') return rows.filter((m) => m.categories.includes(value));
    return rows;
  }

  /** Applies `_sort` to an already-filtered row set. */
  _sortRows(rows) {
    const sorted = [...rows];
    switch (this._sort) {
      case 'Date added':
        sorted.sort((a, b) => b.dateAdded.localeCompare(a.dateAdded));
        break;
      case 'Size':
        sorted.sort((a, b) => b.fileSizeBytes - a.fileSizeBytes);
        break;
      case 'Library':
        sorted.sort((a, b) => a.libraryName.localeCompare(b.libraryName) || a.displayName.localeCompare(b.displayName));
        break;
      default:
        sorted.sort((a, b) => a.displayName.localeCompare(b.displayName));
    }
    return sorted;
  }

  /** Distinct category values (a model may carry several) from a row set, each with a count. */
  _categoryCounts(rows) {
    const counts = new Map();
    for (const m of rows) {
      for (const category of m.categories) {
        counts.set(category, (counts.get(category) || 0) + 1);
      }
    }
    return [...counts.entries()].sort(([a], [b]) => a.localeCompare(b));
  }

  /** Debounces the reactive `_query` update (not the native `<input>`'s own DOM value, which the
   *  browser already reflects live) — every keystroke otherwise re-ran the full search/facet/sort
   *  pipeline synchronously in the render path. Safe with the `.value=${this._query}` binding on
   *  the input: `_query` doesn't change (so Lit schedules no render) until the debounce fires, at
   *  which point `.value` is set to what the DOM already has — a harmless no-op, never fighting
   *  the user's live typing. */
  #onSearchInput(e) {
    const value = e.target.value;
    clearTimeout(this.#searchDebounceId);
    this.#searchDebounceId = setTimeout(() => { this._query = value; }, 180);
  }

  #onSortChange(e) {
    this._sort = e.target.value;
  }

  #onViewChange(e) {
    this._view = e.detail.value;
  }

  #selectFilter(filter) {
    this._filter = filter;
  }

  #openDetail(model) {
    this._selected = model;
  }

  #closeDetail() {
    this._selected = null;
    this._writeError = '';
  }

  // ── Writes (the dialog makes no bridge calls itself — Rule B-5/L-7) ──────

  /**
   * Runs one model write (`fn`, which must resolve to a {@link import('../bridge/bridge-contract.js').ModelLibraryState}),
   * replacing `_libraries`/`_models`/`_activeLibraryId` with the refreshed state and re-pointing
   * `_selected` at the row matching `(libraryId, modelId)` (or `null` if it's gone) — same
   * `find(...) ?? null` shape as `materials-mode.js#write`.
   *
   * On failure the draft is not discarded — `_writeError` is shown inline in the dialog, which
   * stays open and mid-edit (Rule P-1). This is why `_load()`'s dev-mode fallback deliberately
   * does not extend here either.
   */
  async #write(fn, libraryId, modelId) {
    this._saving = true;
    this._writeError = '';
    try {
      const state = await fn();
      this.#setLibraryState(state);
      this._selected = state.models.find((m) => m.libraryId === libraryId && m.id === modelId) ?? null;
      return true;
    } catch (err) {
      console.error('model write failed:', err);
      this._writeError = err.message;
      return false;
    } finally {
      this._saving = false;
    }
  }

  #onModelSave(e) {
    const { libraryId, modelId, patch } = e.detail;
    this.#write(() => bridge.saveModel(libraryId, modelId, patch), libraryId, modelId);
  }

  /** The detail dialog's "Add to project": adds the model to the active project, then returns to
   *  Workspace (`navigate`) so the user sees it on the bed. A failure stays in the dialog. */
  async #onModelAddToProject(e) {
    const { libraryId, modelId } = e.detail;
    this._saving = true;
    this._writeError = '';
    try {
      await bridge.addLibraryModelToProject(libraryId, modelId);
      this.#closeDetail();
      this.dispatchEvent(new CustomEvent('navigate', { detail: { mode: 'workspace' }, bubbles: true, composed: true }));
    } catch (err) {
      console.error('addLibraryModelToProject failed:', err);
      this._writeError = err.message;
    } finally {
      this._saving = false;
    }
  }

  #onModelThumbnailSave(e) {
    const { libraryId, modelId, imageDataUrl } = e.detail;
    this.#write(() => bridge.saveModelThumbnail(libraryId, modelId, imageDataUrl), libraryId, modelId);
  }

  /** `thumbnailUrl` plus the server-sourced `thumbnailVersion` cache-buster (see its own JSDoc in
   *  `bridge-contract.js`'s `ModelSummary` typedef) — arrives as part of the same `_models` state
   *  a save's own render already reads, so a replaced thumbnail's `<img>` reloads correctly with
   *  no client-side version tracking needed. */
  #thumbnailSrc(m) {
    const url = thumbnailUrl(m.libraryId, m.id);
    return m.thumbnailVersion ? `${url}?v=${encodeURIComponent(m.thumbnailVersion)}` : url;
  }

  // ── Library info + eject — deliberately not #write(): a library write must never touch
  // `_selected`, which is a model, not a library (mirrors the favourite toggle's own carve-out
  // above) ─────────────────────────────────────────────────────────────────────────────────────

  #openLibraryInfo(libraryId) {
    this._libraryInfo = libraryId;
  }

  #closeLibraryInfo() {
    this._libraryInfo = null;
    this._libraryWriteError = '';
  }

  /**
   * Runs one library write (`fn`, resolving to a {@link import('../bridge/bridge-contract.js').ModelLibraryState}),
   * replacing `_libraries`/`_models`/`_activeLibraryId` with the refreshed state. Shared by a
   * dialog save and a sidebar eject — an eject's failure sets `_libraryWriteError` same as a
   * save's would, but nothing renders it unless the info dialog for that library happens to be
   * open; eject failing at all should be rare (both bundled and user libraries can now be
   * closed — see `#ejectLibrary`).
   */
  async #writeLibrary(fn) {
    this._librarySaving = true;
    this._libraryWriteError = '';
    try {
      const state = await fn();
      this.#setLibraryState(state);
      return true;
    } catch (err) {
      console.error('library write failed:', err);
      this._libraryWriteError = err.message;
      return false;
    } finally {
      this._librarySaving = false;
    }
  }

  #onLibrarySave(e) {
    const { libraryId, patch } = e.detail;
    this.#writeLibrary(() => bridge.saveLibrary(libraryId, patch));
  }

  /** Fire-and-forget — reveal has no effect on `ModelLibraryState`, so there is nothing to await
   *  the dialog's busy state for; a failure (e.g. no supported file manager) is logged only. */
  #onLibraryReveal(e) {
    bridge.revealLibrary(e.detail.libraryId).catch((err) => console.error('revealLibrary failed:', err));
  }

  /** No confirm (Rule matches the design source exactly) — closing is non-destructive: for a user
   *  library, the `.rbxmlib` file is untouched, only the open set and the persisted registry row
   *  are dropped; for a bundled library, nothing is deleted either — the Java side just persists a
   *  "don't reopen this one" preference (see `ModelLibraryManager#closeLibrary`), so it stays out
   *  of the sidebar until that preference is flipped back and the app relaunched. */
  async #ejectLibrary(libraryId) {
    const wasFilteredOnThisLibrary = this._filter === `lib:${libraryId}`;
    const ok = await this.#writeLibrary(() => bridge.closeLibrary(libraryId));
    if (!ok) return;
    if (this._libraryInfo === libraryId) this._libraryInfo = null;
    if (wasFilteredOnThisLibrary) this._filter = 'all';
  }

  /**
   * "Add library" click: opens `<add-library-modal>` to ask create-vs-open first, rather than
   * popping a native chooser directly (unlike "Add model", there is no single-writable-library
   * shortcut here — the choice is always ambiguous until the user picks a mode).
   */
  #onAddLibraryClick() {
    this._addLibraryError = '';
    this._addLibraryModalOpen = true;
  }

  #onAddLibraryClose() {
    this._addLibraryModalOpen = false;
  }

  #onLibrarySourceChosen(e) {
    this._addLibraryModalOpen = false;
    if (e.detail.mode === 'create') this.#createLibrary();
    else this.#openLibrary();
  }

  /**
   * Entry point for the File menu's "New library…"/"Open library…" items — `app-shell.js#openLibrary`
   * pops the native dialog itself (so navigation to Library mode only happens after it succeeds,
   * not before) and, once this mode is mounted, hands the resulting state here. Selects the new
   * library the same way `#openLibrary`/`#createLibrary` do for the in-mode "Add library" flow.
   *
   * @param {import('../bridge/bridge-contract.js').ModelLibraryState} state
   * @param {string} libraryId
   */
  applyOpenedLibrary(state, libraryId) {
    this._addLibraryError = '';
    this.#applyLibraryState(state, libraryId);
  }

  /**
   * Surfaces an error from the File menu's create/open flow in the same footer slot the in-mode
   * "Add library" flow uses — `app-shell.js#openLibrary` calls this when its own bridge call
   * (popped before navigating here) fails with something other than a cancelled dialog.
   */
  showAddLibraryError(message) {
    this._addLibraryError = message;
  }

  /**
   * Pops a native file chooser restricted to `.rbxmlib` files (`AppBridge#handleOpenLibrary`) and,
   * on a selection, opens it as a user library. A cancelled dialog rejects with message
   * 'cancelled' — treated as a silent no-op, not an error (Rule matches the design's own
   * dismiss-without-error convention for other file/folder pickers). Deliberately not
   * `#writeLibrary()`: that helper's `_libraryWriteError` only renders inside the (not-yet-open)
   * info dialog, which has nothing to do with this sidebar-footer action.
   */
  async #openLibrary() {
    this._addLibraryError = '';
    try {
      const state = await bridge.openLibrary();
      this.#applyLibraryState(state, state.libraryId);
    } catch (err) {
      if (err.message === 'cancelled') return;
      console.error('openLibrary failed:', err);
      this._addLibraryError = err.message;
    }
  }

  /**
   * Pops a native SAVE-mode file chooser (`AppBridge#handleCreateLibrary`) and, on a typed name,
   * creates a new empty library there. Same cancelled-is-silent-no-op and error-field convention
   * as `#openLibrary` — they share `_addLibraryError` since only one of the two can ever be
   * in flight (the modal that picks between them is modal itself).
   */
  async #createLibrary() {
    this._addLibraryError = '';
    try {
      const state = await bridge.createLibrary();
      this.#applyLibraryState(state, state.libraryId);
    } catch (err) {
      if (err.message === 'cancelled') return;
      console.error('createLibrary failed:', err);
      this._addLibraryError = err.message;
    }
  }

  /**
   * Replaces `_libraries`/`_models`/`_activeLibraryId` with a fresh `ModelLibraryState` and, when
   * `selectLibraryId` is given, points the sidebar's "By library" facet at it — opening or
   * creating a library always selects it in the library view. Shared by `#openLibrary`/
   * `#createLibrary` (this mode's own bridge calls) and {@link applyOpenedLibrary} (state handed
   * off from `app-shell.js#openLibrary`'s own bridge call).
   */
  #applyLibraryState(state, selectLibraryId) {
    this.#setLibraryState(state);
    if (selectLibraryId) this._filter = `lib:${selectLibraryId}`;
  }

  /**
   * "Add model" click: targets the sole writable library directly, or opens
   * `<add-model-library-modal>` to ask when there's more than one. The button itself is disabled
   * when there are none (Rule L-9), so an empty set here shouldn't happen — guarded anyway.
   */
  #onAddModelClick() {
    const writable = this._libraries.filter((l) => l.writable);
    if (writable.length === 0) return;
    if (writable.length === 1) {
      this.#addModel(writable[0].id);
      return;
    }
    this._addModelPickerLibraries = writable;
    this._addModelPickerOpen = true;
  }

  /**
   * Pops a native file chooser restricted to `.stl`/`.obj`/`.step`/`.stp` files (`AppBridge#handleAddModel`) and,
   * on a selection, imports it into `libraryId`. A cancelled dialog rejects with message
   * 'cancelled' — treated as a silent no-op, same as `#openLibrary`.
   */
  async #addModel(libraryId) {
    this._addModelError = '';
    try {
      const state = await bridge.addModel(libraryId);
      this.#setLibraryState(state);
    } catch (err) {
      if (err.message === 'cancelled') return;
      console.error('addModel failed:', err);
      this._addModelError = err.message;
    }
  }

  #onAddModelLibraryChosen(e) {
    this._addModelPickerOpen = false;
    this.#addModel(e.detail.libraryId);
  }

  // ── Favourite toggle — not a #write() call: unlike a save, it must never open the detail
  // dialog when it's closed, and must never disable an already-open one via `_saving` ──────────

  async #onToggleFavourite(e, m) {
    e.stopPropagation(); // the card/row itself opens the detail dialog on click
    this._favouriteError = '';
    try {
      const state = await bridge.setModelFavourite(m.libraryId, m.id, !m.favourite);
      this.#setLibraryState(state);
      if (this._selected) {
        this._selected = state.models
          .find((x) => x.libraryId === this._selected.libraryId && x.id === this._selected.id) ?? null;
      }
    } catch (err) {
      console.error('setModelFavourite failed:', err);
      this._favouriteError = err.message;
    }
  }

  // ── Rendering ─────────────────────────────────────────────────────────────

  render() {
    if (this._status === 'loading') return html`<div class="state">Loading models…</div>`;
    if (this._status === 'error')
      return html`<div class="state error">Could not load models: ${this._errorMessage}</div>`;

    const searched = this._searched;
    const rows = this._sortRows(this._filterRows(searched));
    return html`
      <div class="sidebar">
        <div class="sidebar-scroll">
          <div class="search">
            <rbx-icon name="search" size="12"></rbx-icon>
            <input
              type="text"
              placeholder="Search all libraries…"
              .value=${this._query}
              @input=${this.#onSearchInput}
            />
          </div>
          <div class="block">
            ${this._renderItem('all', null, 'All models', searched.length, 'grid')}
            ${this._renderItem('fav', null, 'Favourites', searched.filter((m) => m.favourite).length, 'star')}
          </div>
          <div class="block">
            <div class="block-title">By library</div>
            ${this._libraries.map((lib) => this._renderItem(
              `lib:${lib.id}`,
              this._libraryDotColour(lib),
              lib.name,
              searched.filter((m) => m.libraryId === lib.id).length,
              null,
              [
                { icon: 'infoCircle', title: 'Library info', onClick: () => this.#openLibraryInfo(lib.id) },
                { icon: 'close', title: 'Close library', onClick: () => this.#ejectLibrary(lib.id) },
              ],
            ))}
          </div>
          <div class="block">
            <div class="block-title">By category</div>
            ${this._categoryCounts(searched).map(([category, count]) =>
              this._renderItem(`cat:${category}`, null, category, count))}
          </div>
        </div>
        <div class="sidebar-footer">
          <rbx-button
            variant="outlined"
            ?disabled=${!this._libraries.some((l) => l.writable)}
            title=${this._libraries.some((l) => l.writable) ? '' : 'No writable library open'}
            @click=${this.#onAddModelClick}
          >
            <rbx-icon name="plus" size="12"></rbx-icon>
            Add model
          </rbx-button>
          ${this._addModelError ? html`<div class="footer-error">${this._addModelError}</div>` : null}
          <rbx-button variant="outlined" @click=${this.#onAddLibraryClick}>
            <rbx-icon name="folder" size="12"></rbx-icon>
            Add library
          </rbx-button>
          ${this._addLibraryError ? html`<div class="footer-error">${this._addLibraryError}</div>` : null}
        </div>
      </div>
      <div class="main">
        <div class="toolbar">
          <h2>${this._filterTitle()}</h2>
          <span class="meta">${this._metaLabel(rows)}</span>
          ${this._favouriteError ? html`<span class="fav-error">${this._favouriteError}</span>` : null}
          <div class="spacer"></div>
          <rbx-segmented-control
            .options=${[{ value: 'grid', icon: 'grid', label: 'Grid' }, { value: 'list', icon: 'list', label: 'List' }]}
            .value=${this._view}
            @sc-change=${this.#onViewChange}
          ></rbx-segmented-control>
          <select .value=${this._sort} @change=${this.#onSortChange}>
            ${SORTS.map((s) => html`<option value=${s}>Sort: ${s}</option>`)}
          </select>
        </div>
        <div class="content">
          ${rows.length === 0
            ? html`<div class="state">No models match.</div>`
            : this._view === 'grid' ? this._renderGrid(rows) : this._renderList(rows)}
        </div>
      </div>
      <model-detail-dialog
        .model=${this._selected}
        ?saving=${this._saving}
        .canAddToProject=${(this.appState.state.projects ?? []).some((p) => p.active && p.state === 'saved')}
        .addToProjectReason=${"No active project — select or create one in Workspace"}
        .errorMessage=${this._writeError}
        @close=${this.#closeDetail}
        @model-add-to-project=${this.#onModelAddToProject}
        @model-save=${this.#onModelSave}
        @model-thumbnail-save=${this.#onModelThumbnailSave}
      ></model-detail-dialog>
      <library-info-dialog
        .library=${this._libraryOf(this._libraryInfo) ?? null}
        ?saving=${this._librarySaving}
        .errorMessage=${this._libraryWriteError}
        @close=${this.#closeLibraryInfo}
        @library-save=${this.#onLibrarySave}
        @library-reveal=${this.#onLibraryReveal}
      ></library-info-dialog>
      <add-model-library-modal
        ?open=${this._addModelPickerOpen}
        .libraries=${this._addModelPickerLibraries}
        @close=${() => { this._addModelPickerOpen = false; }}
        @library-chosen=${this.#onAddModelLibraryChosen}
      ></add-model-library-modal>
      <add-library-modal
        ?open=${this._addLibraryModalOpen}
        @close=${this.#onAddLibraryClose}
        @library-source-chosen=${this.#onLibrarySourceChosen}
      ></add-library-modal>
    `;
  }

  /**
   * `actions` (optional) — trailing hover/focus-revealed buttons that replace the count, per
   * `SidebarItem.jsx`'s own `actions` prop (only the "By library" facet uses this so far). Each
   * entry is `{icon, title, onClick, disabled}`; `disabled` renders the button inert with its
   * `title` explaining why, rather than hiding it (Rule L-9).
   */
  _renderItem(id, dot, label, count, icon, actions) {
    return html`
      <div class=${classMap({ item: true, active: id === this._filter })} @click=${() => this.#selectFilter(id)}>
        ${icon ? html`<rbx-icon name=${icon} size="12"></rbx-icon>` : null}
        ${dot ? html`<span class="dot" style="background:${dot}"></span>` : null}
        <span class="label">${label}</span>
        <span class="trailing">
          <span class="count">${count}</span>
          ${actions ? html`
            <span class="actions">
              ${actions.map((a) => html`
                <span
                  class="item-action"
                  role="button"
                  tabindex="0"
                  aria-disabled=${a.disabled ? 'true' : 'false'}
                  title=${a.title ?? ''}
                  @click=${(e) => this.#onItemAction(e, a)}
                  @keydown=${(e) => this.#onItemActionKeydown(e, a)}
                >
                  <rbx-icon name=${a.icon} size="12"></rbx-icon>
                </span>
              `)}
            </span>
          ` : null}
        </span>
      </div>
    `;
  }

  #onItemAction(e, action) {
    e.stopPropagation(); // the row itself selects the facet on click
    if (action.disabled) return;
    action.onClick();
  }

  #onItemActionKeydown(e, action) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault(); // Space must not also scroll the sidebar
    e.stopPropagation();
    if (action.disabled) return;
    action.onClick();
  }

  _libraryOf(libraryId) {
    return this._libraries.find((l) => l.id === libraryId);
  }

  /** A library's own manifest `colour` when set, falling back to the old fixed
   *  bundled/user distinction otherwise — so a library with no colour ever set (every user
   *  library, until the info dialog's Edit is used) looks exactly as it did before this field
   *  existed. */
  _libraryDotColour(lib) {
    return cssColour(lib.colour, lib.origin === 'BUNDLED' ? 'var(--text-4)' : 'var(--info)');
  }

  _renderGrid(rows) {
    return html`
      <div class="grid">
        ${rows.map((m) => html`
          <model-card
            name=${m.displayName}
            meta=${`${formatFileSize(m.fileSizeBytes)} · ${formatDateAdded(m.dateAdded)}`}
            .tags=${m.categories}
            ?favorite=${m.favourite}
            @card-click=${() => this.#openDetail(m)}
            @favorite-toggle=${(e) => this.#onToggleFavourite(e, m)}
          >
            <div class="card-thumb">
              ${m.hasThumbnail
                ? html`<img src=${this.#thumbnailSrc(m)} alt="" />`
                : html`<rbx-icon name="modelCube" size="32"></rbx-icon>`}
            </div>
            <span class="lib-chip">
              <span class="dot" style="background:${this._libraryDot(m)}"></span>
              ${m.libraryName}
            </span>
          </model-card>
        `)}
      </div>
    `;
  }

  _libraryDot(m) {
    const lib = this._libraryOf(m.libraryId);
    return lib ? this._libraryDotColour(lib) : 'var(--text-4)';
  }

  _renderList(rows) {
    return html`
      <table>
        <thead>
          <tr>
            <th></th>
            <th>Model</th>
            <th>Categories</th>
            <th>Library</th>
            <th>Size</th>
            <th class="fav-th" aria-label="Favourite"></th>
          </tr>
        </thead>
        <tbody>
          ${rows.map((m) => html`
            <tr @click=${() => this.#openDetail(m)}>
              <td>
                <div class="row-thumb">
                  ${m.hasThumbnail
                    ? html`<img src=${this.#thumbnailSrc(m)} alt="" />`
                    : html`<rbx-icon name="modelCube" size="16"></rbx-icon>`}
                </div>
              </td>
              <td class="name">${m.displayName}</td>
              <td><div class="row-tags">${m.categories.map((t) => html`<tag-pill>${t}</tag-pill>`)}</div></td>
              <td>${m.libraryName}</td>
              <td>${formatFileSize(m.fileSizeBytes)}</td>
              <td class="fav-cell">
                <span
                  class=${classMap({ fav: true, on: m.favourite })}
                  role="button"
                  tabindex="0"
                  aria-pressed=${m.favourite ? 'true' : 'false'}
                  title=${m.favourite ? 'Remove from favourites' : 'Add to favourites'}
                  @click=${(e) => this.#onToggleFavourite(e, m)}
                  @keydown=${(e) => this.#onFavouriteKeydown(e, m)}
                >
                  <rbx-icon name=${m.favourite ? 'starFilled' : 'star'} size="13"></rbx-icon>
                </span>
              </td>
            </tr>
          `)}
        </tbody>
      </table>
    `;
  }

  #onFavouriteKeydown(e, m) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault(); // Space must not also scroll the table
    this.#onToggleFavourite(e, m);
  }

  _metaLabel(rows) {
    const totalBytes = rows.reduce((sum, m) => sum + m.fileSizeBytes, 0);
    const count = `${rows.length} model${rows.length === 1 ? '' : 's'}`;
    const size = formatFileSize(totalBytes);
    return `${count} · ${size}`;
  }

  _filterTitle() {
    if (this._filter === 'all') return 'All models';
    if (this._filter === 'fav') return 'Favourites';
    const [facet, value] = this._filter.split(':');
    if (facet === 'lib') return this._libraryOf(value)?.name ?? 'All models';
    return value;
  }
}

customElements.define('model-library-mode', ModelLibraryMode);
