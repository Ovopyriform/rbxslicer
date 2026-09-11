import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import { ifDefined } from 'lit/directives/if-defined.js';
import { live } from 'lit/directives/live.js';

/**
 * `<text-input .value=${v} label="Name" @input-change=${...}>` — the single text field.
 * Ported from `components/forms/TextInput.jsx`.
 *
 * Seeded with only the design's `size="modal"` padding (`8px 10px`, no max-width) — the
 * material detail dialog's only consumer so far; `size="settings"` is omitted until something
 * needs it. `value` stays a plain string; numeric coercion (temperatures, diameter, the two
 * trims) is the consumer's job, not this component's (see `material-detail-dialog.js`'s
 * `COERCE` map).
 *
 * `suffix` renders as a static span after the input, inside the same bordered control — simpler
 * and more robust than an overlay, at the cost of a minor visual deviation from the source
 * component (worth eyeballing against the mockup, not worth the extra complexity here).
 *
 * `mono` per the source's own guidance — "machine values (IP, serial, token, mm offsets) are
 * always mono" — swaps to `--font-mono` on `--surface-2`.
 *
 * First real consumer of `--focus-ring` (defined in `app-theme.css`, unused until now): the
 * focused border + ring double as the Rule A-4 visible focus indicator.
 *
 * The input's font size defaults to the design's own `size="modal"` value (`--fs-13`) but is
 * overridable per-instance via the `--text-input-font-size` custom property (same pattern as
 * `icon-button.js`'s `--icon-button-box`) — the material detail dialog sets it to `--fs-12` to
 * match the plain text a field shows outside edit mode, so switching modes doesn't reflow text.
 *
 * `.control`'s `min-height: 34px` matches `material-detail-dialog.js`'s `.row-value` height —
 * its only consumer today — so the row's box is pixel-identical in both modes rather than
 * merely flex-centered inside a taller row (which left a few px of unaccounted slack).
 *
 * Fires `input-change` with `{ value }` on every keystroke (`input`, not `change`), for live
 * dirty-state tracking (Rule L-7).
 *
 * `min`/`max`/`step` are opt-in bounds (any/all left unset means unbounded, matching every
 * consumer before this). When set, they reach the native `<input>` as real attributes — the
 * spinner arrows and the platform picker respect them for free — and are additionally enforced
 * in JS on commit (native `change`: blur or Enter), because a native `<input type=number>` does
 * not clamp typed-then-blurred text on its own. On commit: a value that fails to parse (empty,
 * garbage) reverts to the last good value and emits nothing; a parseable value is snapped to the
 * nearest `step` and clamped into `[min, max]`, written back to `.value`, and emitted as
 * `input-commit` with `{ value }` (Rule L-7). The value binding uses Lit's `live()` directive so
 * a correction is visible even when it doesn't change `this.value` from its last known value
 * (Rule L-5 — no imperative DOM writes to force it). `input-change` is unaffected either way —
 * it keeps firing per keystroke for live dirty-state tracking; `input-commit` is the additional
 * "value is finished and in range" signal a bounded consumer should act on instead.
 */
class TextInput extends LitElement {
  static shadowRootOptions = { ...LitElement.shadowRootOptions, delegatesFocus: true };

  static properties = {
    value: { type: String },
    label: { type: String },
    placeholder: { type: String },
    help: { type: String },
    suffix: { type: String },
    width: { type: Number },
    mono: { type: Boolean, reflect: true },
    disabled: { type: Boolean, reflect: true },
    type: { type: String },
    min: { type: Number },
    max: { type: Number },
    step: { type: Number },
  };

