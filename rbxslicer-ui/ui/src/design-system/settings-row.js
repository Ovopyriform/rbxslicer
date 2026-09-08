import { LitElement, html, css } from 'lit';

/**
 * `<settings-row label="..." help="..." ?first=${...} ?danger=${...}>` — a two-column label/help
 * + control row, ported from `components/shell/SettingsRow.jsx`. Used inside `settings-section.js`
 * cards on the Settings mode's pages.
 *
 * `first` drops the top hairline (the row is the section's first, right under its header);
 * `danger` recolours the label for a destructive row. The `label` slot lets a caller replace the
 * plain-text `label` property with richer content (e.g. a link) — falls back to `${this.label}`
 * when nothing is slotted in, so every existing plain-text consumer is unaffected.
 */
class SettingsRow extends LitElement {
  static properties = {
    label: { type: String },
    help: { type: String },
    danger: { type: Boolean, reflect: true },
    first: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: grid;
      grid-template-columns: 180px 1fr;
      align-items: center;
      gap: var(--sp-6);
      padding: var(--sp-5) 0;
      border-top: var(--hairline) solid var(--border);
    }
    :host([first]) {
      border-top: none;
    }

    .label {
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    :host([danger]) .label {
      color: var(--danger);
    }

    .help {
      display: block;
      margin-top: 2px;
      font-size: var(--fs-11);
      color: var(--text-3);
      line-height: var(--lh-help);
    }

    .control {
      display: flex;
      align-items: center;
      gap: var(--sp-4);
      min-width: 0;
    }
  `;

  render() {
    return html`
      <div class="label">
        <slot name="label">${this.label}</slot>
        ${this.help ? html`<span class="help">${this.help}</span>` : ''}
      </div>
      <div class="control"><slot></slot></div>
    `;
  }
}

customElements.define('settings-row', SettingsRow);
