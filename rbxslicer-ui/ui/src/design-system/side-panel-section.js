import { LitElement, html, css } from 'lit';

/**
 * `<side-panel-section title="Print head">` — one block of the right-hand Prepare/Preview/Monitor
 * panel: all-caps eyebrow, optional lowercase `help` note on the right, hairline divider below.
 * Ported from `components/shell/SidePanelSection.jsx`. First consumer: monitor-idle-mode.js.
 */
class SidePanelSection extends LitElement {
  static properties = {
    title: { type: String },
    help: { type: String },
    last: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: block;
      padding: var(--sp-7) var(--sp-8);
      border-bottom: var(--hairline) solid var(--border);
    }
    :host([last]) {
      border-bottom: none;
    }

    .eyebrow {
      display: flex;
      justify-content: space-between;
      align-items: center;
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
      margin: 0 0 var(--sp-5);
    }

    .help {
      text-transform: none;
      letter-spacing: 0;
      font-weight: 400;
      color: var(--text-4);
    }
  `;

  render() {
    return html`
      ${this.title
        ? html`
          <div class="eyebrow">
            <span>${this.title}</span>
            ${this.help ? html`<span class="help">${this.help}</span>` : ''}
          </div>
        `
        : ''}
      <slot></slot>
    `;
  }
}

customElements.define('side-panel-section', SidePanelSection);
