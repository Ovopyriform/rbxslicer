import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';

/** @type {Record<string, string>} status -> CSS color token. The printer-card tokens
 *  (idle/busy/heating/printing/paused/connecting/error/offline — see `PrinterSummary`'s own
 *  JSDoc in bridge-contract.js) each get their own colour now that the wire carries all eight;
 *  `printer-card.js`'s `PILL_TONE` still layers its own, coarser tone grouping on top for the
 *  pill (e.g. both `heating` and `printing` read as the `info` pill tone). */
const COLORS = {
  idle: 'var(--success)',
  busy: 'var(--success)',
  printing: 'var(--info)',
  heating: 'var(--info)',
  paused: 'var(--warning)',
  connecting: 'var(--warning)',
  error: 'var(--danger)',
  offline: 'var(--text-4)',
  info: 'var(--info)',
  warn: 'var(--warning)',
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
