import { LitElement, html, css, nothing } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import '../design-system/rbx-toggle.js';
import '../design-system/text-input.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';
import { draftChanges, isOverridden, optionLabel, sameValue, spiralizeChanges, stepFor, visibleCategories } from './advanced-print-settings.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/** @typedef {import('../bridge/bridge-contract.js').PrintSettingSpec} PrintSettingSpec */

/**
 * `<advanced-print-settings-dialog open .settings=${printProfiles.settings} .specs=${printSettingSpecs}
 * ?spiral=${…}>` — the Prepare screen's "Advanced settings" modal: the curated Cura settings of
 * `advanced-print-settings.js`, grouped by Cura's own categories (a list on the left, the chosen
 * category's rows on the right, long ones split under subsection titles). While spiralizing it lists only the settings a spiral print
 * uses.
 *
 * Net-new: the design project has no screen for it, so this is built from tokens alone and is a
 * further independent take on `Modal.jsx`'s scrim/header/body/footer (see the `feedback/Modal.jsx`
 * row in `rbxslicer-ui/CLAUDE.md`). Every row shows the profile's own value, as the side panel's
 * controls do: a `--info` dot once it differs, the profile's value in the dot's title, and a reset.
 *
 * Edits are a **draft**: nothing is written until Apply, which fires one `apply`
 * `{overrides: {<cura id>: value|null}}` (`null` clears an override) for the parent to send as a
 * single all-or-nothing `setPrintSettings`. Cancel, Escape and a click on the scrim fire `cancel`
 * and discard the draft. The dialog never calls the bridge itself (Rule B-5/L-7) and never closes
 * itself — the parent does, once the write lands; a refusal comes back as `error` and the draft is
 * kept so it can be corrected.
 *
 * Controls follow the setting's spec from Java (`PrintSettingSpec`): a `<text-input type=number>`
 * bounded by the spec's range, a toggle for a boolean, a native `<select>` (the documented
 * `Select.jsx` exception) for an enum.
 */
class AdvancedPrintSettingsDialog extends LitElement {
  static properties = {
    open: { type: Boolean },
    /** @type {Object<string, {value: *, profileValue: *}>} `printProfiles.settings` */
    settings: { type: Object },
    /** @type {Object<string, PrintSettingSpec>} `AppState#printSettingSpecs` */
    specs: { type: Object },
    /** The print is spiralised: show only the settings that apply to a spiral print. */
    spiral: { type: Boolean },
    /** A write is in flight. */
    busy: { type: Boolean },
    /** The refusal from the last Apply. */
    error: { type: String },
    /** @type {Object<string, *>} edited values by id, only those that differ from the project's */
    _draft: { state: true },
    _category: { state: true },
  };

