import { LitElement, html, css, nothing } from 'lit';
import '../design-system/side-panel-section.js';
import '../design-system/rbx-slider.js';
import '../design-system/rbx-toggle.js';
import '../design-system/rbx-button.js';
import './advanced-print-settings-dialog.js';
import { isOverridden, modeKeys, sameValue, spiralizeChanges } from './advanced-print-settings.js';
import { bridge } from '../bridge/java-bridge.js';
import { nativeSelectBase } from '../design-system/native-select-styles.js';

/** @typedef {import('../bridge/bridge-contract.js').PrintProfileState} PrintProfileState */

/** Why the panel is unusable, by `PrintProfileState#unavailable`. */
const UNAVAILABLE = {
  noPrinter: 'Select a printer to choose a profile',
  noProject: 'Open a project to choose a profile',
  noHead: 'Fit a print head to choose a profile',
  noProfiles: 'No profiles for the fitted print head',
};

const ADHESION = [
  ['none', 'None'],
  ['skirt', 'Skirt'],
  ['brim', 'Brim'],
  ['raft', 'Raft'],
];

/** The Supports picker's choices: "none" is `support_enable` off, the rest are `support_structure`. */
const SUPPORTS = [
  ['none', 'None'],
  ['normal', 'Normal'],
  ['tree', 'Tree'],
];

/**
 * `support` is not a Cura id: the Supports picker folds `support_enable` and `support_structure`
 * into one choice, so it counts as one setting and resets both.
 */
const SUPPORT_KEYS = ['support_enable', 'support_structure'];

/**
 * Cura ids a "N settings changed" count and "Reset all" cover, per mode (spiralize itself is the
 * mode): this panel's own controls plus every setting the Advanced dialog shows for the mode, so
 * an override made there is counted and reset here too. `support_enable`/`support_structure` are
 * covered by the folded `support` entry instead (regular mode only; the dialog shows neither while
 * spiralizing).
 */
const PANEL_KEYS = {
  regular: ['layer_height', 'infill_sparse_density', 'wall_line_count', 'support', 'adhesion_type', 'ironing_enabled'],
  spiral: ['layer_height', 'bottom_layers', 'smooth_spiralized_contours', 'adhesion_type', 'wall_line_width', 'wall_extruder_nr'],
};
const keysFor = (spiral, valueOf) => [...new Set([
  ...PANEL_KEYS[spiral ? 'spiral' : 'regular'],
  ...modeKeys(spiral, valueOf).filter((k) => !SUPPORT_KEYS.includes(k) && k !== 'magic_spiralize'),
])];

/** Wall thickness slider's upper bound and bottom thickness's, mm (from the design). */
const MAX_WALL_THICKNESS = 2.4;
const MAX_BOTTOM_THICKNESS = 3;

const round2 = (n) => Math.round(n * 100) / 100;
const mm1 = (n) => `${n.toFixed(1)} mm`;
const mm2 = (n) => `${n.toFixed(2)} mm`;

