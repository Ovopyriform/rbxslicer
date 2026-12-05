import { LitElement, html, css, nothing } from 'lit';
import { live } from 'lit/directives/live.js';
import '../design-system/rbx-icon.js';

/**
 * `<group-toolbar .defaultName="Group 1" .count=${3}>` — the floating toolbar over two or more
 * models picked together on the Prepare screen (Command/Control-click): a group icon, the new
 * group's name, and one "Create group" button. `<bed-viewport>` places it, as it does
 * `<model-toolbar>`, and re-emits the event for the picked models.
 *
 * Presentational (Rule L-7): it never calls the bridge. It fires bubbling, composed
 * `create-group` `{name}` — on the button or Enter in the field — and only with a non-blank name.
 * The field starts at `defaultName` and follows it until typed in; the name goes out as typed (the
 * host trims it).
 *
 * No design source exists for it (the design project has only `Model toolbar.dc.html`): it is built
 * from the same tokens and bar/caret shape as `<model-toolbar>`, with the Library nav rail's `grid`
 * glyph on the left, and its name field is a plain `<input>` like that toolbar's percentage field
 * (`text-input` is a 34px form control, too tall for this bar).
 */
class GroupToolbar extends LitElement {
  static properties = {
    /** The name the field starts with — "Group N". */
    defaultName: { type: String },
    /** How many models are picked, for the button's accessible name. */
    count: { type: Number },
    /** A write is in flight: the field and button are disabled. */
    busy: { type: Boolean },
    /** @type {string} message from the last failed write */
    error: { type: String },
    _draft: { state: true },
    _focused: { state: true },
  };

  static styles = css`
    :host {
      display: inline-flex;
      flex-direction: column;
      align-items: center;
      font-family: var(--font-ui);
      color: var(--text);
    }
    .bar {
      display: flex;
      align-items: center;
      gap: 6px;
      padding: 4px;
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-md);
      font-size: var(--fs-12);
      white-space: nowrap;
    }
    .caret {
      width: 9px;
      height: 9px;
      margin-top: -5px;
      background: var(--surface);
      border-right: var(--hairline) solid var(--border-2);
      border-bottom: var(--hairline) solid var(--border-2);
      transform: rotate(45deg);
    }
    .glyph {
      width: 26px;
      height: 26px;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-3);
    }
    label.name {
      display: flex;
      align-items: center;
      height: 24px;
      padding: 0 8px;
      border-radius: var(--r-sm);
      background: var(--surface-2);
      border: var(--hairline) solid transparent;
      cursor: text;
    }
    label.name.focused {
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }
    label.name input {
      width: 140px;
      padding: 0;
      border: 0;
      outline: none;
      background: transparent;
      font: inherit;
      color: inherit;
    }
    label.name input:disabled {
      opacity: 0.5;
    }
    button {
      height: 26px;
      padding: 0 10px;
      font: inherit;
      font-weight: 500;
      color: var(--text);
      background: var(--surface-2);
      border: 0;
      border-radius: var(--r-sm);
      cursor: pointer;
    }
    button:hover:not(:disabled) {
      background: var(--surface-3);
    }
    button:disabled {
      cursor: default;
      opacity: 0.5;
    }
    button:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .error {
      margin-bottom: 6px;
      padding: 4px 8px;
      max-width: 320px;
      border-radius: var(--r-sm);
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      font-size: var(--fs-11);
      color: var(--danger);
      white-space: normal;
    }
  `;

  constructor() {
    super();
    this.defaultName = 'Group 1';
    this.count = 2;
    this.busy = false;
    this.error = '';
    this._draft = null;
    this._focused = false;
  }

  get #name() {
    return this._draft ?? this.defaultName ?? '';
  }

  /** Creates the group under the field's current name — also the Group menu item's path in. */
  create() {
    const name = this.#name;
    if (this.busy || !name.trim()) return;
    this.dispatchEvent(new CustomEvent('create-group', { detail: { name }, bubbles: true, composed: true }));
  }

  #onKey(e) {
    if (e.key !== 'Enter') return;
    e.preventDefault();
    this.create();
  }

  render() {
    const blank = !this.#name.trim();
    return html`
      ${this.error ? html`<div class="error" role="alert">${this.error}</div>` : nothing}
      <div class="bar" role="toolbar" aria-label="Selected models">
        <span class="glyph" aria-hidden="true"><rbx-icon name="grid" size="14"></rbx-icon></span>
        <label class="name ${this._focused ? 'focused' : ''}">
          <input type="text" aria-label="Group name" ?disabled=${this.busy}
            .value=${live(this.#name)}
            @input=${(e) => { this._draft = e.target.value; }}
            @focus=${(e) => { e.target.select(); this._focused = true; }}
            @blur=${() => { this._focused = false; }}
            @keydown=${this.#onKey}>
        </label>
        <button type="button" aria-label=${`Create group of ${this.count} models`} ?disabled=${this.busy || blank}
          @click=${() => this.create()}>Create group</button>
      </div>
      <div class="caret"></div>
    `;
  }
}

customElements.define('group-toolbar', GroupToolbar);
