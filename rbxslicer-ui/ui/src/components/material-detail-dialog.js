import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';
import '../design-system/pill.js';
import '../design-system/icon-button.js';
import '../design-system/tabs.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-toggle.js';
import '../design-system/rbx-slider.js';
import '../design-system/text-input.js';
import '../design-system/colour-field.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';
import { DEFINITION_LABEL, DEFINITION_TONE } from './material-origin.js';
import { cssColour } from '../design-system/css-colour.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/** @typedef {import('../bridge/bridge-contract.js').MaterialSummary} MaterialSummary */
/** @typedef {import('../bridge/bridge-contract.js').MaterialPatch} MaterialPatch */

/** Trim multiplier display range — matches the design's slider bounds (0.8x–1.2x). */
const TRIM_MIN = 0.8;
const TRIM_MAX = 1.2;

/** Shared edit-mode width for every numeric field (diameter, length, all temperatures) — one
 *  size for the whole class of field, rather than a slightly different pixel count per label. */
const NUMERIC_WIDTH = 96;

const TABS = [
  { id: 'physical', label: 'Physical' },
  { id: 'temps', label: 'Temperatures' },
  { id: 'cooling', label: 'Cooling' },
  { id: 'flow', label: 'Flow & speed' },
];

/**
 * The 19 fields a user can edit here, each paired with how a raw `text-input` string is
 * coerced to its stored type. This one table is used for three things: building the save
 * patch, computing dirtiness, and (via `Object.keys`) the editable key set itself — see
 * `MaterialJson#applyPatch` on the Java side, which accepts exactly this set. `filled` and
 * `displayColourHex` are listed for completeness (they appear in the patch) but their values
 * always arrive already-typed from `rbx-toggle`/`colour-field`, never through this coercion.
 */
const COERCE = {
  name: (v) => v,
  brand: (v) => v,
  category: (v) => v,
  diameterMm: (v) => parseFloat(v),
  filamentMultiplier: (v) => Math.round(parseFloat(v) * 100) / 100,
  feedRateMultiplier: (v) => Math.round(parseFloat(v) * 100) / 100,
  ambientTemperatureC: (v) => parseInt(v, 10),
  firstLayerBedTemperatureC: (v) => parseInt(v, 10),
  bedTemperatureC: (v) => parseInt(v, 10),
  firstLayerNozzleTemperatureC: (v) => parseInt(v, 10),
  nozzleTemperatureC: (v) => parseInt(v, 10),
  displayColourHex: (v) => v,
  defaultLengthM: (v) => parseInt(v, 10),
  filled: (v) => v,
  fanEnabled: (v) => v,
  fanSpeedMinPct: (v) => parseInt(v, 10),
  fanSpeedMaxPct: (v) => parseInt(v, 10),
  bridgeFanSpeedPct: (v) => parseInt(v, 10),
  fanFullLayer: (v) => parseInt(v, 10),
};
const EDITABLE_KEYS = Object.keys(COERCE);

/**
 * Printer-appropriate min/max/step for the numeric text fields that have one — passed straight
 * through to `text-input`'s own bounds enforcement (clamp-on-commit, native spinner/step). A key
 * absent here stays unbounded (`defaultLengthM`, and the non-numeric fields). Verified against
 * every bundled `.rbxmaterial`: all 164 fall inside these ranges. Deliberately looser than these
 * on the Java side (`MaterialJson#validate`) stays the trust boundary — these are the tighter
 * ergonomic bounds a user should never need to fight past.
 */
const BOUNDS = {
  diameterMm: { min: 1.65, max: 1.85, step: 0.01 },
  firstLayerNozzleTemperatureC: { min: 170, max: 300, step: 1 },
  nozzleTemperatureC: { min: 170, max: 300, step: 1 },
  firstLayerBedTemperatureC: { min: 0, max: 150, step: 1 },
  bedTemperatureC: { min: 0, max: 150, step: 1 },
  ambientTemperatureC: { min: 30, max: 80, step: 1 },
  fanSpeedMinPct: { min: 0, max: 100, step: 1 },
  fanSpeedMaxPct: { min: 0, max: 100, step: 1 },
  bridgeFanSpeedPct: { min: 0, max: 100, step: 1 },
  fanFullLayer: { min: 0, max: 100, step: 1 },
};

