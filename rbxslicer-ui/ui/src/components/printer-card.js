import { LitElement, html, css } from 'lit';
import '../design-system/status-dot.js';
import '../design-system/pill.js';

/** @type {Record<string, string>} PrinterCard status -> Pill tone. Ported from PrinterCard.jsx's
 *  own PILL_TONE map; 'printing'/'warn' are unreachable today — see class Javadoc. */
const PILL_TONE = { printing: 'info', warn: 'warn', offline: 'muted', idle: 'neutral' };

/**
 * `<printer-card name=… status=… status-label=… meta=… active>` — one printer in the Workspace
 * printers panel. Ported from `components/data/PrinterCard.jsx`.
 *
 * `status` only ever arrives as `'idle'`/`'offline'` from `PrinterJson#printerSummaryJson`
 * (Java) — the design's `'printing'`/`'warn'` states presume live job/material telemetry this
 * bridge doesn't carry yet; `PILL_TONE` is kept complete anyway so a future increment that adds
 * those states needs no change here.
 *
 * `progress` (the design's printing-only bar) and `children` (the design's nested per-printer
 * `ProjectList`) are both dropped — no job-progress or project bridge exists yet; see
 * `rbxslicer-ui/CLAUDE.md`'s component map.
 *
 * Click and the header-action slot follow `model-card.js`'s precedent: a composed `card-click`
 * event on the whole card, and a named slot for content the caller composes itself (here, the
 * per-printer monitor `<icon-button>`) rather than a Lit property for arbitrary markup.
 */
class PrinterCard extends LitElement {
  static properties = {
    name: { type: String },
    status: { type: String },
    statusLabel: { type: String, attribute: 'status-label' },
    meta: { type: String },
    active: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: block;
      margin: 0 8px 4px;
    }

    .card {
      padding: 10px 12px;
      border-radius: var(--r-md);
      cursor: pointer;
      border: 1px solid transparent;
      background: transparent;
      transition: background 0.1s;
    }
    :host([active]) .card,
    .card:hover {
      background: var(--surface-2);
    }
    :host([active]) .card {
      border-color: var(--border-2);
    }

    .header {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .name {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      flex: 1;
      min-width: 0;
      color: var(--text);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .meta {
      font-size: var(--fs-11);
      color: var(--text-3);
      padding-left: 16px;
      margin-top: 2px;
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.status = 'idle';
    this.statusLabel = '';
    this.meta = '';
    this.active = false;
  }

  #onClick() {
    this.dispatchEvent(new CustomEvent('card-click', { bubbles: true, composed: true }));
  }

  render() {
    return html`
      <div class="card" @click=${this.#onClick}>
        <div class="header">
          <status-dot .status=${this.status}></status-dot>
          <span class="name">${this.name}</span>
          <rbx-pill tone=${PILL_TONE[this.status] || 'neutral'}>${this.statusLabel}</rbx-pill>
          <slot name="header-action"></slot>
        </div>
        ${this.meta ? html`<div class="meta">${this.meta}</div>` : ''}
      </div>
    `;
  }
}

customElements.define('printer-card', PrinterCard);
