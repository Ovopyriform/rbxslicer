import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/pill.js';
import './fitted-on.js';
import { typeLabel, nozzleLabel, headIcon } from './print-head-format.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/** @typedef {import('../bridge/bridge-contract.js').PrintHeadSummary} PrintHeadSummary */

/**
 * Print head detail dialog — ports `Heads.jsx`'s `HeadDetailModal`. Read-only: head definitions
 * ship with the app, so there is no edit mode and no bridge call; the footer carries the design's
 * lock note instead. Another standalone reimplementation of `Modal.jsx`'s scrim/header/body/footer
 * shape (see `rbxslicer-ui/CLAUDE.md`'s `feedback/Modal.jsx` row) — sized to the design's 620px.
 *
 * `fittedOn` is supplied by `print-heads-mode` (it owns the printers state); emits `close` for
 * Escape, scrim click, the header X and the footer button.
 */
class PrintHeadDetailDialog extends LitElement {
  static properties = {
    /** @type {PrintHeadSummary | null} */
    head: { type: Object },
    /** Printers carrying this head — see `printersFittedWith`. */
    fittedOn: { type: Array },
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
      width: 620px;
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
      gap: 8px;
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
    }

    .subtitle {
      display: inline-flex;
      gap: 6px;
      align-items: center;
      margin-top: 4px;
    }

    .body {
      padding: 8px 24px 16px;
      overflow-y: auto;
    }

    .desc {
      font-size: var(--fs-12);
      color: var(--text-2);
      line-height: 1.55;
      text-wrap: pretty;
      margin: 0 0 12px;
    }

    .cols {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 28px;
      align-items: start;
    }

    .row {
      display: grid;
      grid-template-columns: 104px 1fr;
      gap: 10px;
      align-items: center;
      padding: 4px 0;
      border-bottom: var(--hairline) solid var(--border);
    }

    .row-label {
      font-size: var(--fs-11);
      color: var(--text-3);
      text-transform: uppercase;
      letter-spacing: var(--ls-caps);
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

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      background: var(--surface-2);
    }

    .lock-note {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-size: var(--fs-11);
      color: var(--text-3);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => this.#onKeydown(e);

  constructor() {
    super();
    new ModalScrimController(this, () => !!this.head);
    this.head = null;
    this.fittedOn = [];
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  updated(changed) {
    if (changed.has('head') && this.head) this.renderRoot.querySelector('.dialog')?.focus();
  }

  #onKeydown(e) {
    if (this.head && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  _row(label, value, mono = false) {
    return html`
      <div class="row">
        <div class="row-label">${label}</div>
        <div class=${mono ? 'row-value mono' : 'row-value'}>${value}</div>
      </div>
    `;
  }

  render() {
    const h = this.head;
    if (!h) return html``;

    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label=${h.name}>
          <div class="header">
            <div>
              <h2 class="title">
                <rbx-icon name=${headIcon(h)} size="14"></rbx-icon>
                ${h.name}
              </h2>
              <div class="subtitle">
                <rbx-pill tone="neutral">${typeLabel(h)}</rbx-pill>
                ${h.hardened ? html`<rbx-pill tone="warn">Hardened nozzles</rbx-pill>` : null}
              </div>
            </div>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>

          <div class="body">
            ${h.description ? html`<p class="desc">${h.description}</p>` : null}
            <div class="cols">
              <div>
                ${this._row('Model', h.id, true)}
                ${this._row('Type', typeLabel(h))}
                ${this._row('Nozzles', nozzleLabel(h))}
              </div>
              <div>
                ${this._row('Heaters', h.heaterCount)}
                ${this._row('Max nozzle', h.maxTemperatureC == null ? '—' : `${h.maxTemperatureC}°C`)}
                ${this._row('Hardened', h.hardened ? 'Yes' : 'No')}
              </div>
            </div>
            ${this._row('Fitted on', html`<fitted-on .printers=${this.fittedOn}></fitted-on>`)}
          </div>

          <div class="footer">
            <span class="lock-note">
              <rbx-icon name="lock" size="11"></rbx-icon>
              Head definitions ship with rbxslicer and can't be edited.
            </span>
            <rbx-button variant="outlined" @click=${this.#close}>Close</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('print-head-detail-dialog', PrintHeadDetailDialog);
