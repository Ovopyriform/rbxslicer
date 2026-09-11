import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';

/** @type {Record<string, string>} status -> CSS color token */
const COLORS = {
  idle: 'var(--success)',
  // Same color as idle — a printer's status-dot only distinguishes whether it's connected
  // (idle/busy, both --success) from not (offline, --text-4); busy vs. idle is the pill's job,
  // not the dot's (see printer-card.js's PILL_TONE).
  busy: 'var(--success)',
  printing: 'var(--info)',
  info: 'var(--info)',
  warn: 'var(--warning)',
  offline: 'var(--text-4)',
  neutral: 'var(--text-4)',
  unsaved: 'var(--warning)',
  sliced: 'var(--success)',
  danger: 'var(--danger)',
};

/**
 * `<status-dot status="printing" size="6">` — a small filled circle keyed by
 * printer/project status. Ported from `components/status/StatusDot.jsx`.
 *
 * Rule L-5: sizing/color are applied to an inner span via Lit's styleMap
 * directive, not by writing to `this.style` on the host.
 */
class StatusDot extends LitElement {
  static properties = {
    status: { type: String },
    size: { type: Number },
  };

  static styles = css`
    :host {
      display: contents;
    }
  `;

  constructor() {
    super();
    this.status = 'idle';
    this.size = 8;
  }

  render() {
    const dot = {
      width: `${this.size}px`,
      height: `${this.size}px`,
      borderRadius: '50%',
      flexShrink: '0',
      display: 'inline-block',
      background: COLORS[this.status] || COLORS.idle,
    };
    return html`<span style=${styleMap(dot)}></span>`;
  }
}

customElements.define('status-dot', StatusDot);
