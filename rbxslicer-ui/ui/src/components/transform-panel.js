import { LitElement, html, css } from 'lit';
import { live } from 'lit/directives/live.js';
import { clampZ, roundTenth, wrapDegrees } from './transform-handles.js';

/** @typedef {{x: number, y: number, z: number, turn: number, lean: number, twist: number}} Placement */

/** Each readout row: the placement field it edits, its axis letter/token, unit and keyboard step. */
const GROUPS = [
  { kind: 'move', title: 'Move', unit: 'mm', step: 1, rows: [['x', 'x'], ['y', 'y'], ['z', 'z']] },
  { kind: 'rotate', title: 'Rotate', unit: '°', step: 15, rows: [['x', 'lean'], ['y', 'twist'], ['z', 'turn']] },
];

/**
 * `<transform-panel .placement=… .dragging=…>` — the Move / Rotate details panel over the Prepare
 * stage, ported from the design's `Model toolbar.dc.html` (its top-left card). Move is the model's
 * bottom-centre on the bed in mm (Z = height above the bed, never below 0); Rotate is its X/Y/Z
 * (lean/twist/turn) angles in degrees, wrapped to -180…180.
 *
 * Presentational (Rule L-7): it never calls the bridge and never changes a value locally. Enter or
 * blur commits a typed value, Escape reverts it, Arrow keys step (1 mm / 15°, ×10 with Shift); each
 * commit fires bubbling, composed `placement-change` with the **whole** new placement — only when a
 * value actually differs. What it shows is always the `placement` it was given, so a drag in the
 * viewport (which updates `placement` live) and the pushed-back saved value both land here the same way.
 */
class TransformPanel extends LitElement {
  static properties = {
    /** @type {?Placement} */
    placement: { type: Object },
    /** @type {?{kind: string, axis: string}} the handle being dragged, for the live emphasis and hint */
    dragging: { type: Object },
    /** A write is in flight: the inputs are disabled. */
    busy: { type: Boolean },
    _drafts: { state: true },
    _focused: { state: true },
  };

  static styles = css`
    :host {
      display: block;
      width: 200px;
      box-sizing: border-box;
      padding: 10px;
      background: var(--surface);
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-md);
      font-family: var(--font-ui);
      font-size: var(--fs-11);
      color: var(--text-2);
    }
    .eyebrow {
      margin-bottom: 6px;
      font-size: var(--fs-11);
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
      color: var(--text-3);
    }
    .rule {
      height: var(--hairline);
      margin: 8px 0 6px;
      background: var(--border);
    }
    .row {
      display: grid;
      grid-template-columns: 14px minmax(0, 1fr);
      align-items: center;
      gap: 8px;
      margin-bottom: 6px;
    }
    .axis {
      font-family: var(--font-mono);
      font-weight: 600;
    }
    label {
      display: flex;
      align-items: center;
      gap: 4px;
      height: 24px;
      padding: 0 8px;
      border-radius: var(--r-sm);
      background: var(--surface-2);
      border: var(--hairline) solid transparent;
      font-family: var(--font-mono);
      font-size: var(--fs-11);
      color: var(--text);
      cursor: text;
    }
    label.focused {
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }
    input {
      flex: 1;
      min-width: 0;
      padding: 0;
      border: 0;
      outline: none;
      background: transparent;
      font: inherit;
      color: inherit;
      text-align: right;
    }
    input:disabled {
      opacity: 0.5;
    }
    .unit {
      width: 18px;
      color: var(--text-3);
    }
    .hint {
      margin-top: 2px;
      line-height: 1.4;
      color: var(--text-3);
      text-wrap: pretty;
    }
  `;

  constructor() {
    super();
    this.placement = null;
    this.dragging = null;
    this.busy = false;
    this._drafts = {};
    this._focused = null;
  }

  willUpdate(changed) {
    // A pushed-back (or dragged) value supersedes any half-typed draft.
    if (changed.has('placement') && this._drafts && Object.keys(this._drafts).length && !this._focused)
      this._drafts = {};
  }

  #normalise(kind, field, value) {
    if (kind === 'rotate') return wrapDegrees(value);
    return field === 'z' ? clampZ(value) : roundTenth(value);
  }

  #setValue(kind, field, value) {
    const next = this.#normalise(kind, field, value);
    this.#clearDraft(kind + field);
    if (next === this.placement[field]) return;
    this.dispatchEvent(new CustomEvent('placement-change', {
      detail: { ...this.placement, [field]: next }, bubbles: true, composed: true,
    }));
  }

  #clearDraft(id) {
    const { [id]: _removed, ...rest } = this._drafts;
    this._drafts = rest;
  }

  #commit(kind, field) {
    const raw = this._drafts[kind + field];
    if (raw == null) return;
    const value = parseFloat(raw);
    if (Number.isNaN(value)) this.#clearDraft(kind + field);
    else this.#setValue(kind, field, value);
  }

  #onKey(e, kind, field, step) {
    const id = kind + field;
    if (e.key === 'Enter') {
      this.#commit(kind, field);
      e.target.blur();
    } else if (e.key === 'Escape') {
      e.stopPropagation(); // reverts the draft; doesn't also deselect the model
      this.#clearDraft(id);
      e.target.blur();
    } else if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
      e.preventDefault();
      const delta = step * (e.shiftKey ? 10 : 1) * (e.key === 'ArrowUp' ? 1 : -1);
      this.#setValue(kind, field, this.placement[field] + delta);
    }
  }

  #renderRow(group, [axis, field]) {
    const id = group.kind + field;
    const live_ = this.dragging?.kind === group.kind && !!this.dragging?.axis.includes(axis); // a body drag is 'xy'
    const value = this.placement[field];
    const shown = group.kind === 'move' ? value.toFixed(1) : String(value);
    const name = `${group.title} ${axis.toUpperCase()} (${group.unit})`;
    return html`
      <div class="row">
        <span class="axis" style="color: var(--axis-${axis})">${axis.toUpperCase()}</span>
        <label class=${this._focused === id ? 'focused' : ''}>
          <input type="text" inputmode="decimal" aria-label=${name} ?disabled=${this.busy}
            style="font-weight: ${live_ ? 600 : 400}"
            .value=${live(this._drafts[id] ?? shown)}
            @input=${(e) => { this._drafts = { ...this._drafts, [id]: e.target.value.replace(/[^0-9.-]/g, '') }; }}
            @focus=${(e) => { e.target.select(); this._focused = id; }}
            @blur=${() => { this.#commit(group.kind, field); this._focused = null; }}
            @keydown=${(e) => this.#onKey(e, group.kind, field, group.step)}>
          <span class="unit">${group.unit}</span>
        </label>
      </div>`;
  }

  render() {
    if (!this.placement) return html``;
    return html`
      ${GROUPS.map((group, i) => html`
        ${i ? html`<div class="rule"></div>` : ''}
        <div class="eyebrow">${group.title}</div>
        ${group.rows.map((row) => this.#renderRow(group, row))}`)}
      <div class="hint">${this.dragging
        ? 'Release to apply. Esc cancels.'
        : 'Drag the model to slide it, the arrow to lift it or a ring to rotate, or type a value. Z is height above the bed.'}</div>
    `;
  }
}

customElements.define('transform-panel', TransformPanel);
