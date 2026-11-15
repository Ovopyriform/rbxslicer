import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import { bridge } from '../bridge/java-bridge.js';
import '../design-system/rbx-icon.js';
import '../design-system/rbx-button.js';
import '../design-system/pill.js';
import '../design-system/status-dot.js';
import './material-detail-dialog.js';
import './new-material-modal.js';
import { DEFINITION_LABEL, DEFINITION_TONE } from './material-origin.js';
import { cssColour, hexToHsb } from '../design-system/css-colour.js';

/** @typedef {import('../bridge/bridge-contract.js').MaterialSummary} MaterialSummary */
/** @typedef {import('../bridge/bridge-contract.js').MaterialTypeOption} MaterialTypeOption */

const SORTS = ['Name', 'Type', 'Category', 'Definition', 'Colour'];

/** Below this saturation or brightness a colour reads as grey/black/white, whatever its (noisy) hue. */
const ACHROMATIC_BELOW = 0.12;

/**
 * Orders two materials by display colour: greys and blacks/whites first (by brightness), then the
 * chromatic colours around the hue wheel (hue, then saturation, then brightness). A material with
 * no colour sorts last.
 */
function compareByColour(a, b) {
  if (!a.displayColourHex || !b.displayColourHex)
    return (a.displayColourHex ? 0 : 1) - (b.displayColourHex ? 0 : 1);
  const ha = hexToHsb(a.displayColourHex);
  const hb = hexToHsb(b.displayColourHex);
  const greyA = ha.s < ACHROMATIC_BELOW || ha.b < ACHROMATIC_BELOW;
  const greyB = hb.s < ACHROMATIC_BELOW || hb.b < ACHROMATIC_BELOW;
  if (greyA !== greyB) return greyA ? -1 : 1;
  if (greyA) return ha.b - hb.b;
  return ha.h - hb.h || ha.s - hb.s || ha.b - hb.b;
}

/**
 * A brand-new material's starting values, shaped as a `MaterialSummary` the detail dialog binds
 * to directly (see its `creating` mode). Numeric defaults mirror
 * `MaterialLibraryManager`'s `NEW_MATERIAL_*` constants, so the form never previews a value Java
 * wouldn't itself produce. `id: ''` because the real id is minted server-side and never supplied
 * by the caller — and the dialog hides the ID row while `creating`, so it's neither sent nor
 * shown. `origin: 'USER'` is what unlocks Name/Brand/Category via `_identityLocked`, and is why
 * the "User material" subtitle pill already renders correctly with no extra code.
 */
const BLANK_DRAFT = {
  id: '', name: '', brand: '', category: 'User',
  materialCode: 'PLA', materialName: 'PLA', densityGcm3: 0,
  diameterMm: 1.75, defaultLengthM: 240, filled: false,
  firstLayerNozzleTemperatureC: 205, nozzleTemperatureC: 200,
  firstLayerBedTemperatureC: 60, bedTemperatureC: 55, ambientTemperatureC: 40,
  filamentMultiplier: 1, feedRateMultiplier: 1,
  displayColourHex: '888780', costGbpPerKg: 0,
  origin: 'USER', mutable: true, deletable: true, resettable: false,
};

/**
 * The Materials mode: the full effective material library fetched once from Java via
 * {@link bridge.getMaterials}, with search and faceting (by type, by definition) done
 * entirely client-side (Rule B-5 — Java marshals data, the UI filters it).
 *
 * `_filter` selects a single facet at a time (`'all'`, `'fav'`, `'type:PLA'`, `'def:User'`, ...),
 * following the design system's `MaterialsScreen` sidebar exactly — a material belongs to
 * exactly one type and one definition, so an exclusive selection (not independent
 * multi-select checkboxes) is the correct model, not an arbitrary simplification. `'fav'` is
 * exclusive with type/definition for the same reason: the design's own `MaterialsScreen` puts
 * "Favourites" in this same single-value `filter` state, not behind an independent toggle.
 */
