import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import '../design-system/rbx-icon.js';

/**
 * The five-mode rail, ported from `components/navigation/NavRail.jsx`.
 *
 * Items match what `App.jsx` actually wires (workspace/library/materials/heads +
 * a Settings footer item) rather than the aspirational 5-item list in
 * `NavRail.prompt.md` — that file's own History entry has no backing
 * screen in the design project's `Library.jsx` yet, so it isn't ported here.
 *
 * Rule L-7: clicking an item dispatches a composed `mode-change` CustomEvent
 * rather than the child holding a reference to its parent.
 */
class NavRail extends LitElement {
  static properties = {
    value: { type: String },
  };

  static styles = css`
    :host {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 2px;
      width: var(--w-nav-rail);
      background: var(--surface-2);
      border-right: var(--hairline) solid var(--border);
      padding: 10px 0;
      box-sizing: border-box;
    }

    .spacer {
      flex: 1;
    }

    .item {
      width: 40px;
      height: 40px;
      border-radius: var(--r-md);
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      color: var(--text-3);
    }

    .item:hover {
      background: var(--surface-3);
      color: var(--text-2);
    }

    .item.active {
      background: var(--surface);
      color: var(--text);
      box-shadow: var(--ring-hairline);
    }
  `;

  #items = [
    { id: 'workspace', label: 'Workspace', icon: 'layers' },
    { id: 'library', label: 'Library', icon: 'grid' },
    { id: 'materials', label: 'Materials', icon: 'reelSpokes' },
    { id: 'heads', label: 'Print heads', icon: 'printHead' },
  ];

  #footerItems = [
    { id: 'settings', label: 'Settings', icon: 'gear' },
  ];

  #select(id) {
    if (id === this.value) return;
    this.dispatchEvent(new CustomEvent('mode-change', {
      detail: { id },
      bubbles: true,
      composed: true,
    }));
  }

  #renderItem(item) {
    return html`
      <div
        class=${classMap({ item: true, active: item.id === this.value })}
        title=${item.label}
        role="button"
        aria-label=${item.label}
        aria-pressed=${item.id === this.value}
        @click=${() => this.#select(item.id)}
      >
        <rbx-icon name=${item.icon} size="18"></rbx-icon>
      </div>
    `;
  }

  render() {
    return html`
      ${this.#items.map((i) => this.#renderItem(i))}
      <div class="spacer"></div>
      ${this.#footerItems.map((i) => this.#renderItem(i))}
    `;
  }
}

customElements.define('nav-rail', NavRail);
