import { LitElement, html, css } from 'lit';
import '../design-system/status-dot.js';
import '../design-system/icon-button.js';

/** @type {Record<string, string>} ProjectSummary.state -> status-dot's own status vocabulary.
 *  Reused rather than adding new colors: status-dot.js already carries `unsaved` (warning) and
 *  `sliced` (success) — the same warning/success pairing the design's own `ProjectList` uses for
 *  its unsaved/saved dots, just under names coined for a richer state set (`printing`/`sliced`)
 *  this port doesn't have (see class Javadoc). */
const DOT_STATUS = { unsaved: 'unsaved', saved: 'sliced' };

/**
 * `<project-list .projects=…>` — one printer's project list, rendered inside its `<printer-card>`
 * (the active card only — see `printer-card.js`'s default slot). Ported from
 * `ui_kits/rbxslicer/PrintersSidebar.jsx`'s local `ProjectList` function.
 *
 * Rows are clickable and dispatch `project-select` — this used to be a dropped delta (nothing
 * could *open* a project) until `CMD_SET_ACTIVE_PROJECT` landed; `activeId` (a `ProjectSummary`'s
 * `path`) now marks the active row with the design source's own treatment. Real deltas that
 * remain, because there is still no Prepare screen to show a project's own content:
 * - `ProjectSummary` carries two states, not three (`unsaved`/`saved`), not the design's
 *   `printing`/`unsaved`/`sliced` — see {@link DOT_STATUS}.
 * - The design source's "close a project with unsaved changes?" confirm is dropped — nothing can
 *   currently be dirty, since a project's own content is never edited here.
 *
 * The close action is a real `<icon-button>` (`ghost` variant, sized down via
 * `--icon-button-box`) rather than a hand-rolled `<span role="button">` — it gets Enter/Space
 * activation and a `:focus-visible` ring for free from icon-button's own native `<button>`,
 * satisfying the same keyboard-reachability requirement (Rule A-4) `materials-mode.js`'s
 * favourite star meets by hand. The row itself follows the same pattern for its own click:
 * `role="button" tabindex="0"` plus an Enter/Space `keydown` handler and a `:focus-visible` ring,
 * since the design source's row is a plain unreachable `<div onClick>`.
 *
 * A project that is slicing can't be closed: its row's close button is disabled, with the reason
 * as its label.
 */
class ProjectList extends LitElement {
  static properties = {
    projects: { type: Array },
    activeId: { type: String },
    /** @type {Object<string, import('../bridge/bridge-contract.js').SliceProgress>} running slices by project id */
    slices: { type: Object },
    /** @type {Set<string>} ids of projects asked to slice whose first `slices` entry hasn't landed */
    pending: { attribute: false },
  };

  static styles = css`
    :host {
      display: block;
      margin: 8px 0 0 16px;
    }

    .eyebrow {
      font-size: var(--fs-10);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
      margin: 0 0 4px;
    }

    .slicing {
      font-size: var(--fs-10);
      color: var(--info);
      font-variant-numeric: tabular-nums;
    }

    .empty {
      font-size: var(--fs-11);
      color: var(--text-3);
      padding: 4px 6px;
      font-style: italic;
    }

    .row {
      display: flex;
      align-items: center;
      gap: 6px;
      padding: 5px 8px;
      border-radius: var(--r-sm);
      font-size: var(--fs-12);
      color: var(--text-2);
      margin: 1px 0;
      user-select: none;
      cursor: pointer;
    }
    .row:focus-visible {
      outline: none;
      box-shadow: 0 0 0 1.5px var(--brand);
    }

    .row.active {
      background: var(--surface);
      color: var(--text);
      font-weight: var(--fw-medium);
      box-shadow: var(--ring-hairline);
    }

    .name {
      flex: 1;
      min-width: 0;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .close-btn {
      flex-shrink: 0;
      opacity: 0.4;
    }
    .row.active .close-btn,
    .row:hover .close-btn,
    .close-btn:focus-within {
      opacity: 1;
    }
  `;

  constructor() {
    super();
    /** @type {import('../bridge/bridge-contract.js').ProjectSummary[]} */
    this.projects = [];
    /** @type {?string} */
    this.activeId = null;
    this.slices = {};
    this.pending = new Set();
  }

  #isSlicing(p) {
    return !!this.slices?.[p.id] || this.pending.has(p.id);
  }

  #select(p) {
    this.dispatchEvent(new CustomEvent('project-select', {
      detail: { path: p.path },
      bubbles: true,
      composed: true,
    }));
  }

  #onRowKeydown(e, p) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault();
    this.#select(p);
  }

  #close(e, p) {
    e.stopPropagation(); // never also select the row, or the owning printer-card
    if (this.#isSlicing(p)) return;
    this.dispatchEvent(new CustomEvent('project-close', {
      detail: { path: p.path },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    return html`
      <div class="eyebrow">Projects</div>
      ${this.projects.length === 0
        ? html`<div class="empty">No open projects</div>`
        : this.projects.map((p) => html`
          <div class="row ${p.path === this.activeId ? 'active' : ''}"
            role="button" tabindex="0"
            @click=${() => this.#select(p)}
            @keydown=${(e) => this.#onRowKeydown(e, p)}>
            <status-dot .status=${DOT_STATUS[p.state] || 'unsaved'} size="6"></status-dot>
            <span class="name">${p.projectName}</span>
            ${this.slices?.[p.id]
              ? html`<span class="slicing" title="Slicing">${Math.round((this.slices[p.id].progress ?? 0) * 100)}%</span>`
              : ''}
            <icon-button class="close-btn" variant="ghost" style="--icon-button-box: 16px"
              icon="close" size="10"
              label=${this.#isSlicing(p) ? 'Cancel the slice to close this project' : 'Close project'}
              ?disabled=${this.#isSlicing(p)}
              @click=${(e) => this.#close(e, p)}></icon-button>
          </div>
        `)}
    `;
  }
}

customElements.define('project-list', ProjectList);
