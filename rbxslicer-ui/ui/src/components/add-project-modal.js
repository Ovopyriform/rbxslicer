import { LitElement, html, css } from 'lit';
import '../design-system/icon-button.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/**
 * Asked by the "Add project" sidebar footer action (and collapsed-rail icon-button) in
 * `workspace-mode.js`: choose "Create new project" or "Open existing project". Shell mechanics
 * and the `role="radiogroup"` of `<button role="radio">` choice cards are copied verbatim from
 * `add-library-modal.js`, itself copied from `new-material-modal.js`'s "fresh vs. copy" chooser
 * (`ui_kits/rbxslicer/Library.jsx`'s `NewMaterialModal` is the design source for that shape;
 * there is no design-source component for this project chooser, net-new capability like
 * `CMD_OPEN_EXTERNAL_URL`) — this component has no second-step detail (no conditional field),
 * unlike its template.
 *
 * Makes no bridge call itself (Rule B-5/L-7): emits `close` and `project-source-chosen`
 * `{detail: {mode: 'create' | 'open'}}` — the parent owns the actual `bridge.createProject()` /
 * `bridge.openProject()` round trip, exactly as `add-library-modal.js`'s `library-source-chosen`
 * hands its choice back to its parent.
 */
class AddProjectModal extends LitElement {
  static properties = {
    open: { type: Boolean },
    _mode: { state: true }, // 'create' | 'open'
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
    new ModalScrimController(this, () => !!this.open);
    this.open = false;
    this._mode = 'create';
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Default to "create" every time the chooser opens, so a previous pick never leaks into the
   *  next add. */
  willUpdate(changed) {
    if (changed.has('open') && this.open) {
      this._mode = 'create';
    }
  }

  updated(changed) {
    if (changed.has('open') && this.open) {
      this.renderRoot.querySelector('.choice')?.focus();
    }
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

  #onContinueClick() {
    this.dispatchEvent(new CustomEvent('project-source-chosen', {
      detail: { mode: this._mode },
      bubbles: true,
      composed: true,
    }));
  }

  render() {
    if (!this.open) return html``;
    return html`
      <div class="scrim" @click=${this.#onScrimClick}>
        <div class="dialog" role="dialog" aria-modal="true" tabindex="-1" aria-label="Add project">
          <div class="header">
            <h2 class="title">Add project</h2>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#close}></icon-button>
          </div>
          <div class="body">
            <div class="choices" role="radiogroup" aria-label="How to add a project">
              <button
                type="button" class="choice" role="radio"
                aria-checked=${this._mode === 'create' ? 'true' : 'false'}
                @click=${() => { this._mode = 'create'; }}
              >
                <span class="choice-title"><rbx-icon name="plus" size="12"></rbx-icon> Create new project</span>
                <span class="choice-desc">A new, empty project you name yourself.</span>
              </button>
              <button
                type="button" class="choice" role="radio"
                aria-checked=${this._mode === 'open' ? 'true' : 'false'}
                @click=${() => { this._mode = 'open'; }}
              >
                <span class="choice-title"><rbx-icon name="folder" size="12"></rbx-icon> Open existing project</span>
                <span class="choice-desc">Choose a .rbxproj file already on disk.</span>
              </button>
            </div>
          </div>
          <div class="footer">
            <rbx-button variant="outlined" @click=${this.#close}>Cancel</rbx-button>
            <rbx-button variant="primary" @click=${this.#onContinueClick}>Continue</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('add-project-modal', AddProjectModal);
