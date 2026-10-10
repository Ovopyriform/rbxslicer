import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import { bridge } from '../bridge/java-bridge.js';
import { AppStateController } from '../state/app-state.js';
import '../design-system/rbx-icon.js';
import '../design-system/pill.js';
import '../design-system/segmented-control.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';
import './fitted-on.js';
import './print-head-detail-dialog.js';
import { TYPE_LABEL, typeLabel, nozzleLabel, heaterLabel, headIcon, printersFittedWith } from './print-head-format.js';

/** @typedef {import('../bridge/bridge-contract.js').PrintHeadSummary} PrintHeadSummary */

const SORTS = ['Name', 'Type', 'Model'];

/**
 * The Print heads mode — ports `Heads.jsx`'s `HeadsScreen`: a search + "By type" sidebar, a
 * grid/list of the print head library, and a read-only detail dialog (`print-head-detail-dialog`,
 * `HeadDetailModal`). The library is fetched once via {@link bridge.getPrintHeads} and searched,
 * faceted and sorted here (Rule B-5); head definitions ship with the app, so nothing is editable
 * and there is no write path.
 *
 * "Fitted on" is derived from the shared `AppStateController`'s `printers` (each summary's
 * `head.typeCode`, see `print-head-format.js#printersFittedWith`) — no fetch of its own (Rule
 * B-6), so it updates live as heads are inserted/ejected. `HeadPickerModal`/`MaterialPickerModal`
 * from the same design file (a virtual printer's head/reel pickers) are not part of this screen.
 */
class PrintHeadsMode extends LitElement {
  appState = new AppStateController(this);

  static properties = {
    /** @type {PrintHeadSummary[]} */
    _heads: { state: true },
    _status: { state: true }, // 'loading' | 'ok' | 'error'
    _errorMessage: { state: true },
    _query: { state: true },
    /** Selected `HeadType` constant, or `null` for "All print heads". */
    _type: { state: true },
    _view: { state: true }, // 'grid' | 'list'
    _sort: { state: true },
    /** Id of the head whose detail dialog is open, or `null`. */
    _openId: { state: true },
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
    .item:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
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
      ${nativeSelectBase}
      padding: 5px 10px;
    }

    .content {
      flex: 1;
      overflow-y: auto;
      padding: var(--sp-9);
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
    .content .state {
      padding: 40px 0;
    }

    .grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
      gap: var(--sp-7);
    }