  static styles = css`
    :host {
      display: contents;
    }

    .scrim {
      position: fixed;
      inset: 0;
      background: var(--scrim);
      backdrop-filter: var(--scrim-blur);
      display: flex;
      align-items: center;
      justify-content: center;
      z-index: 1000;
    }

    .dialog {
      background: var(--surface);
      border-radius: var(--r-lg);
      width: 720px;
      max-width: calc(100vw - 40px);
      max-height: calc(100vh - 40px);
      overflow: hidden;
      display: flex;
      flex-direction: column;
      box-shadow: var(--shadow-modal);
      outline: none;
    }

    .header {
      padding: 20px 24px 12px;
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
    }
    .title {
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }
    .heading {
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .spiral-mark {
      display: flex;
      color: var(--text-3);
    }

    .body {
      display: flex;
      height: 460px;
      min-height: 0;
      border-top: var(--hairline) solid var(--border);
    }

    .categories {
      flex: 0 0 200px;
      padding: 8px;
      display: flex;
      flex-direction: column;
      gap: 2px;
      overflow-y: auto;
      border-right: var(--hairline) solid var(--border);
      background: var(--surface-2);
    }
    .category {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      padding: 7px 10px;
      border: 0;
      border-radius: var(--r-sm);
      background: transparent;
      font: inherit;
      font-size: var(--fs-12);
      color: var(--text-2);
      text-align: left;
      cursor: pointer;
    }
    .category:hover {
      background: var(--surface-3);
    }
    .category[aria-selected='true'] {
      background: var(--surface);
      box-shadow: var(--ring-hairline);
      color: var(--text);
      font-weight: var(--fw-medium);
    }
    .category:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }

    .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: var(--info);
      flex-shrink: 0;
    }
    .dot.off {
      visibility: hidden;
    }

    .rows {
      flex: 1;
      min-width: 0;
      padding: 8px 24px 16px;
      overflow-y: auto;
    }
    .rows h3 {
      margin: 8px 0 4px;
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
    }
    .rows h4 {
      margin: 16px 0 2px;
      font-size: var(--fs-10);
      font-weight: var(--fw-semibold);
      color: var(--text-2);
    }

    .row {
      display: grid;
      grid-template-columns: 1fr auto 24px;
      align-items: center;
      gap: 10px;
      min-height: 40px;
      border-bottom: var(--hairline) solid var(--border);
    }
    .row:last-child {
      border-bottom: 0;
    }
    .row-label {
      display: flex;
      align-items: center;
      gap: 6px;
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    .row-label .unit {
      color: var(--text-3);
    }
    .row select {
      ${nativeSelectBase}
      min-width: 0;
      max-width: 220px;
      padding: 4px 6px;
    }
    .row select.modified {
      color: var(--info);
    }
    .row text-input {
      --text-input-font-size: var(--fs-12);
    }
    .reset {
      display: flex;
    }

    .empty {
      padding: 24px 0;
      font-size: var(--fs-12);
      color: var(--text-3);
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      align-items: center;
      gap: 8px;
      background: var(--surface-2);
    }
    .summary {
      flex: 1;
      display: flex;
      align-items: center;
      gap: 6px;
      min-width: 0;
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .summary .error {
      color: var(--danger);
      font-size: var(--fs-12);
    }
    .reset-all {
      padding: 2px 6px;
      border: 0;
      border-radius: var(--r-sm);
      background: transparent;
      font: inherit;
      font-weight: var(--fw-medium);
      color: var(--info);
      cursor: pointer;
    }
    .reset-all:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .reset-all:disabled {
      cursor: not-allowed;
      opacity: 0.6;
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    new ModalScrimController(this, () => !!this.open);
    this.open = false;
    this.settings = null;
    this.specs = {};
    this.spiral = false;
    this.busy = false;
    this.error = '';
    this._draft = {};
    this._category = null;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  willUpdate(changed) {
    // Every opening starts from the project's current values, never a previous draft.
    if (changed.has('open') && this.open) {
      this._draft = {};
      this._category = null;
    }
  }

  updated(changed) {
    if (changed.has('open') && this.open) this.renderRoot.querySelector('.dialog')?.focus();
  }

  // ---- state --------------------------------------------------------------------------------

  #onKeydown(e) {
    if (this.open && e.key === 'Escape') this.#cancel();
  }

  /** Whether the print is spiralised as drafted: the switch in this dialog, else the project's (`spiral`). */
  get #spiral() {
    return this.settings?.magic_spiralize ? this.#current('magic_spiralize') === true : this.spiral;
  }

  /** The categories with something to show: needs both the setting's spec and its pushed value. */
  get #categories() {
    const present = (s) => this.specs?.[s.id] && this.settings?.[s.id];
    // Rows follow their controller as drafted (a ticked switch, a changed adhesion type), so they swap before Apply.
    const valueOf = (id) => (this.settings?.[id] ? this.#current(id) : undefined);
    return visibleCategories(this.#spiral, valueOf)
      .map((category) => ({ ...category, settings: category.settings.filter(present) }))
      .filter((category) => category.settings.length > 0);
  }

  get #selected() {
    const categories = this.#categories;
    return categories.find((c) => c.id === this._category) ?? categories[0];
  }

  /** The value a row shows: the draft's, else the project's. */
  #current(id) {
    return id in this._draft ? this._draft[id] : this.settings[id].value;
  }

  /** Changed from the profile: an edit in the draft that isn't back at it, else the project's own override. */
  #differsFromProfile(id) {
    if (id in this._draft) return !sameValue(this._draft[id], this.settings[id].profileValue);
    return isOverridden(this.settings[id]);
  }

  #edit(id, value) {
    const draft = { ...this._draft };
    if (sameValue(value, this.settings[id].value)) delete draft[id];
    else draft[id] = value;
    this._draft = draft;
  }

  #resetRow(id) {
    this.#edit(id, this.settings[id].profileValue);
  }

  #resetAll() {
    for (const category of this.#categories)
      for (const s of category.settings)
        if (this.#differsFromProfile(s.id)) this.#resetRow(s.id);
  }

  #cancel() {
    this.dispatchEvent(new CustomEvent('cancel', { bubbles: true, composed: true }));
  }

  /** The draft without edits to rows no longer shown (e.g. a brim row after switching to skirt). */
  get #shownDraft() {
    const shown = new Set(this.#categories.flatMap((c) => c.settings.map((s) => s.id)));
    return Object.fromEntries(Object.entries(this._draft).filter(([id]) => shown.has(id)));
  }

  #apply() {
    // Turning spiralize on also clears what a spiral print can't use, drafted or already in the project.
    const spiralOn = this.settings?.magic_spiralize && this.#spiral && this.settings.magic_spiralize.value !== true;
    const overrides = { ...(spiralOn ? spiralizeChanges(this.settings) : {}), ...draftChanges(this.#shownDraft, this.settings) };
    if (!Object.keys(overrides).length) return;
    this.dispatchEvent(new CustomEvent('apply', { detail: { overrides }, bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#cancel();
  }

  // ---- rendering ----------------------------------------------------------------------------

  #profileText(id, entry) {
    const value = this.settings[id].profileValue;
    if (typeof value === 'boolean') return value ? 'on' : 'off';
    return entry.kind === 'enum' ? optionLabel(entry, value) : String(value);
  }

  #control(setting, spec, id) {
    const value = this.#current(id);
    const modified = this.#differsFromProfile(id);
    const disabled = this.busy;
    if (spec.kind === 'bool')
      return html`<rbx-toggle ?checked=${value} label=${setting.label} ?disabled=${disabled}
        @toggle-change=${(e) => this.#edit(id, e.detail.checked)}></rbx-toggle>`;
    if (spec.kind === 'enum')
      return html`
        <select class=${modified ? 'modified' : ''} aria-label=${setting.label} ?disabled=${disabled}
          @change=${(e) => this.#edit(id, e.target.value)}>
          ${spec.choices.map((choice) => html`
            <option value=${choice} ?selected=${choice === value}>${optionLabel(setting, choice)}${choice === this.settings[id].profileValue ? ' (profile)' : ''}</option>`)}
        </select>`;
    return html`<text-input type="number" .value=${String(value)} min=${spec.min} max=${spec.max}
      step=${stepFor(spec)} width="120" suffix=${spec.unit ?? ''} ?disabled=${disabled}
      aria-label=${setting.label}
      @input-commit=${(e) => this.#edit(id, Number(e.detail.value))}></text-input>`;
  }