  static styles = css`
    :host {
      display: inline-block;
    }

    label {
      display: block;
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps-tight);
      color: var(--text-3);
      margin-bottom: 5px;
    }

    .control {
      box-sizing: border-box;
      display: flex;
      align-items: center;
      gap: 6px;
      height: 34px;
      padding: 8px 10px;
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      background: var(--surface);
    }
    :host([mono]) .control {
      background: var(--surface-2);
    }
    .control:focus-within {
      border-color: var(--info);
      box-shadow: var(--focus-ring);
    }
    :host([disabled]) .control {
      opacity: 0.5;
    }

    input {
      flex: 1;
      min-width: 0;
      /* A fixed height (matching .control's, see below), not line-height, is what actually
         controls a native <input>'s rendered height — Chromium sizes a text input from its own
         font-metrics-driven "normal" line box, not the CSS line-height property, so setting
         line-height alone left it 2px taller than .control's box (measured: 36px vs. 34px). */
      height: 100%;
      /* Chrome's UA stylesheet gives a bare <input> its own ~2px left padding on top of
         .control's — zero it so the text starts exactly at .control's padding edge, matching
         view mode's plain text (measured: 160px vs. the plain text's 158px without this). */
      padding: 0;
      border: none;
      background: none;
      outline: none;
      font: inherit;
      font-size: var(--text-input-font-size, var(--fs-13));
      color: var(--text);
      font-family: inherit;
    }
    :host([mono]) input {
      font-family: var(--font-mono);
    }

    .suffix {
      font-size: var(--fs-12);
      color: var(--text-3);
      white-space: nowrap;
    }

    .help {
      font-size: var(--fs-11);
      color: var(--text-3);
      margin-top: 4px;
    }
  `;

  constructor() {
    super();
    this.value = '';
    this.mono = false;
    this.disabled = false;
    this.type = 'text';
  }

  #onInput(e) {
    this.dispatchEvent(new CustomEvent('input-change', {
      detail: { value: e.target.value },
      bubbles: true,
      composed: true,
    }));
  }

  #onChange(e) {
    const bounded = this.min != null || this.max != null || this.step != null;
    if (!bounded) return;

    // Number('') is 0, not NaN — check emptiness explicitly rather than relying on Number()'s
    // own NaN for the "nothing typed" case.
    const trimmed = e.target.value.trim();
    const raw = Number(trimmed);
    if (trimmed === '' || Number.isNaN(raw)) {
      // Empty or unparseable — revert. requestUpdate() re-runs live() against this.value,
      // overwriting whatever the input is currently showing.
      this.requestUpdate();
      return;
    }

    const clamped = clampToStep(raw, this.min, this.max, this.step);
    this.value = String(clamped);
    this.requestUpdate();
    this.dispatchEvent(new CustomEvent('input-commit', {
      detail: { value: this.value },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    return html`
      ${this.label ? html`<label>${this.label}</label>` : ''}
      <div class="control" style=${styleMap({ width: this.width ? `${this.width}px` : undefined })}>
        <input
          type=${this.type}
          placeholder=${ifDefined(this.placeholder)}
          min=${ifDefined(this.min)}
          max=${ifDefined(this.max)}
          step=${ifDefined(this.step)}
          .value=${live(this.value ?? '')}
          ?disabled=${this.disabled}
          @input=${this.#onInput}
          @change=${this.#onChange}
        />
        ${this.suffix ? html`<span class="suffix">${this.suffix}</span>` : ''}
      </div>
      ${this.help ? html`<div class="help">${this.help}</div>` : ''}
    `;
  }
}

/**
 * Snaps `raw` to the nearest `step` above `min` (default 0 if `min` is unset), then clamps into
 * whichever of `[min, max]` is set. `step`/`min`/`max` are independently optional so a field can
 * bound only what it needs. Mirrors `rbx-slider.js`'s own `_clampToStep`, including its 2dp
 * rounding, which keeps float steps like 0.01 from producing 1.7000000000000002. Not shared with
 * that file — it's coupled to drag-position math there and covered by its own tests; the ~4 lines
 * of duplication cost less than the coupling a shared module would add.
 */
function clampToStep(raw, min, max, step) {
  let value = raw;
  if (step != null) {
    const base = min ?? 0;
    value = Math.round((value - base) / step) * step + base;
    value = Math.round(value * 100) / 100;
  }
  if (min != null) value = Math.max(min, value);
  if (max != null) value = Math.min(max, value);
  return value;
}

customElements.define('text-input', TextInput);
