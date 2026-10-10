import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import './progress-bar.js';
import './eject-button.js';
import './swap-button.js';

/**
 * `<reel-card color="#888780" name="Atomic Grey" material="PLA">` — a SmartReel, auto-populated
 * from its EEPROM. Ported from `components/hardware/ReelCard.jsx`: the 36px disc is the physical
 * reel (filament colour outside, a punched-out hub in the card's own surface colour inside).
 *
 * - `material` is the second line; `meta` is the design's deprecated alias, shown if `material`
 *   is empty.
 * - `status` follows the material after a dot ("Not used", "Not loaded"); with `remainingPct`
 *   under 10 and no explicit `status`, it defaults to "Reel low" and tints the bar `warn`.
 *   `tone` overrides the tint (`neutral`/`warn`/`danger`).
 * - `remainingPct` draws the depletion bar; fed from `ReelStateSummary#remainingPct`; absent
 *   (no bar) when the caller leaves it undefined.
 * - `dimmed` is the design's 0.6-opacity treatment for an unused or unloaded reel.
 * - `ejectable` renders eject-button.js, which fires a bubbling `eject` event; a non-empty
 *   `ejectDisabledReason` disables it and becomes its title.
 * - `swappable` (a virtual printer — its material is a library pick) renders swap-button.js
 *   instead of the eject button; it fires a bubbling `swap` event.
 * - `status` is plain text only — the design's "Not used" also carries a small print-head glyph;
 *   dropped here, its explanation moves to the card's `title` in printer-materials-section.js.
 * - `eprom` (the chip) stays unported: the EPROM chip's component isn't built and the design's own
 *   Monitor call sites pass `eprom={false}`.
 */
class ReelCard extends LitElement {
  static properties = {
    color: { type: String },
    name: { type: String },
    material: { type: String },
    meta: { type: String },
    status: { type: String },
    tone: { type: String },
    remainingPct: { type: Number },
    dimmed: { type: Boolean, reflect: true },
    ejectable: { type: Boolean },
    ejectDisabledReason: { type: String },
    swappable: { type: Boolean },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: var(--sp-5);
      background: var(--surface-2);
      border-radius: var(--r-md);
      padding: var(--sp-5) var(--sp-6);
      margin-bottom: var(--sp-3);
    }
    :host(:last-child) {
      margin-bottom: 0;
    }
    :host([dimmed]) {
      opacity: 0.6;
    }

    .disc {
      width: 36px;
      height: 36px;
      border-radius: 50%;
      flex-shrink: 0;
      position: relative;
      box-shadow: var(--inset-reel);
    }
    .disc::after {
      content: '';
      position: absolute;
      inset: 9px;
      border-radius: 50%;
      background: var(--surface-2);
      box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.06);
    }

    .body {
      flex: 1;
      min-width: 0;
    }

    .name {
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      color: var(--text);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .meta {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 2px;
      display: flex;
      align-items: center;
      gap: var(--sp-3);
      flex-wrap: wrap;
    }

    .status {
      display: inline-flex;
      align-items: center;
      gap: var(--sp-2);
      color: var(--text-3);
    }
    .status.warn {
      color: var(--warning-text);
    }
    .status.danger {
      color: var(--danger);
    }

    progress-bar {
      margin-top: var(--sp-3);
    }
  `;

  constructor() {
    super();
    this.color = '#888780';
    this.name = '';
    this.material = '';
    this.meta = '';
    this.status = undefined;
    this.tone = '';
    this.remainingPct = undefined;
    this.dimmed = false;
    this.ejectable = false;
    this.ejectDisabledReason = '';
    this.swappable = false;
  }

  render() {
    const hasPct = typeof this.remainingPct === 'number';
    const low = hasPct && this.remainingPct < 10;
    const tone = this.tone || (low ? 'warn' : 'neutral');
    const status = this.status !== undefined ? this.status : (low ? 'Reel low' : '');
    const line = this.material || this.meta;

    return html`
      <div class="disc" style=${styleMap({ background: this.color })}></div>
      <div class="body">
        <div class="name">${this.name}</div>
        <div class="meta">
          ${line ? html`<span>${line}</span>` : ''}
          ${line && status ? html`<span aria-hidden="true">·</span>` : ''}
          ${status ? html`<span class="status ${tone}">${status}</span>` : ''}
        </div>
        ${hasPct ? html`<progress-bar .value=${this.remainingPct} .height=${3} tone=${tone}></progress-bar>` : ''}
      </div>
      ${this.swappable ? html`<swap-button label="Change material"></swap-button>` : ''}
      ${this.ejectable ? html`<eject-button label="Eject reel" .disabledReason=${this.ejectDisabledReason}></eject-button>` : ''}
    `;
  }
}

customElements.define('reel-card', ReelCard);
