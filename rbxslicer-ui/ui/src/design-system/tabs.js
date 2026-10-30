import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';

/**
 * `<rbx-tabs .items=${[{id,label,disabled?},...]} value="physical">` — a segmented tab trough.
 * An item with `disabled: true` is dimmed and ignores clicks (no `tab-change`).
 * Ported from `components/navigation/Tabs.jsx`. Seeded without the `count` chip (unused
 * so far — the material detail dialog's three tabs carry no counts); add it back as a
 * `count` property on each item + a `.count` badge if a later screen needs it.
 *
 * Rule L-7: selecting a tab dispatches a composed `tab-change` CustomEvent rather than
 * the child holding a reference to its parent.
 */
class Tabs extends LitElement {
  static properties = {
    items: { type: Array },
    value: { type: String },
  };

  static styles = css`
    :host {
      display: inline-flex;
      background: var(--surface-2);
      border-radius: var(--r-md);
      padding: 2px;
      gap: 2px;
      flex-shrink: 0;
    }

    .tab {
      padding: 5px 14px;
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      border-radius: 6px;
      cursor: pointer;
      user-select: none;
      white-space: nowrap;
      color: var(--text-2);
    }

    .tab.disabled {
      opacity: 0.45;
      cursor: not-allowed;
    }

    .tab.active {
      background: var(--surface);
      color: var(--text);
      box-shadow: var(--ring-hairline);
    }
  `;

  constructor() {
    super();
    this.items = [];
  }

  #select(item) {
    const { id, disabled } = item;
    if (disabled || id === this.value) return;
    this.dispatchEvent(new CustomEvent('tab-change', {
      detail: { id },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    return html`
      ${this.items.map((t) => html`
        <div
          class=${classMap({ tab: true, active: t.id === this.value, disabled: !!t.disabled })}
          role="tab"
          aria-selected=${t.id === this.value}
          aria-disabled=${t.disabled ? 'true' : 'false'}
          @click=${() => this.#select(t)}
        >${t.label}</div>
      `)}
    `;
  }
}

customElements.define('rbx-tabs', Tabs);
