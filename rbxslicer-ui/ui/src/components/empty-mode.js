import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';

/**
 * Placeholder pane shown for a nav-rail mode that has no real screen yet.
 * Standalone for now — each real mode screen (Workspace/Library/Materials/
 * Settings) replaces its own `empty-mode` usage in app-shell as it's built;
 * this component itself doesn't disappear, since a genuinely-empty state
 * (e.g. no printers yet) still needs somewhere to render.
 */
class EmptyMode extends LitElement {
  static properties = {
    icon: { type: String },
    heading: { type: String },
    description: { type: String },
  };

  static styles = css`
    :host {
      flex: 1;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 10px;
      padding: 40px;
      text-align: center;
      background: var(--surface);
    }

    .badge {
      width: 44px;
      height: 44px;
      border-radius: 50%;
      display: grid;
      place-items: center;
      background: var(--surface-2);
      color: var(--text-3);
      box-shadow: var(--ring-hairline);
    }

    .heading {
      font-size: var(--fs-16);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .description {
      font-size: var(--fs-12);
      color: var(--text-3);
      max-width: 320px;
      line-height: var(--lh-help);
    }
  `;

  render() {
    return html`
      <div class="badge"><rbx-icon name=${this.icon} size="20"></rbx-icon></div>
      <div class="heading">${this.heading}</div>
      <div class="description">${this.description}</div>
    `;
  }
}

customElements.define('empty-mode', EmptyMode);
