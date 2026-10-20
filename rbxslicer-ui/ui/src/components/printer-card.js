import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import '../design-system/pill.js';
import '../design-system/progress-bar.js';
import { cssColour } from '../design-system/css-colour.js';

/** @type {Record<string, string>} PrinterCard status token -> Pill tone. Diverges from
 *  PrinterCard.jsx's own PILL_TONE map (which keys `printing`→`info` only) — `status` now carries
 *  eight tokens (see `PrinterSummary`'s own JSDoc in bridge-contract.js), not the design's five. */
const PILL_TONE = {
  offline: 'muted',
  error: 'danger',
  connecting: 'warn',
  idle: 'neutral',
  busy: 'ok',
  heating: 'info',
  printing: 'info',
  paused: 'warn',
};

/** @type {Record<string, string>} status token -> display text. Minted here, not in Java (Rule
 *  I-2) — see `PrinterJson#statusToken`'s own Javadoc on why the wire carries a token, not a
 *  string. Exported so `workspace-mode.js`'s collapsed rail can label the same tokens in its own
 *  tooltip without a second copy of this map. */
export const STATUS_LABEL = {
  offline: 'Offline',
  error: 'Error',
  connecting: 'Connecting…',
  idle: 'Idle',
  busy: 'Busy',
  heating: 'Heating',
  printing: 'Printing',
  paused: 'Paused',
};

/** @type {Record<string, string>} `detailToken` (a legacy `printerStatus.*` i18n key —
 *  see `PrinterJson#detailToken`'s own Javadoc) -> display text. No `ui/src/locales/` message
 *  catalogue exists yet for the web layer (a known gap, not addressed by this increment) — these
 *  are the same English strings the key names were always going to resolve to, just resolved here
 *  instead of in Java. */
const DETAIL_LABEL = {
  'printerStatus.pausing': 'Pausing',
  'printerStatus.paused': 'Paused',
  'printerStatus.resuming': 'Resuming',
  'printerStatus.selfie': 'Selfie pause',
  'printerStatus.loadingFilamentE': 'Loading filament E',
  'printerStatus.ejectingFilamentE': 'Unloading filament E',
  'printerStatus.loadingFilamentD': 'Loading filament D',
  'printerStatus.ejectingFilamentD': 'Unloading filament D',
  'printerStatus.cooling': 'Cooling',
  'printerStatus.bedHeating': 'Heating bed',
  'printerStatus.nozzleHeating': 'Heating nozzle',
  'printerStatus.macro.homing': 'Homing',
  'printerStatus.moving': 'Moving',
  'printerStatus.macro.removeHead': 'Removing head',
};

/**
 * `<printer-card name=… model=… status=… detail-token=… job-line=… meta=… colour-hex=… active>` —
 * one printer in the Workspace printers panel. Ported from `components/data/PrinterCard.jsx`.
 *
 * `status` arrives as one of eight tokens from `PrinterJson#printerSummaryJson` (Java) — see
 * `PrinterSummary`'s own JSDoc in bridge-contract.js for the full precedence table; `detailToken`
 * carries the sub-state within `paused`/`heating`/`busy`, and `jobLine` the current
 * `printJobLineNumber` while `status` is `printing` (the bare line number, unless the app started
 * the job and so knows its total — then `progress`/`progressText` carry the fraction).
 *
 * `connection` (`'stable'|'unstable'`, from `PrinterSummary#connection`) and `link` (`'network'`
 * for NETWORK printers) drive the design's signal-bars glyph beside the name and the
 * "Connection unstable" line — bars show for any non-offline network printer, only the unstable
 * state lights the first bar red and adds the line.
 *
 * `progress` (the design's bar, 0–100, `null` for none) is the job's percentage — the transfer's
 * while the gcode is on its way to the printer, the printer's line number against the job's line
 * count while it prints (`print-job.js#jobProgress` decides; a print this app didn't start has no
 * total, so no bar, and `jobLine` stays the bare line number). `children` (the
 * design's nested per-printer `ProjectList`) is ported via the default slot — `workspace-mode.js`
 * renders a `<project-list>` into it, but only for the active card (`PrinterCard.prompt.md`: "Only
 * the active card renders children"). `colourHex` becomes the header dot's colour (the design's
 * `colorTag`). Loaded materials are not shown on the card — they live in
 * `printer-materials-section.js`.
 *
 * Click and the header-action slot follow `model-card.js`'s precedent: a composed `card-click`
 * event on the whole card, and a named slot for content the caller composes itself (here, the
 * per-printer monitor/eject `<icon-button>`s) rather than a Lit property for arbitrary markup.
 */
