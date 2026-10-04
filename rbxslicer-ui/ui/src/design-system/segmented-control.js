import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import './rbx-icon.js';

/**
 * `<rbx-segmented-control .options=${[{value,icon},...]} value="grid">` — a small trough of
 * mutually-exclusive options. Ported from `components/forms/SegmentedControl.jsx`.
 *
 * Seeded with only the `sm` size (`4px 8px` padding, `--fs-11`) and icon-only options — the
 * model library's grid/list view toggle, its one consumer so far. The design's own component
 * also has a `md` size and string/text-labelled options; add those as later increments need
 * them rather than guessing at their shape now.
 *
 * The active option is the "lifted chip" (`--surface` + `--ring-hairline`), never a shadow —
 * same convention as `rbx-tabs`' active tab.
 *
 * Rule L-7: selecting an option dispatches a composed `sc-change` CustomEvent rather than the
 * child holding a reference to its parent.
 */
class SegmentedControl extends LitElement {
  static properties = {
    /** @type {Array<{value: string, icon: string, label?: string}>} */
    options: { type: Array },
    value: { type: String },
    /** Stretch to the container's width, options sharing it equally. */
    fill: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: inline-flex;
      background: var(--surface-2);
      border-radius: var(--r-sm);
      padding: 2px;
      gap: 2px;
      flex-shrink: 0;
    }

    :host([fill]) {
      display: flex;
    }
    :host([fill]) button {
      flex: 1;
    }

    button {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      padding: 4px 8px;
      border: none;
      border-radius: 4px;
      background: none;
      font-family: inherit;
      font-size: var(--fs-11);
      cursor: pointer;
      color: var(--text-2);
    }

    button.active {
      background: var(--surface);
      color: var(--text);
      box-shadow: var(--ring-hairline);
    }
  `;

  constructor() {
    super();
    this.options = [];
  }

  #select(value) {
    if (value === this.value) return;
    this.dispatchEvent(new CustomEvent('sc-change', {
      detail: { value },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    return html`
      ${this.options.map((o) => html`
        <button
          type="button"
          class=${classMap({ active: o.value === this.value })}
          aria-pressed=${o.value === this.value}
          title=${o.label ?? ''}
          @click=${() => this.#select(o.value)}
        >
          ${o.icon ? html`<rbx-icon name=${o.icon} size="14"></rbx-icon>` : o.label}
        </button>
      `)}
    `;
  }
}

customElements.define('rbx-segmented-control', SegmentedControl);
