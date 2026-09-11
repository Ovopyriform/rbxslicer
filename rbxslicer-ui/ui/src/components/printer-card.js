import { LitElement, html, css } from 'lit';
import '../design-system/status-dot.js';
import '../design-system/pill.js';

/** @type {Record<string, string>} PrinterCard status -> Pill tone. Diverges from
 *  PrinterCard.jsx's own PILL_TONE map (which keys `printing`→`info`) — see class Javadoc on why
 *  status is collapsed to idle/busy/offline and `busy` reads `ok`, not `info`. */
const PILL_TONE = { busy: 'ok', offline: 'muted', idle: 'neutral' };

/**
 * `<printer-card name=… status=… status-label=… meta=… active>` — one printer in the Workspace
 * printers panel. Ported from `components/data/PrinterCard.jsx`.
 *
 * `status` arrives as `'idle'`/`'busy'`/`'offline'` from `PrinterJson#printerSummaryJson` (Java)
 * — deliberately kept to three states rather than the design's finer idle/printing/warn/offline/
 * virtual vocabulary; `PrinterState` has enough signal to say a printer is doing *something*, not
 * enough to safely say *what* (no progress, no remaining-filament level) — see that method's own
 * Javadoc.
 *
 * `progress` (the design's printing-only bar) is dropped — no job-progress telemetry exists yet.
 * `children` (the design's nested per-printer `ProjectList`) is ported via the default slot —
 * `workspace-mode.js` renders a `<project-list>` into it, but only for the active card
 * (`PrinterCard.prompt.md`: "Only the active card renders children").
 *
 * Click and the header-action slot follow `model-card.js`'s precedent: a composed `card-click`
 * event on the whole card, and a named slot for content the caller composes itself (here, the
 * per-printer monitor/eject `<icon-button>`s) rather than a Lit property for arbitrary markup.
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
        <slot></slot>
      </div>
    `;
  }
}

customElements.define('printer-card', PrinterCard);
