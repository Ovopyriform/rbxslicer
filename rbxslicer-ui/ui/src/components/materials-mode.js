import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import { bridge } from '../bridge/java-bridge.js';
import '../design-system/rbx-icon.js';
import '../design-system/pill.js';
import '../design-system/status-dot.js';
import './material-detail-dialog.js';
import { DEFINITION_LABEL, DEFINITION_TONE } from './material-origin.js';

/** @typedef {import('../bridge/bridge-contract.js').MaterialSummary} MaterialSummary */

const SORTS = ['Name', 'Type', 'Category', 'Definition', 'Colour'];

/**
 * The Materials mode: the full effective material library fetched once from Java via
 * {@link bridge.getMaterials}, with search and faceting (by type, by definition) done
 * entirely client-side (Rule B-5 — Java marshals data, the UI filters it).
 *
 * `_filter` selects a single facet at a time (`'all'`, `'type:PLA'`, `'def:User'`, ...),
 * following the design system's `MaterialsScreen` sidebar exactly — a material belongs to
 * exactly one type and one definition, so an exclusive selection (not independent
 * multi-select checkboxes) is the correct model, not an arbitrary simplification.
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
      overflow-y: auto;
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
  }

  connectedCallback() {
    super.connectedCallback();
    this._load();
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
        sorted.sort((a, b) => (a.displayColourHex || '').localeCompare(b.displayColourHex || ''));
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
   * Runs one material write (`fn`), replacing `_materials` with the refreshed library the
   * bridge returns and re-pointing `_selected` at the row matching `id` (or `null` if it's
   * gone). One `find(...) ?? null` correctly covers all three outcomes: a **save** leaves the
   * id present with new values (and, for a promoted Base material, a brand-new `original` and
   * "was X" chips); a **reset** leaves the id present, demoted back to Base; a **delete**
   * removes the id entirely, closing the dialog. Because the refreshed array is a *new* array
   * of *new* objects, the dialog's own `willUpdate` (`changed.has('material')`) fires and exits
   * edit mode on success with no extra plumbing needed here.
   *
   * On failure the draft is *not* discarded — `_writeError` is shown inline in the dialog,
   * which stays open and, if it was mid-edit, stays in edit mode (Rule P-1: the UI's copy is
   * not authoritative, so a failed write must not silently pretend to have succeeded). This
   * also means the `_load()` dev-mode fallback deliberately does not extend to writes: a write
   * "succeeding" with no live Java backend would be a lie discovered only on restart.
   */
  async #write(fn, id) {
    this._saving = true;
    this._writeError = '';
    try {
      this._materials = await fn();
      this._selected = this._materials.find((m) => m.id === id) ?? null;
    } catch (err) {
      console.error('material write failed:', err);
      this._writeError = err.message;
    } finally {
      this._saving = false;
    }
  }

  #onMaterialSave(e) {
    const { id, patch } = e.detail;
    this.#write(() => bridge.saveMaterial(id, patch), id);
  }

  #onMaterialDelete(e) {
    const { id } = e.detail;
    this.#write(() => bridge.deleteMaterial(id), id);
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
          ${this._renderItem('all', null, 'All materials', searched.length)}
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
      <div class="main">
        <div class="toolbar">
          <h2>${this._filterTitle()}</h2>
          <span class="meta">${rows.length} of ${this._materials.length} material${this._materials.length === 1 ? '' : 's'}</span>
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
    `;
  }

  _renderItem(id, dotStatus, label, count) {
    return html`
      <div class=${classMap({ item: true, active: id === this._filter })} @click=${() => this.#selectFilter(id)}>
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
    const color = `#${m.displayColourHex}`;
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
      </tr>
    `;
  }

  _filterTitle() {
    if (this._filter === 'all') return 'All materials';
    const [, value] = this._filter.split(':');
    return value;
  }
}

customElements.define('materials-mode', MaterialsMode);
