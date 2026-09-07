import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';

/** @typedef {import('../bridge/bridge-contract.js').MaterialSummary} MaterialSummary */

/**
 * Step 1 of "Add material": choose "Start fresh" or "Copy an existing material", ported from
 * the design system's `NewMaterialModal` (`ui_kits/rbxslicer/Library.jsx`). Picking a source
 * material here doesn't build the actual draft — it just tells `materials-mode` which one was
 * picked; the draft itself is built there and handed to `material-detail-dialog` in its
 * `creating` mode (step 2), which is the same tabbed edit form used for an existing material.
 *
 * Makes no bridge call itself (Rule B-5/L-7, the same boundary every other dialog here uses):
 * emits `material-new` `{source}` (`null` for "start fresh", otherwise the picked
 * {@link MaterialSummary}) and `close`.
 *
 * The copy-from picker is a plain `<select>` rather than a ported `Select` component: the
 * design's `Select` (`components/forms/Select.jsx`) takes `options: string[]` with value===label,
 * which can't express "value is a unique id, label is a display name" — and this repo doesn't
 * enforce unique material names (a second copy of "X" also produces "X (Copy)"), so keying by
 * name the way the source component does would be a real bug here, not a faithful port. The
 * `<select>` below is styled to match the design's real `native` Select variant CSS exactly,
 * the same pattern the existing sort dropdown in `materials-mode.js` already establishes.
 */
class NewMaterialModal extends LitElement {
  static properties = {
    open: { type: Boolean },
    /** @type {MaterialSummary[]} */
    materials: { type: Array },
    _mode: { state: true }, // 'fresh' | 'copy'
    _sourceId: { state: true },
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
      width: 460px;
      max-width: calc(100vw - 40px);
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

    .body {
      padding: 8px 24px 16px;
      display: flex;
      flex-direction: column;
      gap: 14px;
    }

    .choices {
      display: flex;
      flex-direction: column;
      gap: 8px;
    }

    .choice {
      display: flex;
      flex-direction: column;
      gap: 4px;
      text-align: left;
      padding: 12px 14px;
      border-radius: var(--r-md);
      background: transparent;
      border: 0.5px solid var(--border);
      color: var(--text);
      font: inherit;
      cursor: pointer;
    }
    .choice:hover {
      background: var(--surface-2);
    }
    .choice[aria-checked='true'] {
      background: var(--surface-3);
      border-color: var(--brand);
    }
    .choice:focus-visible {
      box-shadow: var(--focus-ring);
      outline: none;
    }

    .choice-title {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: var(--fs-12);
      font-weight: var(--fw-semibold);
    }

    .choice-desc {
      font-size: var(--fs-11);
      color: var(--text-3);
    }

    .field {
      display: flex;
      flex-direction: column;
      gap: 5px;
    }

    .field-label {
      font-size: var(--fs-11);
      font-weight: var(--fw-semibold);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps-tight);
      color: var(--text-3);
    }

    select {
      width: 100%;
      font-size: var(--fs-12);
      padding: 5px 10px;
      border: var(--hairline) solid var(--border-2);
      border-radius: var(--r-sm);
      background: var(--surface);
      color: var(--text);
      cursor: pointer;
      font-family: inherit;
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: flex-end;
      gap: 8px;
      background: var(--surface-2);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    this.open = false;
    this.materials = /** @type {MaterialSummary[]} */ ([]);
    this._mode = 'fresh';
    this._sourceId = '';
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Reset to "start fresh" every time the chooser opens, so a previous "copy" pick never
   *  leaks into the next add. */
  willUpdate(changed) {
    if (changed.has('open') && this.open) {
      this._mode = 'fresh';
      this._sourceId = this._sortedMaterials[0]?.id ?? '';
    }
  }

  updated(changed) {
    if (changed.has('open') && this.open) {
      // Plain <button>s, unlike the custom-element fields elsewhere — no updateComplete dance.
      this.renderRoot.querySelector('.choice')?.focus();
    }
  }

  get _sortedMaterials() {
    return [...this.materials].sort((a, b) => a.name.localeCompare(b.name));
  }

  get _source() {
    return this._sortedMaterials.find((m) => m.id === this._sourceId) ?? null;
  }

  get _valid() {
    return this._mode === 'fresh' || this._source != null;
  }

  #onKeydown(e) {
    if (this.open && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  #onSourceChange(e) {
    this._sourceId = e.target.value;
  }

  #onContinueClick() {
    if (!this._valid) return;
    this.dispatchEvent(new CustomEvent('material-new', {
      detail: { source: this._mode === 'fresh' ? null : this._source },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.open) return html``;
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label="New material">
          <div class="header">
            <h2 class="title">New material</h2>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>
          <div class="body">
            <div class="choices" role="radiogroup" aria-label="How to start">
              <button
                type="button" class="choice" role="radio"
                aria-checked=${this._mode === 'fresh' ? 'true' : 'false'}
                @click=${() => { this._mode = 'fresh'; }}
              >
                <span class="choice-title"><rbx-icon name="plus" size="12"></rbx-icon> Start fresh</span>
                <span class="choice-desc">An empty definition you fill in yourself.</span>
              </button>
              <button
                type="button" class="choice" role="radio"
                aria-checked=${this._mode === 'copy' ? 'true' : 'false'}
                @click=${() => { this._mode = 'copy'; }}
              >
                <span class="choice-title"><rbx-icon name="reel" size="12"></rbx-icon> Copy an existing material</span>
                <span class="choice-desc">Start from the values of a material you already have.</span>
              </button>
            </div>
            ${this._mode === 'copy' ? html`
              <div class="field">
                <span class="field-label">Copy from</span>
                <select @change=${this.#onSourceChange}>
                  ${this._sortedMaterials.map((m) => html`
                    <option value=${m.id} ?selected=${m.id === this._sourceId}>${m.name}</option>
                  `)}
                </select>
              </div>
            ` : ''}
          </div>
          <div class="footer">
            <rbx-button variant="outlined" @click=${this.#close}>Cancel</rbx-button>
            <rbx-button variant="primary" ?disabled=${!this._valid} @click=${this.#onContinueClick}>Continue</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('new-material-modal', NewMaterialModal);