/** Confirmation copy for the one destructive-confirm mechanism shared by discard/reset/delete. */
const CONFIRMS = {
  discard: { title: 'Discard unsaved changes?', action: 'Discard' },
  reset: (name) => ({ title: `Reset "${name}" to the base material?`, action: 'Reset' }),
  delete: (name) => ({ title: `Delete "${name}"?`, action: 'Delete' }),
};

/**
 * Material detail dialog, with a view mode and an edit mode.
 *
 * `_draft` is the only mutable buffer — {@link material} itself is never mutated (it is a
 * shared object out of `materials-mode`'s `_materials` array, and Java is the source of truth
 * for what's actually saved, Rule P-1). Every render helper reads through {@link _view}
 * (`_draft ?? material`), which is what lets each helper gain an editing branch without a
 * parallel set of edit-only helpers.
 *
 * This component makes **no bridge calls**. It emits `material-save` `{id, patch}`,
 * `material-delete` `{id, mode}`, and `close` (Rule L-7); `materials-mode` owns the actual
 * round-trip and feeds `material`/`saving`/`errorMessage` back down (Rule B-5's boundary stays
 * exactly where it was).
 *
 * The primary footer button is shown for every origin, including `DEFAULT` — editing a bundled
 * material is exactly how a user override gets created. `MaterialSummary#mutable` answers a
 * different question ("does a user file already back this entry") and is deliberately not
 * consulted here; the button's label instead reflects that distinction directly ("Override
 * material" for `DEFAULT`, "Edit material" otherwise), so the effect is named honestly without
 * gating the affordance itself.
 *
 * Escape and a scrim click share `#requestClose()`: while editing with unsaved changes, they
 * open a "Discard unsaved changes?" confirm instead of closing outright — this is the one
 * dirty-close convention this increment establishes. The `Cancel` footer button, by contrast,
 * discards without confirmation, matching the design it was ported from.
 *
 * Focus handling covers the Rule A-4 basics (dialog focus on open, first field on entering edit
 * mode, return-to-trigger on leaving it or dismissing a confirm) via
 * `shadowRootOptions.delegatesFocus` on the child form controls, but a full focus *trap* across
 * the nested shadow roots is deferred to a shared reactive controller future modals can reuse
 * — this is a scoped partial, not an oversight.
 *
 * `creating` (ported from the design's `MaterialDetailModal startEditing` prop) makes this same
 * component serve a third role: creating a brand-new material. `materials-mode` hands it a local,
 * unsaved draft (never a real `MaterialSummary` from the library) and the dialog opens straight
 * into edit mode against it — view mode never happens for a draft. The Material row is the only
 * field whose editability differs from the normal edit-an-existing-material path: a real
 * material's type is a fixed reel-EEPROM wire code (see `MaterialJson`'s class Javadoc), but a
 * brand-new one has to pick one, so only `creating` unlocks it. Every other row (name, brand,
 * category, diameter, colour, length, filled, temps, flow) uses the exact same editable rendering
 * either way. Closing while creating never opens the discard-confirm — nothing was ever
 * persisted, so there's no "unsaved changes" to protect.
 */
