import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';

/**
 * `<reel-card color="#888780" name="Atomic Grey" meta="PLA">` — a SmartReel, read-only display
 * only. Ported from `components/hardware/ReelCard.jsx`: the 36px disc is the physical reel
 * (filament colour outside, a punched-out hub in the card's own surface colour inside). The
 * design source's `remainingPct`/`tone` depletion bar and `eprom` chip aren't ported — no
 * remaining-filament figure exists yet (see bridge-contract.js's `ReelStateSummary`), and the
 * design source's own doc calls the eject button out for exactly this "read-only Monitor variant"
 * (see head-card.js's same note) — so neither is wired here.
 */
class ReelCard extends LitElement {
  static properties = {
    color: { type: String },
    name: { type: String },
    meta: { type: String },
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
    }

    .meta {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 2px;
    }
  `;

  constructor() {
    super();
    this.color = '#888780';
    this.name = '';
    this.meta = '';
  }

  render() {
    return html`
      <div class="disc" style=${styleMap({ background: this.color })}></div>
      <div class="body">
        <div class="name">${this.name}</div>
        ${this.meta ? html`<div class="meta">${this.meta}</div>` : ''}
      </div>
    `;
  }
}

customElements.define('reel-card', ReelCard);
