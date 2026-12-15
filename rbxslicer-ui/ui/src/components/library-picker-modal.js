import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';
import '../design-system/icon-button.js';
import '../design-system/pill.js';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import '../design-system/segmented-control.js';
import { ModalScrimController } from '../state/modal-scrim.js';

/**
 * One row of a {@link LibraryPickerModal}.
 *
 * @typedef {Object} PickerOption
 * @property {string}  value
 * @property {string}  title
 * @property {string}  sub
 * @property {string}  [icon]       — a `rbx-icon` name, drawn in a 30px tile (heads)
 * @property {string}  [colour]     — a CSS colour, drawn as a 22px reel disc (materials)
 * @property {string}  [pill]       — a warn-toned pill on the right (e.g. "Hardened")
 * @property {string}  [group]      — which filter tab it belongs to (see `filters`)
 * @property {string}  [disabledReason] — non-empty disables the row and replaces `sub`
 */

/**
 * `<library-picker-modal>` — the virtual printer's "Change print head" / "Change material"
 * picker, ported from `HeadPickerModal`/`MaterialPickerModal` (with their shared `PickerOption`
 * row) in the design's `Heads.jsx`: a `Modal.jsx` shell (the eleventh independent
 * reimplementation of it — see `rbxslicer-ui/CLAUDE.md`'s `feedback/Modal.jsx` row) over a list of
 * single-select rows. The two design pickers differ only in row lead (icon tile vs. reel disc),
 * a trailing pill, and the material picker's type filter, so they share this one component and
 * the callers (`printer-head-section.js` / `printer-materials-section.js`) build the `options`.
 *
 * Never calls the bridge (Rule B-5/L-7). `pick` fires on the primary button with `{ value }`;
 * `cancel` on Cancel, the header close, Escape or a scrim click. The host closes it, so a failed
 * write can keep it open and show `errorMessage`. The primary button stays disabled until the
 * selection differs from `current`.
 */