/**
 * `<print-settings-section .state=${printProfiles}>` — the Prepare screen's "Print settings"
 * panel. Ported from the print-settings half of `ui_kits/rbxslicer/Prepare.jsx`: a profile
 * picker, "N settings changed from profile · Reset all", a Spiralize toggle, then the sections
 * for the current mode — Quality / Strength / Build, or Quality / Shape / Build while spiralizing.
 * Every control shows where the selected profile's own value sits and offers a reset.
 *
 * Reads `AppState#printProfiles` (passed in) and never decides anything itself: the profile
 * picker and every override are bridge calls (`setPrintProfile` / `setPrintSettings`) made under
 * one in-flight lock, the controls only ever show what Java pushes back, and a refusal snaps them
 * back and shows under the Spiralize row. The one local thing is a slider's value *while it is
 * being dragged* — shown until the write lands (or fails), written once on release
 * (`slider-commit`), not on every move.
 *
 * Units, because Cura stores counts and the design shows millimetres: wall thickness is
 * `wall_line_count` × wall line width, bottom thickness is `bottom_layers` × layer height, so
 * those two sliders move through counts and display the product. Changing layer height while
 * spiralizing re-snaps `bottom_layers` in the same write so the bottom keeps (at least) its
 * thickness, as the design does.
 *
 * An **Advanced settings** button at the foot of the panel opens `advanced-print-settings-dialog.js`
 * (net-new, no design source): a curated, Cura-category-grouped set of further overrides, edited as
 * a draft and written by one `setPrintSettings` on Apply. "N settings changed" and Reset all cover
 * every setting that dialog shows for the current mode, not just this panel's own controls.
 *
 * Deltas from the design: the profiles are the real per-head list, not "Standard 0.2"-style
 * names; the **Wall nozzle** picker exists only on a single-material head with two nozzle sizes
 * (`state.wallNozzles`, one diameter per nozzle) and chooses the nozzle the whole spiralised print
 * uses — the host reroutes bottom, wall and skirt to it (`rbxslicer-workflow`'s
 * `WholePrintNozzle`). A native `<select>` is used for the profile, supports and adhesion pickers — the documented
 * `Select.jsx` exception (see rbxslicer-ui/CLAUDE.md).
 *
 * With nothing to choose (no printer / project / head / profiles) the picker is disabled with the
 * reason as its title and a dim note, and the settings sections are not shown ("the app never
 * hides an unavailable action", Rule L-9, applied to the one action that exists then).
 */
class PrintSettingsSection extends LitElement {
  static properties = {
    /** @type {?PrintProfileState} */
    state: { type: Object },
    /** @type {Object<string, import('../bridge/bridge-contract.js').PrintSettingSpec>} `AppState#printSettingSpecs`, for the Advanced dialog */
    specs: { type: Object },
    _busy: { state: true },
    _error: { state: true },
    /** @type {Object<string, number>} slider values mid-drag, by control name */
    _pending: { state: true },
    _advancedOpen: { state: true },
    /** The Advanced dialog's last refusal, kept apart from `_error` (which shows under the Spiralize row, behind the dialog). */
    _advancedError: { state: true },
  };

  static styles = css`
    :host {
      display: block;
    }

    .head {
      padding-bottom: 0;
    }

    .row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: var(--sp-5);
      padding: 6px 0;
    }
    .row.spiralize {
      padding-bottom: 10px;
    }

    label,
    .row-label {
      display: flex;
      align-items: center;
      gap: 6px;
      font-size: var(--fs-12);
      color: var(--text-2);
    }
    .row-label.stacked {
      flex-direction: column;
      align-items: flex-start;
      gap: 2px;
    }
    .sub {
      font-size: var(--fs-11);
      color: var(--text-3);
    }

    .control {
      display: flex;
      align-items: center;
      gap: 6px;
    }
    select {
      ${nativeSelectBase}
      min-width: 0;
      max-width: 180px;
      padding: 4px 6px;
    }
    select:disabled {
      cursor: not-allowed;
      opacity: 0.6;
    }
    select.modified {
      color: var(--info);
    }

    .dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: var(--info);
      flex-shrink: 0;
    }

    .changed {
      display: flex;
      align-items: center;
      gap: 6px;
      height: 22px;
      padding: 0 0 4px;
      font-size: var(--fs-11);
      color: var(--text-3);
      visibility: hidden;
    }
    .changed.visible {
      visibility: visible;
    }
    .changed .text {
      flex: 1;
    }
    .changed button {
      padding: 2px 6px;
      border: 0;
      border-radius: var(--r-sm);
      background: transparent;
      font: inherit;
      font-weight: var(--fw-medium);
      color: var(--info);
      cursor: pointer;
    }
    .changed button:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .changed button:disabled {
      cursor: not-allowed;
      opacity: 0.6;
    }

    .advanced {
      display: flex;
      padding-top: 10px;
    }
    .advanced rbx-button {
      width: 100%;
    }

    .note,
    .error {
      font-size: var(--fs-12);
    }
    .note {
      color: var(--text-3);
    }
    .note.small {
      padding: 6px 0 2px;
      font-size: var(--fs-11);
      text-wrap: pretty;
    }
    .error {
      color: var(--danger);
    }
  `;