class MaterialDetailDialog extends LitElement {
  static properties = {
    /** @type {MaterialSummary | null} */
    material: { type: Object },
    /** Set by materials-mode while a save/delete is in flight. */
    saving: { type: Boolean },
    /** Set by materials-mode when a write is rejected; the draft is preserved regardless. */
    errorMessage: { type: String },
    /** Opens straight into edit mode against an unsaved local draft; see the class Javadoc. */
    creating: { type: Boolean },
    /** @type {import('../bridge/bridge-contract.js').MaterialTypeOption[]} — consulted only
     *  while `creating`; a real material's type is locked, so this never affects the normal
     *  edit path. */
    materialTypes: { type: Array },
    _tab: { state: true },
    _editing: { state: true },
    /** @type {MaterialSummary | null} */
    _draft: { state: true },
    /** @type {'discard' | 'reset' | 'delete' | null} */
    _confirm: { state: true },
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
    .scrim.confirm {
      z-index: 1100;
    }

    .dialog {
      background: var(--surface);
      border-radius: var(--r-lg);
      width: 760px;
      max-width: calc(100vw - 40px);
      max-height: 80vh;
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
      display: inline-flex;
      align-items: center;
      gap: 10px;
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }

    .title .swatch {
      width: 22px;
      height: 22px;
      border-radius: 50%;
      flex-shrink: 0;
      box-shadow: var(--inset-reel);
    }

    .subtitle {
      font-size: var(--fs-13);
      color: var(--text-3);
      margin-top: 4px;
    }

    .body {
      padding: 8px 24px 16px;
      overflow-y: auto;
    }

    .columns {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 28px;
      align-items: start;
    }

    .tab-bar {
      display: flex;
      margin: 20px 0 12px;
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: space-between;
      align-items: center;
      background: var(--surface-2);
    }

    .footer-left,
    .footer-right {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .write-error {
      color: var(--danger);
      font-size: var(--fs-11);
    }

    .section-title {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      margin: 0 0 4px;
    }

    .row {
      display: grid;
      grid-template-columns: 104px 1fr;
      gap: 10px;
      align-items: center;
      padding: 4px 0;
      border-bottom: var(--hairline) solid var(--border);
    }
    .row.temps {
      grid-template-columns: 104px 1fr 1fr;
    }

    .row-label {
      font-size: var(--fs-11);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
    }
    .row-label.flagged {
      color: var(--info);
    }

    .row-value {
      display: flex;
      align-items: center;
      gap: 8px;
      min-height: 34px;
      font-size: var(--fs-12);
      color: var(--text);
    }

    .row-value.mono {
      font-family: var(--font-mono);
    }

    .chip {
      margin-left: auto;
      font-size: var(--fs-11);
      color: var(--info);
      border: 0.5px solid var(--info);
      border-radius: var(--r-sm);
      padding: 0 5px;
      line-height: 15px;
      white-space: nowrap;
      opacity: 0.9;
    }
    /* The temps tab's paired cells are half the width of a normal row, so the auto left-margin
       above can leave next to no gap between the text-input and the chip — a fixed gap instead
       of the auto-push keeps it clear of the input regardless of how narrow the cell gets. */
    .row.temps .chip {
      margin-left: 10px;
    }

    /* Shown on a cooling row whose value differs from the material type's default — muted, unlike
       the info-toned override chip, because it names where the value would come from, not a change. */
    .hint {
      margin-left: auto;
      font-size: var(--fs-11);
      color: var(--text-3);
      white-space: nowrap;
    }

    select.type-select {
      ${nativeSelectBase}
      padding: 8px 10px;
    }

    .colour-dot {
      width: 12px;
      height: 12px;
      border-radius: 3px;
      flex-shrink: 0;
      box-shadow: inset 0 0 0 1px var(--border-2);
    }

    rbx-slider {
      flex: 1;
      max-width: 250px;
    }

    .temp-header {
      display: grid;
      grid-template-columns: 104px 1fr 1fr;
      gap: 10px;
      padding: 0 0 4px;
    }
    .temp-header span {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
    }

    .confirm-dialog {
      background: var(--surface);
      border-radius: var(--r-lg);
      width: 360px;
      max-width: calc(100vw - 40px);
      box-shadow: var(--shadow-modal);
      overflow: hidden;
    }

    .confirm-title {
      padding: 20px 24px;
      font-size: var(--fs-16);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .confirm-footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: space-between;
      align-items: center;
      background: var(--surface-2);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    new ModalScrimController(this, () => !!this.material);
    this.material = null;
    this.saving = false;
    this.errorMessage = '';
    this.creating = false;
    this.materialTypes = [];
    this._tab = 'physical';
    this._editing = false;
    this._draft = null;
    this._confirm = null;
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /**
   * Reset to the first tab and drop any in-progress edit whenever a new material is opened —
   * including a refreshed copy of the *same* id after a successful save (materials-mode always
   * hands down a new object, so this fires then too, which is what exits edit mode on success).
   * Done in willUpdate (before render) rather than updated() — setting a reactive property from
   * updated() schedules a second, redundant update cycle.
   */
  willUpdate(changed) {
    if (changed.has('material') && this.material) {
      this._tab = 'physical';
      this._confirm = null;
      if (this.creating) {
        // A draft is unsaved by definition — there is no view mode to fall back to. Open
        // straight into edit against a copy, keeping `material` the pristine baseline `_dirty`/
        // `_overridden` compare against (unused while creating, but kept consistent regardless).
        this._draft = { ...this.material };
        this._editing = true;
      } else {
        this._editing = false;
        this._draft = null;
      }
    }
  }

  /** Rule A-4: move focus as the dialog opens, edit mode is entered/left, and a confirm opens/closes. */
  updated(changed) {
    if (changed.has('material') && this.material) {
      this.#focusWhenReady(this.renderRoot.querySelector('.dialog'));
    }
    if (changed.has('_editing')) {
      if (this._editing) {
        // The Name field is the first text-input rendered in edit mode — except when identity
        // fields are locked (see _identityLocked), where it falls through to whichever editable
        // field renders first instead.
        this.#focusWhenReady(this.renderRoot.querySelector('text-input'));
      } else if (changed.get('_editing')) {
        this.#focusWhenReady(this.renderRoot.querySelector('.js-primary-btn'));
      }
    }
    if (changed.has('_confirm')) {
      if (this._confirm) {
        this.#focusWhenReady(this.renderRoot.querySelector('.confirm .js-cancel'));
      } else if (changed.get('_confirm')) {
        // A full stash-and-restore of the pre-confirm focus target is deferred (see class
        // Javadoc); falling back to the dialog keeps focus inside the modal rather than
        // losing it to the document body.
        this.#focusWhenReady(this.renderRoot.querySelector('.dialog'));
      }
    }
  }

  /**
   * Focuses `el`, waiting for its own first render first if it's a freshly-created custom
   * element (`text-input`/`rbx-button`/`icon-button` all render their focusable content
   * asynchronously on their own `updateComplete`, independently of this component's — a plain
   * child element like `.dialog` itself has no `updateComplete` and focuses immediately).
   * Without this, `delegatesFocus` has nothing to delegate to yet and the call is a silent
   * no-op, leaving focus wherever it was.
   */
  #focusWhenReady(el) {
    if (!el) return;
    if (el.updateComplete) el.updateComplete.then(() => el.focus());
    else el.focus();
  }

  get _view() {
    return this._draft ?? this.material;
  }

  get _dirty() {
    if (!this._draft) return false;
    return EDITABLE_KEYS.some((key) => this._draft[key] !== this.material[key]);
  }

  /** Create mode's Save-gate. `_dirty` can't serve here — a draft starts equal to its own
   *  baseline (so an unedited "start fresh" or "copy" draft would never be dirty), and a copied
   *  draft is legitimately creatable with zero further edits. */
  get _createValid() {
    return String(this._view.name ?? '').trim() !== '' && !!this._view.materialCode;
  }

  /**
   * Name/brand/category identify *which* material this is — overriding a `DEFAULT` material or
   * editing an already-`OVERRIDDEN` one must not let a user rename it into a different material;
   * only a genuine `USER` material (no shadowed default) can freely edit its own identity fields.
   */
  get _identityLocked() {
    return this.material.origin !== 'USER';
  }

  #onKeydown(e) {
    if (this.material && e.key === 'Escape') this.#requestClose();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  /** Shared by Escape and a main-scrim click — the one place unsaved edits gate closing. */
  #requestClose() {
    if (this._confirm) {
      this._confirm = null;
      return;
    }
    // Nothing was ever persisted while creating, so there's no "unsaved changes" to protect.
    if (!this.creating && this._editing && this._dirty) {
      this._confirm = 'discard';
      return;
    }
    this.#close();
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#requestClose();
  }

  #onConfirmScrimClick(e) {
    if (e.target === e.currentTarget) this.#onConfirmCancel();
  }