    .tile {
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      padding: var(--sp-5);
      cursor: pointer;
      display: flex;
      flex-direction: column;
      gap: var(--sp-5);
      transition: border-color 0.15s;
    }
    .tile:hover {
      border-color: var(--border-2);
    }
    .tile:focus-visible,
    .row:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }

    .tile-thumb {
      position: relative;
      aspect-ratio: 16 / 9;
      background: linear-gradient(180deg, var(--thumb-from, var(--surface-2)) 0%, var(--thumb-to, var(--surface-3)) 100%);
      border-radius: var(--r-sm);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-3);
    }
    .tile-thumb rbx-pill {
      position: absolute;
      top: 6px;
      left: 6px;
    }

    .name {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
      color: var(--text);
    }
    .model {
      font-size: var(--fs-11);
      color: var(--text-3);
      font-family: var(--font-mono);
      margin-top: 1px;
    }
    .spec {
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .tile-fitted {
      border-top: var(--hairline) solid var(--border);
      padding-top: var(--sp-4);
    }

    .list-head,
    .row {
      display: grid;
      grid-template-columns: 36px minmax(0, 2fr) minmax(0, 1.2fr) minmax(0, 1fr) minmax(0, 0.7fr) minmax(0, 1.3fr);
      gap: var(--sp-5);
      align-items: center;
    }
    .list-head {
      padding: 0 var(--sp-6) var(--sp-4);
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
    }
    .row {
      padding: var(--sp-5) var(--sp-6);
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      margin-bottom: 4px;
      cursor: pointer;
    }
    .row:hover {
      border-color: var(--border-2);
    }
    .row-tile {
      width: 36px;
      height: 36px;
      background: var(--surface-2);
      border-radius: var(--r-md);
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-2);
    }
    .row-type {
      display: flex;
      gap: 4px;
      flex-wrap: wrap;
      align-items: center;
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    .cell {
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    .min0 {
      min-width: 0;
    }
  `;

  /** Debounce timer id for {@link #onSearchInput}, same as `model-library-mode`'s. */
  #searchDebounceId = null;

  constructor() {
    super();
    this._heads = /** @type {PrintHeadSummary[]} */ ([]);
    this._status = 'loading';
    this._errorMessage = '';
    this._query = '';
    this._type = null;
    this._view = 'grid';
    this._sort = 'Name';
    this._openId = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this._load();
  }

  disconnectedCallback() {
    clearTimeout(this.#searchDebounceId);
    super.disconnectedCallback();
  }

  async _load() {
    try {
      this._heads = await bridge.getPrintHeads();
      this._status = 'ok';
    }
    catch (err) {
      this._errorMessage = err?.message ?? String(err);
      this._status = 'error';
    }
  }

  // ── Derivation ────────────────────────────────────────────────────────────

  /** Heads matching the search box, before the type facet — the facet counts read off this. */
  get _searched() {
    const q = this._query.trim().toLowerCase();
    if (!q) return this._heads;
    return this._heads.filter((h) => `${h.name} ${h.id} ${typeLabel(h)}`.toLowerCase().includes(q));
  }

  _sortRows(rows) {
    const byName = (a, b) => a.name.localeCompare(b.name);
    const cmp = this._sort === 'Type' ? (a, b) => typeLabel(a).localeCompare(typeLabel(b)) || byName(a, b)
      : this._sort === 'Model' ? (a, b) => a.id.localeCompare(b.id)
        : byName;
    return rows.slice().sort(cmp);
  }

  /** Types actually present in the library, in `TYPE_LABEL`'s declared order (unknown ones last). */
  get _types() {
    const present = new Set(this._heads.map((h) => h.type));
    const known = Object.keys(TYPE_LABEL).filter((t) => present.has(t));
    return known.concat([...present].filter((t) => !(t in TYPE_LABEL)));
  }

  _fittedOn(head) {
    return printersFittedWith(head, this.appState.state.printers ?? []);
  }

  // ── Events ────────────────────────────────────────────────────────────────

  /** Debounced so a keystroke burst re-filters once, not per character. */
  #onSearchInput(e) {
    const value = e.target.value;
    clearTimeout(this.#searchDebounceId);
    this.#searchDebounceId = setTimeout(() => { this._query = value; }, 150);
  }

  #onViewChange(e) {
    this._view = e.detail.value;
  }

  #onSortChange(e) {
    this._sort = e.target.value;
  }

  #open(head) {
    this._openId = head.id;
  }

  /** Enter/Space activate a keyboard-focused tile/row (Rule A-4). */
  #onActivateKey(e, head) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault(); // Space must not also scroll the list
    this.#open(head);
  }

  // ── Rendering ─────────────────────────────────────────────────────────────

  render() {
    if (this._status === 'loading') return html`<div class="state">Loading print heads…</div>`;
    if (this._status === 'error')
      return html`<div class="state error">Could not load print heads: ${this._errorMessage}</div>`;

    const searched = this._searched;
    const rows = this._sortRows(this._type ? searched.filter((h) => h.type === this._type) : searched);
    const open = this._heads.find((h) => h.id === this._openId) ?? null;

    return html`
      <div class="sidebar">
        <div class="search">
          <rbx-icon name="search" size="12"></rbx-icon>
          <input
            type="text"
            placeholder="Search print heads..."
            .value=${this._query}
            @input=${this.#onSearchInput}
          />
        </div>
        <div class="block">
          ${this._renderItem(null, 'All print heads', searched.length, 'printHead')}
        </div>
        <div class="block">
          <div class="block-title">By type</div>
          ${this._types.map((t) => this._renderItem(
            t, TYPE_LABEL[t] ?? t, searched.filter((h) => h.type === t).length))}
        </div>
      </div>
      <div class="main">
        <div class="toolbar">
          <h2>${this._type ? (TYPE_LABEL[this._type] ?? this._type) : 'All print heads'}</h2>
          <span class="meta">${rows.length} print head${rows.length === 1 ? '' : 's'} · Read only</span>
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
            ? html`<div class="state">No print heads match “${this._query}”.</div>`
            : this._view === 'grid' ? this._renderGrid(rows) : this._renderList(rows)}
        </div>
      </div>
      <print-head-detail-dialog
        .head=${open}
        .fittedOn=${open ? this._fittedOn(open) : []}
        @close=${() => { this._openId = null; }}
      ></print-head-detail-dialog>
    `;
  }

  _renderItem(type, label, count, icon) {
    const select = () => { this._type = type; };
    return html`
      <div
        class=${classMap({ item: true, active: type === this._type })}
        role="button"
        tabindex="0"
        @click=${select}
        @keydown=${(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); select(); } }}
      >
        ${icon ? html`<rbx-icon name=${icon} size="12"></rbx-icon>` : null}
        <span class="label">${label}</span>
        <span class="count">${count}</span>
      </div>
    `;
  }

  _renderGrid(rows) {
    return html`
      <div class="grid">
        ${rows.map((h) => html`
          <div
            class="tile"
            role="button"
            tabindex="0"
            @click=${() => this.#open(h)}
            @keydown=${(e) => this.#onActivateKey(e, h)}
          >
            <div class="tile-thumb">
              <rbx-icon name=${headIcon(h)} size="40"></rbx-icon>
              ${h.hardened ? html`<rbx-pill tone="warn">Hardened</rbx-pill>` : null}
            </div>
            <div class="min0">
              <div class="name">${h.name}</div>
              <div class="model">${h.id}</div>
            </div>
            <div class="spec">${typeLabel(h)} · ${nozzleLabel(h)} · ${heaterLabel(h)}</div>
            <div class="tile-fitted"><fitted-on .printers=${this._fittedOn(h)}></fitted-on></div>
          </div>
        `)}
      </div>
    `;
  }

  _renderList(rows) {
    return html`
      <div class="list-head">
        <span></span><span>Print head</span><span>Type</span><span>Nozzles</span><span>Heaters</span><span>Fitted on</span>
      </div>
      ${rows.map((h) => html`
        <div
          class="row"
          role="button"
          tabindex="0"
          @click=${() => this.#open(h)}
          @keydown=${(e) => this.#onActivateKey(e, h)}
        >
          <div class="row-tile"><rbx-icon name=${headIcon(h)} size="18"></rbx-icon></div>
          <div class="min0">
            <div class="name">${h.name}</div>
            <div class="model">${h.id}</div>
          </div>
          <div class="row-type min0">
            <span>${typeLabel(h)}</span>
            ${h.hardened ? html`<rbx-pill tone="warn">Hardened</rbx-pill>` : null}
          </div>
          <div class="cell">${nozzleLabel(h)}</div>
          <div class="cell">${h.heaterCount}</div>
          <div class="min0"><fitted-on .printers=${this._fittedOn(h)}></fitted-on></div>
        </div>
      `)}
    `;
  }
}

customElements.define('print-heads-mode', PrintHeadsMode);
