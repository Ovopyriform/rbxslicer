import { LitElement, html, css, nothing } from 'lit';
import { live } from 'lit/directives/live.js';
import '../design-system/rbx-icon.js';
import { effectiveExtruder, nozzleHeaterCount, reelSlotCount } from './printer-hardware.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').ProjectModel} ProjectModel */

const MIN_PERCENT = 10;
const MAX_PERCENT = 1000;
const STEP_PERCENT = 10;

/** `value` clamped to the toolbar's range and rounded to one decimal, as the design does. */
const clampPercent = (value) => Math.min(MAX_PERCENT, Math.max(MIN_PERCENT, Math.round(value * 10) / 10));

/**
 * `<model-toolbar .model=… .printer=…>` — the floating toolbar over the selected model on the
 * Prepare screen: name, material (which loaded reel prints it) and uniform scale. Ported from the
 * design's `Model toolbar.dc.html`, caret included; `<bed-viewport>` positions it over the model.
 *
 * Presentational (Rule L-7): it never calls the bridge and never changes a value locally. It fires
 * bubbling, composed `extruder-change` `{extruder}` and `scale-change` `{scale}` (a factor, 1 =
 * 100%) — only when the value actually differs — plus `delete` (no detail; the trash button, no
 * confirm, per the design) — and what it shows is always the `model` it was
 * given, so the write reaches the screen by the host's push like every other edit.
 *
 * `scalable` (default true) is false for one part of a group: scale belongs to the whole group, so
 * the bar is just name, material and delete. `ungroupable` (default false) is set for a group the
 * user made: the group glyph and an "Ungroup" button sit before delete and fire `ungroup` (no detail).
 * `lockable` (default false) is set for a top-level user group: a padlock toggle right of Ungroup shows
 * `model.locked` (closed when locked) and fires `lock-change` `{locked}` — the value it would
 * become; Arrange packs a locked group as one block even when grouped models are otherwise packed
 * separately. A `model.extruder` of `null` means the model's parts
 * use different reels: the picker reads "Mixed", ticks nothing, and any pick is a change. On a
 * single-heater head only Reel 1 is offered, and any model reads as printing from it
 * (`effectiveExtruder`).
 *
 * Deltas from the design source: reel meta reads "PLA · Reel 1 · 62% remaining" rather than grams
 * (the bridge carries `remainingPct`, not weight), the trigger's caret is the `chevronDown` glyph
 * rather than a unicode `▾` (no unicode as icons), and `busy`/`error` are added for the in-flight
 * write and its failure.
 */
