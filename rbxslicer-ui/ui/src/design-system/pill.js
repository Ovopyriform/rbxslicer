import { LitElement, html, css } from 'lit';

/**
 * `<rbx-pill tone="info">Overridden</rbx-pill>` — a small rounded status label.
 * Ported from `components/status/Pill.jsx`.
 *
 * Seeded with the tones the material library needs (`neutral`, `info`, `warn`) plus `muted` (the
 * printers panel's offline status pill); add more `:host([tone="..."])` blocks as later
 * increments need `ok`/`brand`/`danger`.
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
