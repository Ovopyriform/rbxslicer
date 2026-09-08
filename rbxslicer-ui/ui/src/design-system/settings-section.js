import { LitElement, html, css } from 'lit';

/**
 * `<settings-section title="...">` — a card grouping `settings-row`s under an optional header,
 * ported from `components/shell/SettingsSection.jsx`. Seeded with only the `title` prop the
 * Settings mode's Libraries/About pages need; the design source's `colorTag`/`badges`/`meta`/
 * collapse (`onToggle`) support isn't ported — no consumer here has multiple collapsible
 * per-printer sections yet, so it'd be speculative (add it when a real consumer needs it).
 */
class SettingsSection extends LitElement {
  static properties = {
    title: { type: String },
  };

  static styles = css`
    :host {
      display: block;
      margin-bottom: var(--sp-6);
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      overflow: hidden;
    }

    h3 {
      margin: 0;
      padding: var(--sp-6) var(--sp-7);
      font-size: var(--fs-14);
      font-weight: var(--fw-medium);
      border-bottom: var(--hairline) solid var(--border);
    }

    .body {
      padding: 0 var(--sp-7);
    }
  `;

  render() {
    return html`
      ${this.title ? html`<h3>${this.title}</h3>` : ''}
      <div class="body"><slot></slot></div>
    `;
  }
}

customElements.define('settings-section', SettingsSection);