  constructor() {
    super();
    this.state = null;
    this._busy = false;
    this._error = '';
    this._pending = {};
    this.specs = {};
    this._advancedOpen = false;
    this._advancedError = '';
  }

  willUpdate(changed) {
    // A push landed: whatever was being previewed is now either the real value or was refused.
    if (changed.has('state') && Object.keys(this._pending).length) this._pending = {};
    // The project, printer or head went away under an open dialog: close it rather than have it reappear later.
    if (changed.has('state') && this._advancedOpen && !this.state?.settings) this._advancedOpen = false;
  }

  // ---- state access -------------------------------------------------------------------------

  #value(key) {
    if (key === 'support') return this.#supportChoice('value');
    return this.state?.settings?.[key]?.value;
  }

  #profileValue(key) {
    if (key === 'support') return this.#supportChoice('profileValue');
    return this.state?.settings?.[key]?.profileValue;
  }

  /** The Supports picker's choice, from `support_enable` and `support_structure` (`field`: `value` or `profileValue`). */
  #supportChoice(field) {
    const settings = this.state?.settings;
    if (!settings?.support_enable?.[field]) return 'none';
    return settings.support_structure?.[field] ?? 'normal';
  }

  #modified(key) {
    if (key === 'support') return !sameValue(this.#value(key), this.#profileValue(key));
    return isOverridden(this.state?.settings?.[key]);
  }

  get #spiral() {
    return this.#value('magic_spiralize') === true;
  }

  // ---- writes -------------------------------------------------------------------------------

  /**
   * One write at a time; a failure is shown under the Spiralize row until the next attempt.
   * Resolves `true` when the write landed, `false` when it was refused or skipped.
   */
  async #run(label, write) {
    if (this._busy) return false;
    this._error = '';
    this._busy = true;
    try {
      await write();
      return true;
    } catch (err) {
      console.error(`${label} failed:`, err);
      this._error = err.message;
      this._pending = {};
      return false;
    } finally {
      this._busy = false;
    }
  }

  #set(overrides) {
    return this.#run('setPrintSettings', () => bridge.setPrintSettings(overrides));
  }

  #clear(...keys) {
    const ids = keys.flatMap((k) => (k === 'support' ? SUPPORT_KEYS : [k]));
    return this.#set(Object.fromEntries(ids.map((k) => [k, null])));
  }

  #onProfile(e) {
    const select = e.target;
    return this.#run('setPrintProfile', async () => {
      try {
        await bridge.setPrintProfile(select.value);
      } catch (err) {
        select.value = this.state?.selectedId ?? '';
        throw err;
      }
    });
  }

  #onSupports(choice) {
    if (choice === 'none') return this.#set({ support_enable: false, support_structure: null });
    return this.#set({ support_enable: true, support_structure: choice });
  }

  #openAdvanced() {
    this._advancedError = '';
    this._advancedOpen = true;
  }

  /** One all-or-nothing write of the dialog's draft; a refusal keeps the dialog (and its draft) open. */
  async #onAdvancedApply(e) {
    const ok = await this.#run('setPrintSettings', () => bridge.setPrintSettings(e.detail.overrides));
    if (ok) {
      this._advancedOpen = false;
      return;
    }
    this._advancedError = this._error || 'The settings could not be applied';
    this._error = '';
  }

  #preview(name, value) {
    this._pending = { ...this._pending, [name]: value };
  }

  /** A layer-height change while spiralizing keeps the bottom at least as thick as it was. */
  #commitLayerHeight(layer) {
    const overrides = { layer_height: layer };
    if (this.#spiral) {
      const thickness = this.#value('bottom_layers') * this.#value('layer_height');
      const maxBottom = Math.floor(MAX_BOTTOM_THICKNESS / layer + 1e-6);
      overrides.bottom_layers = Math.min(maxBottom, Math.ceil(thickness / layer - 1e-6));
    }
    return this.#set(overrides);
  }

  // ---- rendering ----------------------------------------------------------------------------

  #dot(modified, profileText) {
    return modified ? html`<span class="dot" title=${`Changed from profile (${profileText})`}></span>` : nothing;
  }

  #layerHeight() {
    const value = this._pending.layer ?? this.#value('layer_height');
    const profile = this.#profileValue('layer_height');
    return html`
      <rbx-slider label="Layer height" min="0.05" max="0.3" step="0.01" ?disabled=${this._busy}
        .value=${value} display=${mm2(value)} .marks=${['0.05', '0.30']}
        .profileValue=${profile} profile-display=${mm2(profile)}
        @slider-change=${(e) => this.#preview('layer', e.detail.value)}
        @slider-commit=${(e) => this.#commitLayerHeight(e.detail.value)}
        @slider-reset=${() => this.#clear('layer_height')}></rbx-slider>
    `;
  }

  /** A slider over a Cura count whose label shows the count × `unitMm` thickness. */
  #thicknessSlider({ label, name, key, unitKey, minCount, maxMm, decimals }) {
    const unit = this.#value(unitKey);
    const profileUnit = this.#profileValue(unitKey);
    const count = this._pending[name] ?? this.#value(key);
    const profileCount = this.#profileValue(key);
    const fmt = (n) => `${n.toFixed(decimals)} mm`;
    const max = Math.max(Math.floor(maxMm / unit + 1e-6), minCount, count, profileCount);
    return html`
      <rbx-slider label=${label} min=${minCount} max=${max} step="1" ?disabled=${this._busy}
        .value=${count} display=${fmt(count * unit)}
        .profileValue=${profileCount} profile-display=${fmt(profileCount * profileUnit)}
        @slider-change=${(e) => this.#preview(name, e.detail.value)}
        @slider-commit=${(e) => this.#set({ [key]: e.detail.value })}
        @slider-reset=${() => this.#clear(key)}></rbx-slider>
    `;
  }

  #toggleRow(label, key) {
    const profile = this.#profileValue(key);
    return html`
      <div class="row">
        <label>${label}${this.#dot(this.#modified(key), profile ? 'on' : 'off')}</label>
        <rbx-toggle ?checked=${this.#value(key)} label=${label} ?disabled=${this._busy}
          @toggle-change=${(e) => this.#set({ [key]: e.detail.checked })}></rbx-toggle>
      </div>
    `;
  }

  #supportsRow() {
    const value = this.#value('support');
    const profile = this.#profileValue('support');
    const modified = this.#modified('support');
    return html`
      <div class="row">
        <label for="supports">Supports</label>
        <div class="control">
          ${this.#dot(modified, profile)}
          <select id="supports" class=${modified ? 'modified' : ''} ?disabled=${this._busy}
            @change=${(e) => this.#onSupports(e.target.value)}>
            ${SUPPORTS.map(([id, name]) => html`
              <option value=${id} ?selected=${id === value}>${id === profile ? `${name} (profile)` : name}</option>`)}
          </select>
        </div>
      </div>
    `;
  }

  #adhesionRow() {
    const value = this.#value('adhesion_type');
    const profile = this.#profileValue('adhesion_type');
    const modified = this.#modified('adhesion_type');
    return html`
      <div class="row">
        <label for="adhesion">Adhesion</label>
        <div class="control">
          ${this.#dot(modified, profile)}
          <select id="adhesion" class=${modified ? 'modified' : ''} ?disabled=${this._busy}
            @change=${(e) => this.#set({ adhesion_type: e.target.value })}>
            ${ADHESION.map(([id, name]) => html`
              <option value=${id} ?selected=${id === value}>${id === profile ? `${name} (profile)` : name}</option>`)}
          </select>
        </div>
      </div>
    `;
  }

  #wallNozzleRow(nozzles) {
    const value = this.#value('wall_extruder_nr');
    const profile = this.#profileValue('wall_extruder_nr');
    const modified = this.#modified('wall_extruder_nr');
    return html`
      <div class="row">
        <span class="row-label">Wall nozzle</span>
        <div class="control">
          ${this.#dot(modified, mm1(nozzles[profile] ?? nozzles[0]))}
          <select class=${modified ? 'modified' : ''} aria-label="Wall nozzle" ?disabled=${this._busy}
            @change=${(e) => this.#set({ wall_extruder_nr: Number(e.target.value) })}>
            ${nozzles.map((diameter, index) => html`
              <option value=${index} ?selected=${index === value}>${index === profile ? `${mm1(diameter)} (profile)` : mm1(diameter)}</option>`)}
          </select>
        </div>
      </div>
    `;
  }

  #wallLineWidth(nozzle) {
    const profile = this.#profileValue('wall_line_width');
    const value = this._pending.lineWidth ?? this.#value('wall_line_width');
    // A profile can sit outside the nozzle-relative range (e.g. a draft that prints 0.8 mm lines
    // from a 0.3 mm nozzle), so the range always covers it and the current value.
    const min = Math.min(round2(nozzle * 0.75), profile, value);
    const max = Math.max(round2(nozzle * 1.5), profile, value);
    return html`
      <rbx-slider label="Wall line width" min=${min} max=${max} step="0.01" ?disabled=${this._busy}
        .value=${value} display=${mm2(value)} .marks=${[min.toFixed(2), max.toFixed(2)]}
        .profileValue=${profile} profile-display=${mm2(profile)}
        @slider-change=${(e) => this.#preview('lineWidth', e.detail.value)}
        @slider-commit=${(e) => this.#set({ wall_line_width: round2(e.detail.value) })}
        @slider-reset=${() => this.#clear('wall_line_width')}></rbx-slider>
    `;
  }

  #advancedButton() {
    return html`
      <div class="advanced">
        <rbx-button variant="outlined" ?disabled=${this._busy} @click=${this.#openAdvanced}>Advanced settings</rbx-button>
      </div>
    `;
  }

  #advancedDialog(spiral) {
    return html`
      <advanced-print-settings-dialog ?open=${this._advancedOpen} .settings=${this.state.settings}
        .specs=${this.specs} ?spiral=${spiral} ?busy=${this._busy} .error=${this._advancedError}
        @apply=${this.#onAdvancedApply} @cancel=${() => { this._advancedOpen = false; }}></advanced-print-settings-dialog>
    `;
  }

  #regularSections() {
    const infill = this._pending.infill ?? this.#value('infill_sparse_density');
    const infillProfile = this.#profileValue('infill_sparse_density');
    return html`
      <side-panel-section title="Quality">${this.#layerHeight()}</side-panel-section>
      <side-panel-section title="Strength">
        <rbx-slider label="Infill" min="0" max="100" step="1" ?disabled=${this._busy}
          .value=${infill} display=${`${infill}%`}
          .profileValue=${infillProfile} profile-display=${`${infillProfile}%`}
          @slider-change=${(e) => this.#preview('infill', e.detail.value)}
          @slider-commit=${(e) => this.#set({ infill_sparse_density: e.detail.value })}
          @slider-reset=${() => this.#clear('infill_sparse_density')}></rbx-slider>
        ${this.#thicknessSlider({
          label: 'Wall thickness', name: 'walls', key: 'wall_line_count', unitKey: 'wall_line_width',
          minCount: 1, maxMm: MAX_WALL_THICKNESS, decimals: 1,
        })}
      </side-panel-section>
      <side-panel-section title="Build" last>
        ${this.#supportsRow()}
        ${this.#adhesionRow()}
        ${this.#toggleRow('Ironing', 'ironing_enabled')}
        ${this.#advancedButton()}
      </side-panel-section>
    `;
  }

  #spiralSections() {
    const wallNozzles = this.state.wallNozzles ?? [];
    const nozzle = this.state.wallNozzleDiameter ?? null;
    return html`
      <side-panel-section title="Quality">${this.#layerHeight()}</side-panel-section>
      <side-panel-section title="Shape">
        ${wallNozzles.length > 1 ? this.#wallNozzleRow(wallNozzles) : nothing}
        ${this.#wallLineWidth(nozzle ?? this.#profileValue('wall_line_width'))}
        ${this.#thicknessSlider({
          label: 'Bottom thickness', name: 'bottom', key: 'bottom_layers', unitKey: 'layer_height',
          minCount: 0, maxMm: MAX_BOTTOM_THICKNESS, decimals: 2,
        })}
        ${this.#toggleRow('Smooth contours', 'smooth_spiralized_contours')}
      </side-panel-section>
      <side-panel-section title="Build" last>
        ${this.#adhesionRow()}
        <div class="note small">
          Infill, top layers and supports are off while spiralizing. Walls print as one line.
        </div>
        ${this.#advancedButton()}
      </side-panel-section>
    `;
  }

  render() {
    const state = this.state;
    const reason = state ? (state.unavailable ? UNAVAILABLE[state.unavailable] : null) : UNAVAILABLE.noPrinter;
    const options = state?.options ?? [];
    const usable = !reason && Boolean(state.settings);
    const spiral = usable && this.#spiral;
    const keys = keysFor(spiral, usable ? (id) => this.#value(id) : undefined);
    // brim_line_count follows the adhesion pick (PrintSettings.syncBrimLines), so choosing brim counts once
    const changed = usable ? keys.filter((k) => this.#modified(k) && !(k === 'brim_line_count' && this.#modified('adhesion_type'))) : [];
    return html`
      <side-panel-section class=${usable ? 'head' : ''} title="Print settings" ?last=${!usable}>
        <div class="row">
          <label for="profile">Profile</label>
          <select id="profile" ?disabled=${Boolean(reason) || this._busy} title=${reason ?? ''}
            @change=${this.#onProfile}>
            ${options.map((o) => html`
              <option value=${o.id} ?selected=${o.id === state.selectedId}>${o.name}</option>`)}
          </select>
        </div>
        ${reason ? html`<div class="note">${reason}</div>` : nothing}
        ${usable ? html`
          <div class="changed ${changed.length ? 'visible' : ''}" aria-hidden=${changed.length === 0}>
            <span class="dot"></span>
            <span class="text">${changed.length === 1 ? '1 setting' : `${changed.length} settings`} changed from profile</span>
            <button type="button" ?disabled=${this._busy || !changed.length} @click=${() => this.#clear(...changed)}>Reset all</button>
          </div>
          <div class="row spiralize">
            <span class="row-label stacked">Spiralize print<span class="sub">Single continuous outer wall</span></span>
            <rbx-toggle ?checked=${spiral} label="Spiralize print" ?disabled=${this._busy}
              @toggle-change=${(e) => this.#set(e.detail.checked ? spiralizeChanges(this.state.settings) : { magic_spiralize: false })}></rbx-toggle>
          </div>
        ` : nothing}
        ${this._error ? html`<div class="error">${this._error}</div>` : nothing}
      </side-panel-section>
      ${usable ? (spiral ? this.#spiralSections() : this.#regularSections()) : nothing}
      ${usable ? this.#advancedDialog(spiral) : nothing}
    `;
  }
}

customElements.define('print-settings-section', PrintSettingsSection);