  #onTabChange(e) {
    this._tab = e.detail.id;
  }

  #enterEdit() {
    this._draft = { ...this.material };
    this._editing = true;
  }

  #cancelEdit() {
    this._draft = null;
    this._editing = false;
  }

  #set(key, value) {
    this._draft = { ...this._draft, [key]: value };
  }

  #openConfirm(kind) {
    this._confirm = kind;
  }

  #onConfirmCancel() {
    this._confirm = null;
  }

  #onConfirmDestructive() {
    const kind = this._confirm;
    this._confirm = null;
    if (kind === 'discard') {
      this.#cancelEdit();
      this.#close();
    } else {
      this.#emitDelete(kind);
    }
  }

  /** The 19 editable fields off the draft — identical for a save and a create, which is exactly
   *  why CMD_ADD_MATERIAL takes the same patch shape as CMD_SAVE_MATERIAL. */
  #buildPatch() {
    /** @type {MaterialPatch} */
    const patch = {};
    for (const key of EDITABLE_KEYS) patch[key] = this._draft[key];
    return patch;
  }

  #onSaveClick() {
    this.dispatchEvent(new CustomEvent('material-save', {
      detail: { id: this.material.id, patch: this.#buildPatch() },
      bubbles: true,
      composed: true,
    }));
  }

  /** materialCode/materialName deliberately stay out of COERCE/EDITABLE_KEYS — they never belong
   *  in a patch (see MaterialJson's class Javadoc). The code travels as CMD_ADD_MATERIAL's own
   *  top-level field instead of inside the patch. */
  #onCreateClick() {
    this.dispatchEvent(new CustomEvent('material-create', {
      detail: { materialCode: this._draft.materialCode, patch: this.#buildPatch() },
      bubbles: true,
      composed: true,
    }));
  }

  /** Keeps materialCode and its display half (materialName) in lockstep, so the Material row
   *  never disagrees with itself mid-edit. */
  #onMaterialTypeChange(e) {
    const code = e.target.value;
    const option = this.materialTypes.find((t) => t.code === code);
    // a brand-new material's fan settings are its type's defaults until edited, so they follow the type
    this._draft = { ...this._draft, ...option?.cooling, materialCode: code, materialName: option?.name ?? code };
  }

  /** The default part-cooling settings of the material type being viewed, or `{}` if the type list
   *  hasn't loaded — in which case no "default" hint is shown rather than a wrong one. */
  get _typeCooling() {
    const option = (this.materialTypes ?? []).find((t) => t.code === this._view.materialCode);
    return option?.cooling ?? {};
  }

  #emitDelete(mode) {
    this.dispatchEvent(new CustomEvent('material-delete', {
      detail: { id: this.material.id, mode },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.material) return html``;
    const m = this.material;
    // While creating, the header identity reads through the draft so the title and swatch track
    // what's being typed/picked; for a real material it keeps reading `material`, unchanged.
    const head = this.creating ? this._view : m;
    const color = cssColour(head.displayColourHex);
    const title = this.creating ? (String(head.name ?? '').trim() || 'New material') : head.name;
    const definitionLabel = DEFINITION_LABEL[m.origin];
    const tone = DEFINITION_TONE[m.origin] || 'neutral';

    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label=${title}>
          <div class="header">
            <div>
              <h2 class="title">
                <span class="swatch" style="background:${color}"></span>
                ${title}
              </h2>
              <div class="subtitle">
                ${m.origin !== 'DEFAULT' ? html`<rbx-pill tone=${tone}>${definitionLabel} material</rbx-pill>` : ''}
              </div>
            </div>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>
          <div class="body">
            <div class="section-title">Definition</div>
            <div class="columns">
              <div>
                <!-- No real id exists yet while creating (the real one is minted server-side on
                     save, and would never match a fabricated client-side placeholder) — see the
                     class Javadoc. -->
                ${this.creating ? '' : this._row('ID', html`<span class="mono">${m.id}</span>`)}
                ${this._field('Name', 'name', { width: 220, locked: this._identityLocked })}
              </div>
              <div>
                ${this._field('Brand', 'brand', { width: 170, locked: this._identityLocked })}
                ${this._field('Category', 'category', { width: 170, locked: this._identityLocked })}
              </div>
            </div>

            <div class="tab-bar">
              <rbx-tabs .items=${TABS} value=${this._tab} @tab-change=${this.#onTabChange}></rbx-tabs>
            </div>

            ${this._tab === 'physical' ? html`
              <div class="columns">
                <div>
                  ${this.creating ? this._materialTypeRow() : this._row('Material', m.materialName)}
                  ${this._field('Diameter', 'diameterMm', { suffix: ' mm', width: NUMERIC_WIDTH, numeric: true })}
                  ${this._colourRow()}
                </div>
                <div>
                  ${this._field('Length', 'defaultLengthM', { suffix: ' m', width: NUMERIC_WIDTH, numeric: true })}
                  ${this._filledRow()}
                </div>
              </div>
            ` : ''}

            ${this._tab === 'temps' ? html`
              <div class="temp-header">
                <span></span><span>First layer</span><span>Other layers</span>
              </div>
              ${this._tempPairRow('Nozzle', 'firstLayerNozzleTemperatureC', 'nozzleTemperatureC')}
              ${this._tempPairRow('Bed', 'firstLayerBedTemperatureC', 'bedTemperatureC')}
              ${this._field('Ambient', 'ambientTemperatureC', { suffix: ' °C', width: NUMERIC_WIDTH, numeric: true })}
            ` : ''}

            ${this._tab === 'cooling' ? this._renderCooling() : ''}

            ${this._tab === 'flow' ? html`
              ${this._trimRow('Extrusion trim', 'filamentMultiplier')}
              ${this._trimRow('Print speed trim', 'feedRateMultiplier')}
            ` : ''}
          </div>
          ${this._renderFooter(m)}
        </div>
      </div>
      ${this._confirm ? this._renderConfirm(m) : ''}
    `;
  }

  /** The part-cooling fan: a Material-owned default per type, overridable per material. The speed
   *  fields are display-only while the fan is off — a value there would be dead weight. */
  _renderCooling() {
    const off = !this._view.fanEnabled;
    const opts = { suffix: ' %', width: NUMERIC_WIDTH, numeric: true, locked: off };
    return html`
      <div class="columns">
        <div>
          ${this._fanEnabledRow()}
          ${this._field('Regular speed', 'fanSpeedMinPct', { ...opts, typeDefault: this._typeCooling.fanSpeedMinPct })}
          ${this._field('Maximum speed', 'fanSpeedMaxPct', { ...opts, typeDefault: this._typeCooling.fanSpeedMaxPct })}
        </div>
        <div>
          ${this._field('Bridge speed', 'bridgeFanSpeedPct', { ...opts, typeDefault: this._typeCooling.bridgeFanSpeedPct })}
          ${this._field('Full speed at layer', 'fanFullLayer', {
            width: NUMERIC_WIDTH, numeric: true, locked: off, typeDefault: this._typeCooling.fanFullLayer,
          })}
        </div>
      </div>
    `;
  }

  /** Same branchless toggle shape as {@link _filledRow}. */
  _fanEnabledRow() {
    const value = this._view.fanEnabled;
    const original = this.material.original;
    const flagged = this._overridden('fanEnabled');
    const typeDefault = this._typeCooling.fanEnabled;
    return this._row(
      'Cooling fan',
      html`
        <rbx-toggle
          ?checked=${value}
          ?disabled=${!this._editing}
          @toggle-change=${(e) => this.#set('fanEnabled', e.detail.checked)}
        ></rbx-toggle>
        ${flagged ? html`<span class="chip">was ${original.fanEnabled ? 'On' : 'Off'}</span>` : ''}
        ${!flagged && typeDefault !== undefined && value !== typeDefault
          ? html`<span class="hint">default ${typeDefault ? 'on' : 'off'}</span>` : ''}
      `,
      flagged,
    );
  }

  _renderFooter(m) {
    if (this.creating) {
      return html`
        <div class="footer">
          <div class="footer-left">
            ${this.errorMessage ? html`<div class="write-error" role="alert">${this.errorMessage}</div>` : ''}
            <rbx-button variant="outlined" @click=${this.#close}>Cancel</rbx-button>
          </div>
          <div class="footer-right">
            <rbx-button
              variant="primary"
              ?disabled=${!this._createValid || this.saving}
              @click=${this.#onCreateClick}
            >${this.saving ? 'Creating…' : 'Create material'}</rbx-button>
          </div>
        </div>
      `;
    }
    return html`
      <div class="footer">
        <div class="footer-left">
          ${this.errorMessage ? html`<div class="write-error" role="alert">${this.errorMessage}</div>` : ''}
          ${this._editing
            ? html`<rbx-button variant="outlined" @click=${this.#cancelEdit}>Cancel</rbx-button>`
            : html`<rbx-button variant="outlined" @click=${this.#close}>Close</rbx-button>`}
        </div>
        <div class="footer-right">
          ${this._editing
            ? html`
                <rbx-button
                  variant="primary"
                  ?disabled=${!this._dirty || this.saving}
                  @click=${this.#onSaveClick}
                >${this.saving ? 'Saving…' : 'Save changes'}</rbx-button>
              `
            : html`
                ${m.resettable
                  ? html`<rbx-button variant="destructiveOutline" @click=${() => this.#openConfirm('reset')}>Reset to base</rbx-button>`
                  : ''}
                ${(m.deletable && !m.resettable)
                  ? html`<rbx-button variant="destructiveOutline" @click=${() => this.#openConfirm('delete')}>Delete material</rbx-button>`
                  : ''}
                <rbx-button class="js-primary-btn" variant="primary" @click=${this.#enterEdit}>
                  ${m.origin === 'DEFAULT' ? 'Override material' : 'Edit material'}
                </rbx-button>
              `}
        </div>
      </div>
    `;
  }

  _renderConfirm(m) {
    const spec = typeof CONFIRMS[this._confirm] === 'function'
      ? CONFIRMS[this._confirm](m.name)
      : CONFIRMS[this._confirm];
    return html`
      <div class="scrim confirm" @click=${this.#onConfirmScrimClick}>
        <div class="confirm-dialog" role="alertdialog" aria-modal="true" aria-label=${spec.title}>
          <div class="confirm-title">${spec.title}</div>
          <div class="confirm-footer">
            <span></span>
            <div class="footer-right">
              <rbx-button class="js-cancel" variant="outlined" @click=${this.#onConfirmCancel}>Cancel</rbx-button>
              <rbx-button variant="destructiveOutline" @click=${this.#onConfirmDestructive}>${spec.action}</rbx-button>
            </div>
          </div>
        </div>
      </div>
    `;
  }

  /**
   * Whether `key` was overridden from {@link material}'s shadowed default (Rule B-5: the diff
   * itself is trivial once Java hands over both values). Compares against {@link _view}, not
   * {@link material}, so a chip live-updates toward or away from the base value while editing.
   */
  _overridden(key) {
    const original = this.material.original;
    return original != null && original[key] !== this._view[key];
  }

  /** A plain label/value row, with no override-chip capability (mirrors the design's `kv()`). */
  _row(label, value, flagged = false) {
    return html`
      <div class="row">
        <div class="row-label ${flagged ? 'flagged' : ''}">${label}</div>
        <div class="row-value">${value}</div>
      </div>
    `;
  }

  /**
   * A label/value row for one editable field, showing a "was X" chip when the bundled default
   * this material shadows had a different value. In edit mode, renders a `text-input` bound
   * through {@link COERCE} instead of the formatted value.
   */
  _field(label, key, { suffix = '', width, mono, format, numeric = false, locked = false, typeDefault } = {}) {
    const value = this._view[key];
    const fmt = (v) => (format ? format(v) : v) + (format ? '' : suffix);
    const original = this.material.original;
    const flagged = this._overridden(key);
    const bounds = BOUNDS[key];
    const commit = (e) => this.#set(key, COERCE[key](e.detail.value));
    const content = this._editing && !locked
      ? bounds
        ? html`
            <text-input
              style="margin-left:-10px; --text-input-font-size: var(--fs-12)"
              .value=${String(value)}
              .suffix=${suffix}
              .width=${width}
              .min=${bounds.min}
              .max=${bounds.max}
              .step=${bounds.step}
              ?mono=${mono}
              type=${numeric ? 'number' : 'text'}
              @input-commit=${commit}
            ></text-input>
          `
        : html`
            <text-input
              style="margin-left:-10px; --text-input-font-size: var(--fs-12)"
              .value=${String(value)}
              .suffix=${suffix}
              .width=${width}
              ?mono=${mono}
              type=${numeric ? 'number' : 'text'}
              @input-change=${commit}
            ></text-input>
          `
      : html`${fmt(value)}`;
    // a value that differs from the material type's default says so (muted), unless an override chip already does
    const hint = !flagged && typeDefault !== undefined && value !== typeDefault
      ? html`<span class="hint">default ${fmt(typeDefault)}</span>` : '';
    return this._row(
      label,
      html`${content}${flagged ? html`<span class="chip">was ${fmt(original[key])}</span>` : ''}${hint}`,
      flagged,
    );
  }

  /** The one field whose editability differs between creating and editing a real material: a
   *  real material's type is fixed (a reel-EEPROM wire code, never user-editable post-creation —
   *  see MaterialJson's class Javadoc), but a brand-new one has to pick one. Styled as the
   *  design's `native` Select variant via a plain `<select>` — see new-material-modal.js's class
   *  Javadoc for why that isn't a ported select.js. */
  _materialTypeRow() {
    const types = [...this.materialTypes].sort((a, b) => a.name.localeCompare(b.name));
    const code = this._view.materialCode;
    return this._row('Material', html`
      <select
        class="type-select"
        style="margin-left:-10px"
        ?disabled=${types.length === 0}
        @change=${this.#onMaterialTypeChange}
      >
        ${types.length
          ? types.map((t) => html`<option value=${t.code} ?selected=${t.code === code}>${t.name}</option>`)
          : html`<option>Loading…</option>`}
      </select>
    `);
  }

  _colourRow() {
    const value = this._view.displayColourHex;
    const hex = (value || '').toUpperCase();
    const original = this.material.original;
    const flagged = this._overridden('displayColourHex');
    const content = this._editing
      ? html`<colour-field .value=${value} @colour-change=${(e) => this.#set('displayColourHex', e.detail.value)}></colour-field>`
      : html`
          <span class="colour-dot" style="background:${cssColour(value)}"></span>
          <span class="mono">${hex}</span>
        `;
    return this._row(
      'Colour',
      html`${content}${flagged
        ? html`<span class="chip">was #${(original.displayColourHex || '').toUpperCase()}</span>`
        : ''}`,
      flagged,
    );
  }

  /** Branchless: a `<rbx-toggle>` that's simply `disabled` in view mode (Rule L-5: no separate
   *  read-only markup to keep in sync with the interactive version). */
  _filledRow() {
    const value = this._view.filled;
    const original = this.material.original;
    const flagged = this._overridden('filled');
    return this._row(
      'Filled',
      html`
        <rbx-toggle
          ?checked=${value}
          ?disabled=${!this._editing}
          @toggle-change=${(e) => this.#set('filled', e.detail.checked)}
        ></rbx-toggle>
        ${flagged ? html`<span class="chip">was ${original.filled ? 'Yes' : 'No'}</span>` : ''}
      `,
      flagged,
    );
  }

  /** Branchless, same reasoning as {@link _filledRow}. */
  _trimRow(label, key) {
    const value = Number(this._view[key]);
    const fmt = (v) => Number(v).toFixed(2) + '×';
    const original = this.material.original;
    const flagged = this._overridden(key);
    return this._row(
      label,
      html`
        <rbx-slider
          min=${TRIM_MIN} max=${TRIM_MAX} step="0.01"
          .value=${value} display=${fmt(value)}
          ?disabled=${!this._editing}
          @slider-change=${(e) => this.#set(key, e.detail.value)}
        ></rbx-slider>
        ${flagged ? html`<span class="chip">was ${fmt(original[key])}</span>` : ''}
      `,
      flagged,
    );
  }

  _tempCell(key) {
    const value = this._view[key];
    const original = this.material.original;
    const flagged = this._overridden(key);
    const bounds = BOUNDS[key];
    const commit = (e) => this.#set(key, COERCE[key](e.detail.value));
    const content = this._editing
      ? bounds
        ? html`
            <text-input
              style="margin-left:-10px; --text-input-font-size: var(--fs-12)"
              .value=${String(value)}
              suffix=" °C"
              .width=${NUMERIC_WIDTH}
              .min=${bounds.min}
              .max=${bounds.max}
              .step=${bounds.step}
              type="number"
              @input-commit=${commit}
            ></text-input>
          `
        : html`
            <text-input
              style="margin-left:-10px; --text-input-font-size: var(--fs-12)"
              .value=${String(value)}
              suffix=" °C"
              .width=${NUMERIC_WIDTH}
              type="number"
              @input-change=${commit}
            ></text-input>
          `
      : html`<span>${value}°C</span>`;
    return html`
      <div class="row-value">
        ${content}
        ${flagged ? html`<span class="chip">was ${original[key]}°C</span>` : ''}
      </div>
    `;
  }

  _tempPairRow(label, keyFirst, keyRest) {
    const flagged = this._overridden(keyFirst) || this._overridden(keyRest);
    return html`
      <div class="row temps">
        <div class="row-label ${flagged ? 'flagged' : ''}">${label}</div>
        ${this._tempCell(keyFirst)}
        ${this._tempCell(keyRest)}
      </div>
    `;
  }
}

customElements.define('material-detail-dialog', MaterialDetailDialog);