class MaterialsMode extends LitElement {
  static properties = {
    _materials: { state: true },
    _status: { state: true }, // 'loading' | 'ok' | 'error'
    _errorMessage: { state: true },
    _query: { state: true },
    _filter: { state: true },
    _sort: { state: true },
    _selected: { state: true },
    _saving: { state: true },
    _writeError: { state: true },
    _favouriteError: { state: true },
    /** @type {MaterialTypeOption[]} */
    _materialTypes: { state: true },
    _newOpen: { state: true },
    /** @type {MaterialSummary | null} — the pending unsaved draft while creating; see #startNew. */
    _draft: { state: true },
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
    }
    .sidebar-footer rbx-button {
      width: 100%;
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

    .item .label {
      flex: 1;
      min-width: 0;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .item .count {
      font-size: var(--fs-11);
      color: var(--text-4);
    }
    .item.active .count {
      color: var(--text-3);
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
      font-size: var(--fs-12);
      padding: 5px 10px;
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      background: var(--surface);
      color: var(--text);
      cursor: pointer;
      font-family: inherit;
    }

    .table-wrap {
      flex: 1;
      overflow-y: auto;
      padding: var(--sp-9);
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
      white-space: nowrap;
    }

    .swatch-row {
      display: flex;
      align-items: center;
      gap: var(--sp-6);
    }

    .swatch {
      width: 28px;
      height: 28px;
      border-radius: 50%;
      position: relative;
      flex-shrink: 0;
      box-shadow: var(--inset-reel);
    }
    .swatch::after {
      content: '';
      position: absolute;
      inset: 7px;
      border-radius: 50%;
      background: var(--surface);
      box-shadow: inset 0 0 0 1px var(--border-2);
    }

    .name {
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .id {
      font-size: var(--fs-10);
      color: var(--text-3);
      font-family: var(--font-mono);
      margin-top: 2px;
    }

    .colour-chip {
      display: inline-flex;
      align-items: center;
      gap: var(--sp-4);
    }
    .colour-chip .dot {
      width: 12px;
      height: 12px;
      border-radius: 3px;
      flex-shrink: 0;
      box-shadow: inset 0 0 0 1px var(--border-2);
    }
    .colour-chip span {
      font-family: var(--font-mono);
      font-size: var(--fs-11);
      color: var(--text-2);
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

  constructor() {
    super();
    this._materials = /** @type {MaterialSummary[]} */ ([]);
    this._status = 'loading';
    this._errorMessage = '';
    this._query = '';
    this._filter = 'all';
    this._sort = 'Name';
    this._selected = null;
    this._saving = false;
    this._writeError = '';
    this._favouriteError = '';
    this._materialTypes = /** @type {MaterialTypeOption[]} */ ([]);
    this._newOpen = false;
    this._draft = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this._load();
    this._loadMaterialTypes();
    window.addEventListener('materials-changed', this._onMaterialsChanged);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    window.removeEventListener('materials-changed', this._onMaterialsChanged);
  }

  /** The library changed outside this screen (e.g. a reel created a material) — refetch. */
  _onMaterialsChanged = () => this._load();

  /**
   * Fetched once alongside the material list, for the detail dialog's create-mode Material
   * picker. Kept separate from `_load()`'s own status machine — the main table has nothing to do
   * with this list, so a failure here shouldn't put the whole screen into an error state, only
   * leave the picker unable to offer an alternative to the draft's default type.
   */
  async _loadMaterialTypes() {
    try {
      this._materialTypes = await bridge.getMaterialTypes();
    } catch (err) {
      console.error('getMaterialTypes failed:', err);
      this._materialTypes = [];
    }
  }

  async _load() {
    this._status = 'loading';
    try {
      this._materials = await bridge.getMaterials();
      this._status = 'ok';
    } catch (err) {
      console.error('getMaterials failed:', err);
      // In dev mode (Vite server, no live Java), degrade gracefully — mirrors
      // app-root.js's handshake fallback rather than leaving this the one screen
      // where the documented frontend-only `npm run dev` loop breaks.
      if (window.location.hostname === 'localhost') {
        console.info('Running without live Java backend — materials list will be empty');
        this._materials = [];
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
    if (!q) return this._materials;
    return this._materials.filter((m) => {
      const haystack = [m.name, m.id, m.brand, m.category, m.materialName]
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
    if (facet === 'type') return rows.filter((m) => m.materialName === value);
    if (facet === 'def') return rows.filter((m) => DEFINITION_LABEL[m.origin] === value);
    return rows;
  }

  /** Applies `_sort` to an already-filtered row set. */
  _sortRows(rows) {
    const sorted = [...rows];
    const DEF_ORDER = { Base: 0, Overridden: 1, User: 2 };
    switch (this._sort) {
      case 'Type':
        sorted.sort((a, b) => a.materialName.localeCompare(b.materialName) || a.name.localeCompare(b.name));
        break;
      case 'Category':
        sorted.sort((a, b) => (a.category || '').localeCompare(b.category || '') || a.name.localeCompare(b.name));
        break;
      case 'Definition':
        sorted.sort((a, b) =>
          (DEF_ORDER[DEFINITION_LABEL[a.origin]] - DEF_ORDER[DEFINITION_LABEL[b.origin]]) ||
          a.name.localeCompare(b.name));
        break;
      case 'Colour':
        sorted.sort((a, b) => compareByColour(a, b) || a.name.localeCompare(b.name));
        break;
      default:
        sorted.sort((a, b) => a.name.localeCompare(b.name));
    }
    return sorted;
  }

  /** Distinct facet values from a row set, each with a count. */
  _facetCounts(rows, keyFn) {
    const counts = new Map();
    for (const m of rows) {
      const key = keyFn(m);
      counts.set(key, (counts.get(key) || 0) + 1);
    }
    return [...counts.entries()].sort(([a], [b]) => a.localeCompare(b));
  }

  #onSearchInput(e) {
    this._query = e.target.value;
  }

  #onSortChange(e) {
    this._sort = e.target.value;
  }

  #selectFilter(filter) {
    this._filter = filter;
  }

  #openDetail(material) {
    this._selected = material;
  }

  #closeDetail() {
    this._selected = null;
  }

  // ── Writes (the dialog makes no bridge calls itself — Rule B-5/L-7) ──────

  /**
   * Runs one material write (`fn`, which must resolve to `{materials, id}`), replacing
   * `_materials` with the refreshed library and re-pointing `_selected` at the row matching `id`
   * (or `null` if it's gone). One `find(...) ?? null` correctly covers four outcomes: a **save**
   * leaves the id present with new values (and, for a promoted Base material, a brand-new
   * `original` and "was X" chips); a **reset** leaves the id present, demoted back to Base; a
   * **delete** removes the id entirely, closing the dialog; a **create** lands a brand-new id on
   * a row that didn't exist a moment ago. Because the refreshed array is a *new* array of *new*
   * objects, the (view/edit) dialog's own `willUpdate` (`changed.has('material')`) fires and
   * exits edit mode on success with no extra plumbing needed here.
   *
   * On failure the draft is *not* discarded — `_writeError` is shown inline in the dialog,
   * which stays open and, if it was mid-edit (or mid-create), stays in edit mode (Rule P-1: the
   * UI's copy is not authoritative, so a failed write must not silently pretend to have
   * succeeded) — a failed create keeps the whole filled-in form rather than discarding it. This
   * also means the `_load()` dev-mode fallback deliberately does not extend to writes: a write
   * "succeeding" with no live Java backend would be a lie discovered only on restart.
   *
   * @returns {Promise<boolean>} whether the write succeeded, so a caller (e.g. a create) can
   *   decide whether to also close its own dialog.
   */
  async #write(fn) {
    this._saving = true;
    this._writeError = '';
    try {
      const { materials, id } = await fn();
      this._materials = materials;
      this._selected = materials.find((m) => m.id === id) ?? null;
      return true;
    } catch (err) {
      console.error('material write failed:', err);
      this._writeError = err.message;
      return false;
    } finally {
      this._saving = false;
    }
  }

  #onMaterialSave(e) {
    const { id, patch } = e.detail;
    this.#write(async () => ({ materials: await bridge.saveMaterial(id, patch), id }));
  }

  #onMaterialDelete(e) {
    const { id } = e.detail;
    this.#write(async () => ({ materials: await bridge.deleteMaterial(id), id }));
  }