class PrinterCard extends LitElement {
  static properties = {
    name: { type: String },
    model: { type: String },
    status: { type: String },
    detailToken: { type: String, attribute: 'detail-token' },
    jobLine: { type: Number, attribute: 'job-line' },
    meta: { type: String },
    progress: { type: Number },
    progressText: { type: String, attribute: 'progress-text' },
    colourHex: { type: String, attribute: 'colour-hex' },
    connection: { type: String },
    link: { type: String },
    active: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: block;
      margin: 0 10px 4px 8px;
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

    .name-wrap {
      display: flex;
      align-items: center;
      gap: 4px;
      flex: 1;
      min-width: 0;
    }

    .name {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      min-width: 0;
      color: var(--text);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .signal {
      display: inline-flex;
      align-items: flex-end;
      gap: 1.5px;
      height: 10px;
      flex-shrink: 0;
    }
    .signal span {
      width: 2.5px;
      border-radius: 1px;
      background: var(--text-3);
    }
    .signal.unstable span {
      background: var(--border-2);
    }
    .signal.unstable span:first-child {
      background: var(--danger);
    }

    .unstable-note {
      font-size: var(--fs-11);
      color: var(--danger);
      padding-left: 16px;
      margin-top: 2px;
    }

    .meta {
      font-size: var(--fs-11);
      color: var(--text-3);
      padding-left: 16px;
      margin-top: 2px;
    }

    .job-progress {
      margin: 8px 0 0 16px;
    }

    .swatch {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      flex-shrink: 0;
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.model = null;
    this.status = 'idle';
    this.detailToken = null;
    this.jobLine = 0;
    this.meta = '';
    this.progress = null;
    this.progressText = '';
    this.colourHex = null;
    this.connection = 'stable';
    this.link = 'network';
    this.active = false;
  }

  #onClick() {
    this.dispatchEvent(new CustomEvent('card-click', { bubbles: true, composed: true }));
  }

  render() {
    const detail = this.detailToken ? DETAIL_LABEL[this.detailToken] || this.detailToken : null;
    const metaLine = [
      this.meta,
      this.progressText || (this.status === 'printing' && this.jobLine ? `line ${this.jobLine}` : detail),
    ].filter(Boolean).join(' · ');
    const unstable = this.connection === 'unstable' && this.status !== 'offline';
    const networked = this.link === 'network' && this.status !== 'offline';
    const signalLabel = unstable ? 'Connection unstable' : 'Connection stable';

    return html`
      <div class="card" @click=${this.#onClick}>
        <div class="header">
          <span class="swatch"
            style=${styleMap({ background: cssColour(this.colourHex, 'var(--text-4)') })}></span>
          <span class="name-wrap">
          <span class="name" title=${this.model ? `${this.name} · ${this.model}` : this.name}>${this.name}</span>
          ${networked
            ? html`<span class="signal ${unstable ? 'unstable' : ''}" title=${signalLabel}
                role="img" aria-label=${signalLabel}>
                <span style="height: 4px"></span><span style="height: 7px"></span><span style="height: 10px"></span>
              </span>`
            : ''}
          </span>
          <rbx-pill tone=${PILL_TONE[this.status] || 'neutral'}>${STATUS_LABEL[this.status] || this.status}</rbx-pill>
          <slot name="header-action"></slot>
        </div>
        ${unstable ? html`<div class="unstable-note">Connection unstable</div>` : ''}
        ${metaLine ? html`<div class="meta">${metaLine}</div>` : ''}
        ${typeof this.progress === 'number'
          ? html`<progress-bar class="job-progress" .value=${this.progress} .height=${3} tone="info"></progress-bar>`
          : ''}
        <slot></slot>
      </div>
    `;
  }
}

customElements.define('printer-card', PrinterCard);
