import { LitElement, html, css } from 'lit';
import '../design-system/status-dot.js';

/**
 * Bottom status strip: printer status dot, key/value readouts, trailing note.
 * Ported from `components/shell/StatusBar.jsx`.
 *
 * `items`/`trailing` are placeholder-fed from app-shell for now — no printer
 * bridge data model exists yet (see plan increment 1 scope). Replace the
 * placeholder wiring in app-shell, not this component, once that lands.
 *
 * Rule L-2: all of this is bridge-settable data, declared as properties.
 */
class StatusBar extends LitElement {
  static properties = {
    status: { type: String },
    printer: { type: String },
    state: { type: String },
    items: { type: Array },
    trailing: { type: String },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: 14px;
      padding: 0 16px;
      height: var(--h-status-bar);
      background: var(--surface-2);
      border-top: var(--hairline) solid var(--border);
      font-size: var(--fs-11);
      color: var(--text-2);
      white-space: nowrap;
      overflow: hidden;
      box-sizing: border-box;
    }

    .primary,
    .item {
      display: flex;
      align-items: center;
      gap: 6px;
      flex-shrink: 0;
    }

    strong {
      color: var(--text);
      font-weight: var(--fw-medium);
    }

    .spacer {
      flex: 1;
    }
  `;

  constructor() {
    super();
    this.status = 'idle';
    this.items = [];
  }

  render() {
    return html`
      <div class="primary">
        <status-dot status=${this.status} size="6"></status-dot>
        <span><strong>${this.printer}</strong> · ${this.state}</span>
      </div>
      ${this.items.map((it) => html`
        <div class="item">${it.label} <strong>${it.value}</strong></div>
      `)}
      <div class="spacer"></div>
      ${this.trailing ? html`<div>${this.trailing}</div>` : ''}
    `;
  }
}

customElements.define('status-bar', StatusBar);