class ModelToolbar extends LitElement {
  static properties = {
    /** @type {?ProjectModel} the selected model */
    model: { type: Object },
    /** @type {?PrinterSummary} the active printer — source of the reels listed */
    printer: { type: Object },
    /** Whether the scale controls show (false for one part of a group). */
    scalable: { type: Boolean },
    /** Whether the Ungroup button shows (a group the user made — never an imported multi-part model). */
    ungroupable: { type: Boolean },
    /** Whether the lock toggle shows (a top-level group the user made). */
    lockable: { type: Boolean },
    /** A write is in flight: every control is disabled. */
    busy: { type: Boolean },
    /** @type {string} message from the last failed write */
    error: { type: String },
    _menuOpen: { state: true },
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
    .name {
      max-width: 180px;
      min-width: 0;
      padding: 0 6px 0 8px;
      overflow: hidden;
      text-overflow: ellipsis;
      font-weight: 500;
    }
    .sep {
      width: var(--hairline);
      align-self: stretch;
      margin: 4px 0;
      background: var(--border-2);
    }
    .picker {
      position: relative;
    }
    button {
      font: inherit;
      color: inherit;
      border: 0;
      cursor: pointer;
    }
    button:disabled {
      cursor: default;
      opacity: 0.5;
    }
    button:focus-visible,
    [role='option']:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .trigger {
      display: flex;
      align-items: center;
      gap: 6px;
      height: 26px;
      padding: 0 6px 0 8px;
      border-radius: var(--r-sm);
      background: var(--surface-2);
    }
    .trigger:hover:not(:disabled),
    .trigger[aria-expanded='true'] {
      background: var(--surface-3);
    }
    .dot {
      width: 12px;
      height: 12px;
      flex: none;
      border-radius: 50%;
      background: var(--surface-3);
      box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.25);
    }
    .type {
      color: var(--text-3);
      font-size: var(--fs-11);
    }
    .listbox {
      position: absolute;
      top: calc(100% + 8px);
      left: -4px;
      z-index: 5;
      width: 264px;
      padding: 4px;
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-md);
      box-shadow: var(--shadow-modal, 0 24px 48px rgba(0, 0, 0, 0.18));
      white-space: normal;
    }
    .eyebrow {
      padding: 6px 8px 4px;
      font-size: var(--fs-10);
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
    }
    [role='option'] {
      display: grid;
      grid-template-columns: 14px minmax(0, 1fr) 14px;
      align-items: center;
      gap: 10px;
      padding: 7px 8px;
      border-radius: var(--r-sm);
      cursor: pointer;
    }
    [role='option'][aria-selected='true'] {
      background: var(--surface-2);
    }
    [role='option']:hover {
      background: var(--surface-2);
    }
    [role='option'] .dot {
      width: 14px;
      height: 14px;
    }
    .opt-text {
      display: flex;
      flex-direction: column;
      gap: 1px;
      min-width: 0;
    }
    .opt-name {
      font-size: var(--fs-12);
      font-weight: 500;
    }
    .opt-meta {
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .check {
      color: var(--text);
    }
    .note {
      margin: 4px 8px;
      padding-top: 8px;
      border-top: var(--hairline) solid var(--border);
      font-size: var(--fs-11);
      line-height: 1.4;
      color: var(--text-3);
    }
    .scale {
      display: flex;
      align-items: center;
      gap: 2px;
    }
    .scale-glyph {
      width: 22px;
      height: 26px;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-3);
    }
    .icon-btn {
      width: 26px;
      height: 26px;
      display: flex;
      align-items: center;
      justify-content: center;
      border-radius: var(--r-sm);
      background: transparent;
      color: var(--text-2);
    }
    .icon-btn:hover:not(:disabled) {
      background: var(--surface-2);
      color: var(--text);
    }
    .ungroup {
      display: flex;
      align-items: center;
      gap: 2px;
    }
    .text-btn {
      height: 26px;
      padding: 0 8px;
      font-weight: 500;
      border-radius: var(--r-sm);
      background: var(--surface-2);
    }
    .text-btn:hover:not(:disabled) {
      background: var(--surface-3);
    }
    .icon-btn.lock[aria-pressed="true"] {
      color: var(--text);
      background: var(--surface-2);
    }
    .icon-btn.delete:hover:not(:disabled) {
      background: var(--danger-bg);
      color: var(--danger);
    }
    label.percent {
      display: flex;
      align-items: center;
      height: 24px;
      padding: 0 6px;
      border-radius: var(--r-sm);
      background: var(--surface-2);
      border: var(--hairline) solid transparent;
      font-family: var(--font-mono);
      font-size: var(--fs-11);
      cursor: text;
    }
    label.percent.focused {
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }
    label.percent input {
      width: 32px;
      padding: 0;
      border: 0;
      outline: none;
      background: transparent;
      font: inherit;
      color: inherit;
      text-align: right;
    }
    label.percent .unit {
      color: var(--text-3);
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

  #onOutsidePointerDown = (e) => {
    if (!e.composedPath().includes(this.renderRoot.querySelector('.picker'))) this._menuOpen = false;
  };

  constructor() {
    super();
    this.model = null;
    this.printer = null;
    this.scalable = true;
    this.ungroupable = false;
    this.lockable = false;
    this.busy = false;
    this.error = '';
    this._menuOpen = false;
    this._draft = null;
    this._focused = false;
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    window.removeEventListener('pointerdown', this.#onOutsidePointerDown, true);
  }

  willUpdate(changed) {
    // A different model (or the pushed-back value) discards any half-typed draft and open menu.
    if (changed.has('model')) {
      const old = changed.get('model');
      if (old?.index !== this.model?.index) this._menuOpen = false;
      this._draft = null;
    }
  }

  updated(changed) {
    if (!changed.has('_menuOpen')) return;
    window.removeEventListener('pointerdown', this.#onOutsidePointerDown, true);
    if (this._menuOpen) window.addEventListener('pointerdown', this.#onOutsidePointerDown, true);
  }

  /** The model's current scale as a percentage, one decimal. */
  get #percent() {
    return Math.round((this.model?.transform?.xScale ?? 1) * 1000) / 10;
  }

  /** Whether the fitted head has one nozzle heater, so only the first reel can print. */
  get #singleHeater() {
    return nozzleHeaterCount(this.printer?.head) === 1;
  }

  /** Present reels among the slots that can print, as `{slot, reel}`. */
  get #reels() {
    const slots = this.#singleHeater ? 1 : reelSlotCount(this.printer);
    const list = [];
    for (let slot = 0; slot < slots; slot++) {
      const reel = this.printer?.reels?.find((r) => r.reel === slot);
      if (reel?.present) list.push({ slot, reel });
    }
    return list;
  }

  #emit(name, detail) {
    this.dispatchEvent(new CustomEvent(name, { detail, bubbles: true, composed: true }));
  }

  #pickReel(slot) {
    this._menuOpen = false;
    const current = this.model?.extruder;
    const shown = this.#singleHeater ? 0 : current === null ? null : (current ?? 0);
    if (slot !== shown) this.#emit('extruder-change', { extruder: slot });
  }

  #setPercent(value) {
    const percent = clampPercent(value);
    this._draft = null;
    if (percent !== this.#percent) this.#emit('scale-change', { scale: percent / 100 });
  }

  #step(direction) {
    const z = this.#percent;
    this.#setPercent(direction > 0
      ? Math.floor(z / STEP_PERCENT) * STEP_PERCENT + STEP_PERCENT
      : Math.ceil(z / STEP_PERCENT) * STEP_PERCENT - STEP_PERCENT);
  }

  #commitDraft() {
    if (this._draft == null) return;
    const value = parseFloat(String(this._draft).replace('%', ''));
    if (Number.isNaN(value)) this._draft = null;
    else this.#setPercent(value);
  }

  #onInputKey(e) {
    if (e.key === 'Enter') {
      this.#commitDraft();
      e.target.blur();
    } else if (e.key === 'Escape') {
      e.stopPropagation(); // reverts the draft; doesn't also deselect the model
      this._draft = null;
      e.target.blur();
    } else if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
      e.preventDefault();
      this.#step(e.key === 'ArrowUp' ? 1 : -1);
    }
  }

  #onMenuKey(e) {
    if (e.key !== 'Escape' || !this._menuOpen) return;
    e.stopPropagation();
    this._menuOpen = false;
    this.renderRoot.querySelector('.trigger')?.focus();
  }

  #onOptionKey(e, slot) {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      this.#pickReel(slot);
    }
  }

  #renderPicker(disabled) {
    const reels = this.#reels;
    const mixed = this.model?.extruder === null && !this.#singleHeater;
    const extruder = mixed ? null : effectiveExtruder(this.printer, this.model?.extruder ?? 0);
    const current = reels.find((r) => r.slot === extruder)?.reel;
    return html`
      <div class="picker" @keydown=${this.#onMenuKey}>
        <button type="button" class="trigger" aria-haspopup="listbox" aria-expanded=${this._menuOpen ? 'true' : 'false'}
          ?disabled=${disabled} @click=${() => { this._menuOpen = !this._menuOpen; }}>
          <span class="dot" style=${current?.colourHex ? `background:#${current.colourHex}` : ''}></span>
          <span>${mixed ? 'Mixed' : current ? current.name : `Reel ${extruder + 1} · empty`}</span>
          ${current?.materialName ? html`<span class="type">${current.materialName}</span>` : nothing}
          <rbx-icon name="chevronDown" size="12"></rbx-icon>
        </button>
        ${this._menuOpen ? html`
          <div class="listbox" role="listbox" aria-label="Loaded materials">
            <div class="eyebrow">Loaded on ${this.printer?.name ?? 'printer'}</div>
            ${reels.map(({ slot, reel }) => html`
              <div role="option" tabindex="0" aria-selected=${slot === extruder ? 'true' : 'false'}
                @click=${() => this.#pickReel(slot)} @keydown=${(e) => this.#onOptionKey(e, slot)}>
                <span class="dot" style=${reel.colourHex ? `background:#${reel.colourHex}` : ''}></span>
                <span class="opt-text">
                  <span class="opt-name">${reel.name}</span>
                  <span class="opt-meta">${[reel.materialName, `Reel ${slot + 1}`,
                    reel.remainingPct == null ? null : `${Math.round(reel.remainingPct)}% remaining`]
                    .filter(Boolean).join(' · ')}</span>
                </span>
                <rbx-icon class="check" name="check" size="14"
                  style=${slot === extruder ? '' : 'opacity:0'}></rbx-icon>
              </div>`)}
            <div class="note">${this.#singleHeater
              ? `${this.printer.head.typeCode} has one nozzle heater — only Reel 1 can be used.`
              : 'Only reels loaded in the printer are listed. Load another reel to print this model in it.'}</div>
          </div>` : nothing}
      </div>`;
  }

  render() {
    if (!this.model) return nothing;
    const disabled = Boolean(this.busy);
    const percent = this.#percent;
    const locked = Boolean(this.model.locked);
    return html`
      ${this.error ? html`<div class="error" role="alert">${this.error}</div>` : nothing}
      <div class="bar" role="toolbar" aria-label="Selected model">
        <span class="name" title=${this.model.name}>${this.model.name}</span>
        <span class="sep"></span>
        ${this.#renderPicker(disabled)}
        ${this.scalable ? html`<span class="sep"></span>
        <div class="scale">
          <span class="scale-glyph" title="Scale"><rbx-icon name="scale" size="12"></rbx-icon></span>
          <button type="button" class="icon-btn" aria-label="Scale down"
            ?disabled=${disabled || percent <= MIN_PERCENT} @click=${() => this.#step(-1)}>
            <rbx-icon name="minus" size="12"></rbx-icon>
          </button>
          <label class="percent ${this._focused ? 'focused' : ''}">
            <input type="text" inputmode="numeric" aria-label="Scale percentage" ?disabled=${disabled}
              .value=${live(this._draft ?? String(percent))}
              @input=${(e) => { this._draft = e.target.value.replace(/[^0-9.]/g, ''); }}
              @focus=${(e) => { e.target.select(); this._focused = true; }}
              @blur=${() => { this.#commitDraft(); this._focused = false; }}
              @keydown=${this.#onInputKey}>
            <span class="unit">%</span>
          </label>
          <button type="button" class="icon-btn" aria-label="Scale up"
            ?disabled=${disabled || percent >= MAX_PERCENT} @click=${() => this.#step(1)}>
            <rbx-icon name="plus" size="12"></rbx-icon>
          </button>
          <button type="button" class="icon-btn" aria-label="Reset scale to 100%" title="Reset scale to 100%"
            ?disabled=${disabled || percent === 100} @click=${() => this.#setPercent(100)}>
            <rbx-icon name="reset" size="12"></rbx-icon>
          </button>
        </div>` : nothing}
        ${this.ungroupable ? html`<span class="sep"></span>
        <div class="ungroup">
          <span class="scale-glyph" title="Group"><rbx-icon name="grid" size="14"></rbx-icon></span>
          <button type="button" class="text-btn" aria-label="Ungroup" ?disabled=${disabled}
            @click=${() => this.#emit('ungroup', {})}>Ungroup</button>
          ${this.lockable ? html`<button type="button" class="icon-btn lock" ?disabled=${disabled}
            aria-pressed=${locked ? 'true' : 'false'}
            aria-label=${locked ? 'Unlock group' : 'Lock group'}
            title=${locked ? 'Locked — Arrange keeps this group together. Click to unlock.' : 'Lock group so Arrange keeps it together'}
            @click=${() => this.#emit('lock-change', { locked: !locked })}>
            <rbx-icon name=${locked ? 'padlock' : 'padlockOpen'} size="12"></rbx-icon>
          </button>` : nothing}
        </div>` : nothing}
        <span class="sep"></span>
        <button type="button" class="icon-btn delete" aria-label="Delete model" title="Delete model (Del)"
          ?disabled=${disabled} @click=${() => this.#emit('delete', {})}>
          <rbx-icon name="trash" size="12"></rbx-icon>
        </button>
      </div>
      <div class="caret"></div>
    `;
  }
}

customElements.define('model-toolbar', ModelToolbar);
