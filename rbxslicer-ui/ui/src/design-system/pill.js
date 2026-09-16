import { LitElement, html, css } from 'lit';

/**
 * `<rbx-pill tone="info">Overridden</rbx-pill>` — a small rounded status label.
 * Ported from `components/status/Pill.jsx`.
 *
 * Seeded with the tones the material library needs (`neutral`, `info`, `warn`) plus `muted` (the
 * printers panel's offline status pill), `ok` (its busy status pill) and `danger` (its error
 * status pill — see `printer-card.js`'s `PILL_TONE`); add more `:host([tone="..."])` blocks as
 * later increments need `brand`.
 */
class Pill extends LitElement {
  static properties = {
    tone: { type: String, reflect: true },
  };

  static styles = css`
    :host {
      display: inline-block;
      font-size: var(--fs-10);
      padding: 2px 9px;
      border-radius: var(--r-pill);
      font-weight: var(--fw-medium);
      line-height: 1.4;
      white-space: nowrap;
      background: var(--surface-3);
      color: var(--text-2);
    }

    :host([tone='info']) {
      background: var(--info-bg);
      color: var(--info-text);
    }
    :host([tone='warn']) {
      background: var(--warning-bg);
      color: var(--warning-text);
    }
    :host([tone='muted']) {
      background: var(--surface-2);
      color: var(--text-3);
    }
    :host([tone='ok']) {
      background: var(--success-bg);
      color: var(--success-text);
    }
    :host([tone='danger']) {
      /* No --danger-text token exists in tokens/colors.css (unlike info/success/warning) —
         --danger itself is the established text-on-danger-bg colour elsewhere (see
         rbx-button.js's destructiveOutline variant). */
      background: var(--danger-bg);
      color: var(--danger);
    }
  `;

  constructor() {
    super();
    this.tone = 'neutral';
  }

  render() {
    return html`<slot></slot>`;
  }
}

customElements.define('rbx-pill', Pill);