  #row(setting) {
    const id = setting.id;
    const spec = this.specs[id];
    const modified = this.#differsFromProfile(id);
    const profileText = this.#profileText(id, { ...setting, kind: spec.kind });
    return html`
      <div class="row">
        <span class="row-label">
          ${setting.label}
          ${modified ? html`<span class="dot" title=${`Changed from profile (${profileText})`}></span>` : nothing}
        </span>
        ${this.#control(setting, spec, id)}
        <span class="reset">
          ${modified ? html`<icon-button variant="ghost" icon="refresh" size="12" label=${`Reset to profile (${profileText})`}
            ?disabled=${this.busy} @click=${() => this.#resetRow(id)}></icon-button>` : nothing}
        </span>
      </div>
    `;
  }

  /** The category's rows, each subsection's title going before whichever of its rows shows first. */
  #rows(settings) {
    return settings.map((s, i) => html`
      ${s.group && s.group !== settings[i - 1]?.group ? html`<h4>${s.group}</h4>` : nothing}
      ${this.#row(s)}`);
  }

  render() {
    if (!this.open) return html``;
    const categories = this.#categories;
    const selected = this.#selected;
    const changed = categories.flatMap((c) => c.settings).filter((s) => this.#differsFromProfile(s.id)).length;
    const pending = Object.keys(draftChanges(this.#shownDraft, this.settings ?? {})).length;
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label="Advanced settings">
          <div class="header">
            <div>
              <div class="heading">
                <h2 class="title">Advanced settings</h2>
                ${this.#spiral ? html`<span class="spiral-mark" role="img" aria-label="Spiralize print" title="Spiralize print: showing the settings that apply to a spiral print"><rbx-icon name="spiral" size="18"></rbx-icon></span>` : nothing}
              </div>
            </div>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#cancel}></icon-button>
          </div>
          <div class="body">
            <div class="categories" role="tablist" aria-orientation="vertical" aria-label="Setting categories">
              ${categories.map((category) => html`
                <button type="button" class="category" role="tab" aria-selected=${category.id === selected?.id ? 'true' : 'false'}
                  @click=${() => { this._category = category.id; }}>
                  ${category.label}
                  ${category.settings.some((s) => this.#differsFromProfile(s.id)) ? html`<span class="dot" title="Changed from profile"></span>` : nothing}
                </button>`)}
            </div>
            <div class="rows" role="tabpanel">
              ${selected
                ? html`<h3>${selected.label}</h3>${this.#rows(selected.settings)}`
                : html`<div class="empty">No settings to show.</div>`}
            </div>
          </div>
          <div class="footer">
            <div class="summary">
              ${this.error
                ? html`<span class="error">${this.error}</span>`
                : html`
                  <span class="dot ${changed ? '' : 'off'}"></span>
                  <span>${changed === 1 ? '1 setting' : `${changed} settings`} changed from profile</span>
                  <button type="button" class="reset-all" ?disabled=${this.busy || !changed} @click=${this.#resetAll}>Reset all</button>`}
            </div>
            <rbx-button variant="outlined" @click=${this.#cancel}>Cancel</rbx-button>
            <rbx-button variant="primary" ?disabled=${this.busy || !pending} @click=${this.#apply}>Apply</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('advanced-print-settings-dialog', AdvancedPrintSettingsDialog);