class LibraryPickerModal extends LitElement {
  static properties = {
    open: { type: Boolean, reflect: true },
    heading: { type: String },
    subtitle: { type: String },
    confirmLabel: { type: String },
    width: { type: Number },
    /** @type {PickerOption[]} */
    options: { type: Array },
    /** The option currently in effect; the primary button is disabled while it is selected. */
    current: { type: String },
    /** Filter tab labels, shown above the list when non-empty ("All" is added first). */
    filters: { type: Array },
    busy: { type: Boolean },
    errorMessage: { type: String },
    _selected: { state: true },
    _filter: { state: true },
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
      font-size: var(--fs-18);
      font-weight: var(--fw-medium);
      margin: 0;
      line-height: var(--lh-tight);
      color: var(--text);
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

    .filters {
      display: flex;
      margin-bottom: 10px;
      overflow-x: auto;
    }

    .list {
      display: grid;
      gap: 6px;
    }

    .option {
      display: flex;
      align-items: center;
      gap: 10px;
      text-align: left;
      width: 100%;
      padding: 9px 12px;
      border-radius: var(--r-md);
      background: transparent;
      border: var(--hairline) solid var(--border);
      color: var(--text);
      font: inherit;
      cursor: pointer;
    }
    .option.on {
      background: var(--surface-3);
      border-color: var(--brand);
    }
    .option:hover:not(.on):not(:disabled) {
      background: var(--surface-2);
    }
    .option:focus-visible {
      box-shadow: var(--focus-ring);
      outline: none;
    }
    .option:disabled {
      opacity: 0.5;
      cursor: default;
    }

    .tile {
      width: 30px;
      height: 30px;
      flex-shrink: 0;
      display: grid;
      place-items: center;
      background: var(--surface-2);
      border-radius: var(--r-md);
      color: var(--text-2);
    }

    .disc {
      width: 22px;
      height: 22px;
      flex-shrink: 0;
      border-radius: 50%;
      box-shadow: var(--inset-reel);
    }

    .text {
      flex: 1;
      min-width: 0;
    }
    .option-title {
      display: block;
      font-size: var(--fs-12);
      font-weight: var(--fw-medium);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .option-sub {
      display: block;
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .option-sub.why {
      color: var(--warning-text);
    }

    .error {
      font-size: var(--fs-12);
      color: var(--danger);
      margin-top: 10px;
    }

    .footer {
      padding: 14px 24px;
      border-top: var(--hairline) solid var(--border);
      display: flex;
      gap: 8px;
      justify-content: flex-end;
      align-items: center;
      background: var(--surface-2);
    }
  `;

  /** Bound once so add/removeEventListener target the same function reference. */
  #boundKeydown = (e) => {
    if (this.open && e.key === 'Escape') this.#cancel();
  };

  constructor() {
    super();
    new ModalScrimController(this, () => !!this.open);
    this.open = false;
    this.heading = '';
    this.subtitle = '';
    this.confirmLabel = 'Use';
    this.width = 460;
    this.options = [];
    this.current = '';
    this.filters = [];
    this.busy = false;
    this.errorMessage = '';
    this._selected = '';
    this._filter = 'All';
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('keydown', this.#boundKeydown);
  }

  disconnectedCallback() {
    window.removeEventListener('keydown', this.#boundKeydown);
    super.disconnectedCallback();
  }

  /** Reset the transient selection every time the modal opens, so a previous session never leaks in. */
  willUpdate(changed) {
    if (changed.has('open') && this.open) {
      this._selected = this.current || '';
      this._filter = 'All';
    }
  }

  #cancel() {
    if (this.busy) return;
    this.dispatchEvent(new CustomEvent('cancel'));
  }

  #confirm() {
    if (this.busy || !this._selected || this._selected === this.current) return;
    this.dispatchEvent(new CustomEvent('pick', { detail: { value: this._selected } }));
  }

  #lead(option) {
    if (option.colour) return html`<span class="disc" style=${styleMap({ background: option.colour })}></span>`;
    if (option.icon) return html`<span class="tile"><rbx-icon name=${option.icon} size="16"></rbx-icon></span>`;
    return '';
  }

  #renderOption(option) {
    const on = option.value === this._selected;
    const disabled = !!option.disabledReason;
    return html`
      <button type="button" class=${on ? 'option on' : 'option'} ?disabled=${disabled}
        aria-pressed=${on} title=${option.disabledReason || ''}
        @click=${() => { this._selected = option.value; }}>
        ${this.#lead(option)}
        <span class="text">
          <span class="option-title">${option.title}</span>
          <span class=${disabled ? 'option-sub why' : 'option-sub'}>${disabled ? option.disabledReason : option.sub}</span>
        </span>
        ${option.pill ? html`<rbx-pill tone="warn">${option.pill}</rbx-pill>` : ''}
        ${on ? html`<rbx-icon name="check" size="12"></rbx-icon>` : ''}
      </button>
    `;
  }

  render() {
    if (!this.open) return html``;
    const visible = this._filter === 'All' ? this.options : this.options.filter((o) => o.group === this._filter);
    const tabs = ['All', ...this.filters].map((f) => ({ value: f, label: f }));
    return html`
      <div class="scrim" @click=${(e) => e.target === e.currentTarget && this.#cancel()}>
        <div class="dialog" role="dialog" aria-modal="true" aria-label=${this.heading}
          style=${styleMap({ width: `${this.width}px` })}>
          <div class="header">
            <div>
              <h2 class="title">${this.heading}</h2>
              ${this.subtitle ? html`<div class="subtitle">${this.subtitle}</div>` : ''}
            </div>
            <icon-button variant="ghost" icon="close" label="Close" @click=${this.#cancel}></icon-button>
          </div>
          <div class="body">
            ${this.filters.length ? html`
              <div class="filters">
                <rbx-segmented-control .options=${tabs} .value=${this._filter}
                  @sc-change=${(e) => { this._filter = e.detail.value; }}></rbx-segmented-control>
              </div>
            ` : ''}
            <div class="list">${visible.map((o) => this.#renderOption(o))}</div>
            ${this.errorMessage ? html`<div class="error" role="alert">${this.errorMessage}</div>` : ''}
          </div>
          <div class="footer">
            <rbx-button variant="outlined" ?disabled=${this.busy} @click=${this.#cancel}>Cancel</rbx-button>
            <rbx-button variant="primary" ?disabled=${this.busy || !this._selected || this._selected === this.current}
              @click=${this.#confirm}>${this.confirmLabel}</rbx-button>
          </div>
        </div>
      </div>
    `;
  }
}

customElements.define('library-picker-modal', LibraryPickerModal);