  // ── Favourite toggle — a table-row affordance, not a #write() call: unlike a save/delete, it
  // must never open the detail dialog when it's closed, and must never disable an already-open
  // one via `_saving` (Rule A-4: keyboard-reachable, so this also handles Enter/Space) ──────────

  async #onToggleFavourite(e, m) {
    e.stopPropagation(); // the row itself opens the detail dialog on click
    this._favouriteError = '';
    try {
      const materials = await bridge.setFavourite(m.id, !m.favourite);
      this._materials = materials;
      if (this._selected) this._selected = materials.find((x) => x.id === this._selected.id) ?? null;
    } catch (err) {
      console.error('setFavourite failed:', err);
      this._favouriteError = err.message;
    }
  }

  #onFavouriteKeydown(e, m) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault(); // Space must not also scroll the table
    this.#onToggleFavourite(e, m);
  }

  // ── Add material: a two-step flow — the chooser (new-material-modal), then the same detail
  // dialog opened against a local, unsaved draft in its `creating` mode ──────────────────────

  #openNew() {
    this._writeError = '';
    this._newOpen = true;
  }

  #cancelNew() {
    this._newOpen = false;
  }

  #closeNew() {
    this._draft = null;
    this._writeError = '';
  }

  /** Builds step 2's local draft — purely client-side, nothing reaches Java until "Create
   *  material" is clicked. `source` is `null` for "start fresh", otherwise the MaterialSummary
   *  picked in the chooser. */
  #startNew(source) {
    this._writeError = '';
    this._newOpen = false;
    if (!source) {
      const codes = this._materialTypes.map((t) => t.code);
      const fallback = codes.includes(BLANK_DRAFT.materialCode) || !codes.length
        ? {}
        : { materialCode: this._materialTypes[0].code, materialName: this._materialTypes[0].name };
      const draft = { ...BLANK_DRAFT, ...fallback };
      // the fan settings are the picked type's defaults until the user edits them
      const type = this._materialTypes.find((t) => t.code === draft.materialCode);
      this._draft = { ...draft, ...type?.cooling };
      return;
    }
    // `original` is dropped: it's the bundled default the *source* shadows, and carrying it onto
    // a brand-new material would paint "was X" chips on something that overrides nothing.
    // `category` is kept from the source (unlike origin, which always becomes 'USER' below) —
    // category and the User/Base definition are separate axes here, not one field as in the
    // design's own data model.
    const { original, ...fields } = source;
    this._draft = {
      ...fields,
      id: '',
      name: `${source.name} (Copy)`, // matches MaterialLibraryManager#copyMaterial's own suffix
      origin: 'USER', mutable: true, deletable: true, resettable: false,
    };
  }

  /** bridge.addMaterial already resolves to {id, materials} — exactly #write's contract — so a
   *  create differs from a save only in that the id arrives with the response instead of being
   *  known up front, and in closing the draft dialog on success. */
  async #onMaterialCreate(e) {
    const { materialCode, patch } = e.detail;
    if (await this.#write(() => bridge.addMaterial(materialCode, patch))) this._draft = null;
  }

  // ── Rendering ─────────────────────────────────────────────────────────────

  render() {
    if (this._status === 'loading') return html`<div class="state">Loading materials…</div>`;
    if (this._status === 'error')
      return html`<div class="state error">Could not load materials: ${this._errorMessage}</div>`;

    const searched = this._searched;
    const rows = this._sortRows(this._filterRows(searched));
    return html`
      <div class="sidebar">
        <div class="sidebar-scroll">
          <div class="search">
            <rbx-icon name="search" size="12"></rbx-icon>
            <input
              type="text"
              placeholder="Search materials…"
              .value=${this._query}
              @input=${this.#onSearchInput}
            />
          </div>
          <div class="block">
            ${this._renderItem('all', null, 'All materials', searched.length, 'reel')}
            ${this._renderItem('fav', null, 'Favourites', searched.filter((m) => m.favourite).length, 'star')}
          </div>
          <div class="block">
            <div class="block-title">By type</div>
            ${this._facetCounts(searched, (m) => m.materialName).map(([type, count]) =>
              this._renderItem(`type:${type}`, null, type, count))}
          </div>
          <div class="block">
            <div class="block-title">By definition</div>
            ${this._facetCounts(searched, (m) => DEFINITION_LABEL[m.origin]).map(([label, count]) =>
              this._renderItem(`def:${label}`, this._definitionDot(label), label, count))}
          </div>
        </div>
        <div class="sidebar-footer">
          <rbx-button variant="outlined" @click=${this.#openNew}>
            <rbx-icon name="plus" size="12"></rbx-icon>
            Add material
          </rbx-button>
        </div>
      </div>
      <div class="main">
        <div class="toolbar">
          <h2>${this._filterTitle()}</h2>
          <span class="meta">${rows.length} of ${this._materials.length} material${this._materials.length === 1 ? '' : 's'}</span>
          ${this._favouriteError ? html`<span class="fav-error">${this._favouriteError}</span>` : null}
          <div class="spacer"></div>
          <select .value=${this._sort} @change=${this.#onSortChange}>
            ${SORTS.map((s) => html`<option value=${s}>Sort: ${s}</option>`)}
          </select>
        </div>
        <div class="table-wrap">
          ${rows.length === 0
            ? html`<div class="state">No materials match.</div>`
            : html`
              <table>
                <thead>
                  <tr>
                    <th>Material</th>
                    <th>Type</th>
                    <th>Category</th>
                    <th>Colour</th>
                    <th>Definition</th>
                    <th class="fav-th" aria-label="Favourite"></th>
                  </tr>
                </thead>
                <tbody>
                  ${rows.map((m) => this._renderRow(m))}
                </tbody>
              </table>
            `}
        </div>
      </div>
      <material-detail-dialog
        .material=${this._selected}
        ?saving=${this._saving}
        .errorMessage=${this._writeError}
        @close=${this.#closeDetail}
        @material-save=${this.#onMaterialSave}
        @material-delete=${this.#onMaterialDelete}
      ></material-detail-dialog>
      <new-material-modal
        ?open=${this._newOpen}
        .materials=${this._materials}
        @close=${this.#cancelNew}
        @material-new=${(e) => this.#startNew(e.detail.source)}
      ></new-material-modal>
      <material-detail-dialog
        creating
        .material=${this._draft}
        .materialTypes=${this._materialTypes}
        ?saving=${this._saving}
        .errorMessage=${this._writeError}
        @close=${this.#closeNew}
        @material-create=${this.#onMaterialCreate}
      ></material-detail-dialog>
    `;
  }

  _renderItem(id, dotStatus, label, count, icon) {
    return html`
      <div class=${classMap({ item: true, active: id === this._filter })} @click=${() => this.#selectFilter(id)}>
        ${icon ? html`<rbx-icon name=${icon} size="12"></rbx-icon>` : null}
        ${dotStatus ? html`<status-dot status=${dotStatus} size="6"></status-dot>` : null}
        <span class="label">${label}</span>
        <span class="count">${count}</span>
      </div>
    `;
  }

  /** Definition facet's dot status — kept in lockstep with {@link DEFINITION_TONE}'s pill tone. */
  _definitionDot(label) {
    if (label === 'Overridden') return 'warn';
    if (label === 'User') return 'info';
    return 'neutral';
  }

  _renderRow(m) {
    const color = cssColour(m.displayColourHex);
    const definition = DEFINITION_LABEL[m.origin];
    const tone = DEFINITION_TONE[m.origin];
    return html`
      <tr @click=${() => this.#openDetail(m)}>
        <td>
          <div class="swatch-row">
            <div class="swatch" style="background:${color}"></div>
            <div>
              <div class="name">${m.name}</div>
              <div class="id">${m.id}</div>
            </div>
          </div>
        </td>
        <td>${m.materialName}</td>
        <td>${m.category || ''}</td>
        <td>
          <span class="colour-chip">
            <span class="dot" style="background:${color}"></span>
            <span>${(m.displayColourHex || '').toUpperCase()}</span>
          </span>
        </td>
        <td>${tone ? html`<rbx-pill tone=${tone}>${definition}</rbx-pill>` : ''}</td>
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
    `;
  }

  _filterTitle() {
    if (this._filter === 'all') return 'All materials';
    if (this._filter === 'fav') return 'Favourites';
    const [, value] = this._filter.split(':');
    return value;
  }
}

customElements.define('materials-mode', MaterialsMode);
