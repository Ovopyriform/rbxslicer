import { LitElement, html, css } from 'lit';
import '../design-system/status-dot.js';
import '../design-system/rbx-icon.js';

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
 * Real deltas from the design source, all because nothing can currently *open* a project (no
 * Prepare screen exists yet — see `rbxslicer-ui/CLAUDE.md`'s component map):
 * - No row selection (`activeId`/`onSelect` dropped) — rows aren't clickable, only closeable.
 * - `ProjectSummary` carries two states, not three (`unsaved`/`saved`), not the design's
 *   `printing`/`unsaved`/`sliced` — see {@link DOT_STATUS}.
 *
 * The close icon follows `materials-mode.js`'s favourite-star precedent for a keyboard-reachable
 * row icon action (`role="button" tabindex="0"`, Enter/Space via `@keydown`, a `:focus-visible`
 * ring) rather than the design source's plain unreachable `<span onClick>` (Rule A-4).
 */
class ProjectList extends LitElement {
  static properties = {
    projects: { type: Array },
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
    }

    .name {
      flex: 1;
      min-width: 0;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .close {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 16px;
      height: 16px;
      flex-shrink: 0;
      border-radius: 3px;
      color: var(--text-3);
      opacity: 0.4;
      cursor: pointer;
    }
    .row:hover .close,
    .close:focus-visible {
      opacity: 1;
    }
    .close:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
  `;

  constructor() {
    super();
    /** @type {import('../bridge/bridge-contract.js').ProjectSummary[]} */
    this.projects = [];
  }

  #onCloseKeydown(e, p) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault(); // Space must not also scroll the panel
    this.#close(e, p);
  }

  #close(e, p) {
    e.stopPropagation(); // never also select the owning printer-card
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
          <div class="row">
            <status-dot .status=${DOT_STATUS[p.state] || 'unsaved'} size="6"></status-dot>
            <span class="name">${p.projectName}</span>
            <span class="close" role="button" tabindex="0" title="Close project"
              @click=${(e) => this.#close(e, p)}
              @keydown=${(e) => this.#onCloseKeydown(e, p)}
            ><rbx-icon name="close" size="10"></rbx-icon></span>
          </div>
        `)}
    `;
  }
}

customElements.define('project-list', ProjectList);
