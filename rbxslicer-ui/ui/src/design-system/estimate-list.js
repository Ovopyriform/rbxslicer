import { LitElement, html, css } from 'lit';

/**
 * `<estimate-list .rows=${[{label, value, total?}]}>` — a recessed card of label/value rows, the
 * Preview panel's Estimate block. Ported from `components/data/EstimateList.jsx`. A row marked
 * `total` gets a hairline above it, as the design's "Time on this layer" does.
 */
class EstimateList extends LitElement {
  static properties = {
    /** @type {Array<{label: string, value: string, total?: boolean}>} */
    rows: { type: Array },
  };

  static styles = css`
    :host {
      display: block;
      padding: var(--sp-6);
      border-radius: var(--r-md);
      background: var(--surface-2);
    }
    .row {
      display: flex;
      justify-content: space-between;
      gap: var(--sp-4);
      padding: 4px 0;
      font-size: var(--fs-12);
    }
    .row.total {
      margin-top: 6px;
      padding-top: 8px;
      border-top: var(--hairline) solid var(--border);
    }
    .label {
      color: var(--text-2);
    }
    .value {
      font-weight: var(--fw-medium);
      text-align: right;
    }
  `;

  constructor() {
    super();
    this.rows = [];
  }

  render() {
    return html`${this.rows.map((r) => html`
      <div class="row ${r.total ? 'total' : ''}">
        <span class="label">${r.label}</span>
        <span class="value">${r.value}</span>
      </div>
    `)}`;
  }
}

customElements.define('estimate-list', EstimateList);
