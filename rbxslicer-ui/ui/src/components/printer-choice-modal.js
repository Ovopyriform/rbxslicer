import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/**
 * Shown when an opened project was last used on a printer model other than the active printer's, or
 * no printer is active (`CMD_OPEN_PROJECT`'s `printerChoice` response). Offers the active printer,
 * each registered printer of the project's model, or a new virtual printer of that model. Shell and
 * `role="radiogroup"` choice cards are copied from `add-project-modal.js`; there is no
 * design-source component for this chooser.
 *
 * Makes no bridge call itself (Rule B-5/L-7): emits `close` and `printer-choice-chosen`
 * `{detail: {path, target}}`, where `target` is `CMD_OPEN_PROJECT`'s.
 */
class PrinterChoiceModal extends LitElement {
  static properties = {
    /** The `PrinterChoice` to ask about, or `null` when closed. */
    choice: { attribute: false },
    _selected: { state: true }, // index into #options()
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

    .note {
      margin: 0;
      font-size: var(--fs-11);
      color: var(--text-3);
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
    new ModalScrimController(this, () => !!this.choice);
    this.choice = null;
    this._selected = 0;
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
    if (changed.has('choice')) this._selected = 0;
  }

  updated(changed) {
    if (changed.has('choice') && this.choice) {
      this.renderRoot.querySelector('.choice')?.focus();
    }
  }

  #options() {
    const { currentPrinter, matchingPrinters, canCreateVirtual, modelName } = this.choice;
    const options = [];
    if (currentPrinter) {
      options.push({
        icon: 'printer',
        title: `Open on ${currentPrinter.name}`,
        desc: `A ${currentPrinter.modelName} has a different bed. Models keep their positions and the project will need re-slicing.`,
        target: { kind: 'current' },
      });
    }
    for (const printer of matchingPrinters) {
      options.push({
        icon: 'printer',
        title: `Open on ${printer.name}`,
        desc: `Switch to this ${modelName}.`,
        target: { kind: 'printer', identity: printer.identity },
      });
    }
    if (canCreateVirtual) {
      options.push({
        icon: 'plus',
        title: `Create a virtual ${modelName}`,
        desc: "Uses the project's print head and materials where they're known.",
        target: { kind: 'virtual' },
      });
    }
    return options;
  }

  #onKeydown(e) {
    if (this.choice && e.key === 'Escape') this.#close();
  }

  #close() {
    this.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
  }

  #onScrimClick(e) {
    if (e.target === e.currentTarget) this.#close();
  }

  #onOpenClick() {
    this.dispatchEvent(new CustomEvent('printer-choice-chosen', {
      detail: { path: this.choice.path, target: this.#options()[this._selected].target },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.choice) return html``;
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label="Choose a printer">
          <div class="header">
            <h2 class="title">${this.choice.projectName} was last used on a ${this.choice.modelName}</h2>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>
          <div class="body">
            <div class="choices" role="radiogroup" aria-label="Printer to open on">
              ${this.#options().map((option, i) => html`
                <button
                  type="button" class="choice" role="radio"
                  aria-checked=${this._selected === i ? 'true' : 'false'}
                  @click=${() => { this._selected = i; }}
                >
                  <span class="choice-title"><rbx-icon name=${option.icon} size="12"></rbx-icon> ${option.title}</span>
                  <span class="choice-desc">${option.desc}</span>
                </button>
              `)}
            </div>
          </div>
          <div class="footer">
            <rbx-button variant="outlined" @click=${this.#close}>Cancel</rbx-button>
            <rbx-button variant="primary" @click=${this.#onOpenClick}>Open</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('printer-choice-modal', PrinterChoiceModal);
