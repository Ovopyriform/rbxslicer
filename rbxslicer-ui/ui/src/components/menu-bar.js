import { LitElement, html, css } from 'lit';
import { isEditableFocus } from '../state/edit-focus.js';
import { undoTarget } from '../state/project-undo.js';

/**
 * Win/linux menu bar — File/Edit/Help, rendered below the title bar strip in place of a native
 * `JMenuBar` (see `MenuBarFactory.java`'s class Javadoc, `jcef-lit-architecture.md` Rule M-1).
 * macOS never renders this component; its menu is the real AppKit screen menu bar instead.
 *
 * Net-new — no design-source component (same footing as `CMD_OPEN_EXTERNAL_URL`'s row in
 * rbxslicer-ui/CLAUDE.md's component map); built from tokens only, following the design's
 * sentence-case / hairline-border conventions used elsewhere (see window-chrome.js).
 *
 * Every click fires a composed, bubbling `menu-action` CustomEvent carrying the same command id
 * Java's menu actions use (`file.newProject`, `file.openProject`, `file.openFile`,
 * `file.newLibrary`, `file.openLibrary`, `file.quit`, `edit.undo`/`redo`/`cut`/`copy`/`paste`/`selectAll`,
 * `help.about`) — a click here and a
 * Java-side accelerator both end up in app-root's one `_handleMenuAction` dispatch table
 * (Rule L-7).
 *
 * The accelerator hints shown next to each item (e.g. "Ctrl+N") are display-only text — the real
 * keyboard binding lives entirely in Java (`MenuBarFactory#installAccelerators`), never a JS
 * `keydown` listener (Rule M-2: unreliable against the heavyweight JCEF browser surface).
 */
class MenuBar extends LitElement {
  static properties = {
    /** @private which top-level menu is open, if any */
    _open: { state: true },
    /** @private whether a text field was focused when the Edit menu opened (gates Cut/Paste/…) */
    _editable: { state: true },
    /** @private the Prepare view's undo/paste availability when the Edit menu opened (also gates Undo/Redo/Paste) */
    _undo: { state: true },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      height: var(--h-status-bar);
      padding: 0 var(--sp-3);
      background: var(--surface-3);
      border-bottom: var(--hairline) solid var(--border);
      -webkit-user-select: none;
      user-select: none;
      position: relative;
    }

    .trigger {
      position: relative;
      padding: var(--sp-2) var(--sp-5);
      font-size: var(--fs-12);
      color: var(--text-2);
      border-radius: var(--r-sm);
      cursor: default;
    }

    .trigger:hover,
    .trigger.open {
      background: var(--surface-4);
      color: var(--text);
    }

    /* No box-shadow here — the design system rations shadows to exactly two (modal, reel-disc
       inset); depth otherwise comes from hairlines and surface steps (readme.md). */
    .panel {
      position: absolute;
      top: 100%;
      left: 0;
      min-width: 200px;
      margin-top: var(--sp-1);
      padding: var(--sp-2);
      background: var(--surface-2);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      z-index: 100;
    }

    .item {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--sp-10);
      padding: var(--sp-3) var(--sp-4);
      font-size: var(--fs-12);
      color: var(--text);
      border-radius: var(--r-sm);
      cursor: default;
    }

    .item:hover {
      background: var(--brand);
      color: #fff;
    }

    .item.disabled {
      color: var(--text-3);
      pointer-events: none;
    }

    .item .hint {
      color: var(--text-3);
    }

    .item:hover .hint {
      color: inherit;
      opacity: 0.8;
    }

    .sep {
      height: var(--hairline);
      margin: var(--sp-2) var(--sp-1);
      background: var(--border);
    }
  `;

  constructor() {
    super();
    this._open = null;
    this._editable = false;
    this._undo = { canUndo: false, canRedo: false, canPaste: false };
    this._onDocPointerDown = this._onDocPointerDown.bind(this);
    this._onDocKeyDown = this._onDocKeyDown.bind(this);
  }

  connectedCallback() {
    super.connectedCallback();
    // Keep focus (and any text selection) in the page while the menu is clicked — otherwise a
    // focused input blurs before Cut/Copy/Paste runs and the command has no target.
    this.addEventListener('mousedown', (e) => e.preventDefault());
    document.addEventListener('pointerdown', this._onDocPointerDown, true);
    document.addEventListener('keydown', this._onDocKeyDown, true);
  }

  disconnectedCallback() {
    document.removeEventListener('pointerdown', this._onDocPointerDown, true);
    document.removeEventListener('keydown', this._onDocKeyDown, true);
    super.disconnectedCallback();
  }

  render() {
    return html`
      <div class="trigger ${this._open === 'file' ? 'open' : ''}"
           @pointerdown=${(e) => this._toggle(e, 'file')}>
        File
        ${this._open === 'file' ? this._renderFileMenu() : ''}
      </div>
      <div class="trigger ${this._open === 'edit' ? 'open' : ''}"
           @pointerdown=${(e) => this._toggle(e, 'edit')}>
        Edit
        ${this._open === 'edit' ? this._renderEditMenu() : ''}
      </div>
      <div class="trigger ${this._open === 'help' ? 'open' : ''}"
           @pointerdown=${(e) => this._toggle(e, 'help')}>
        Help
        ${this._open === 'help' ? this._renderHelpMenu() : ''}
      </div>
    `;
  }

  _renderFileMenu() {
    return html`
      <div class="panel" @pointerdown=${(e) => e.stopPropagation()}>
        ${this._renderItem('file.newProject', 'New project', 'Ctrl+N')}
        ${this._renderItem('file.openProject', 'Open project…')}
        ${this._renderItem('file.openFile', 'Open file…', 'Ctrl+O')}
        <div class="sep"></div>
        ${this._renderItem('file.newLibrary', 'New library…')}
        ${this._renderItem('file.openLibrary', 'Open library…')}
        <div class="sep"></div>
        ${this._renderItem('file.quit', 'Quit', 'Ctrl+Q')}
      </div>
    `;
  }

  _renderEditMenu() {
    const e = this._editable;
    return html`
      <div class="panel" @pointerdown=${(ev) => ev.stopPropagation()}>
        ${this._renderItem('edit.undo', 'Undo', 'Ctrl+Z', !e && !this._undo.canUndo)}
        ${this._renderItem('edit.redo', 'Redo', 'Ctrl+Shift+Z', !e && !this._undo.canRedo)}
        <div class="sep"></div>
        ${this._renderItem('edit.cut', 'Cut', 'Ctrl+X', !e)}
        ${this._renderItem('edit.copy', 'Copy', 'Ctrl+C')}
        ${this._renderItem('edit.paste', 'Paste', 'Ctrl+V', !e && !this._undo.canPaste)}
        <div class="sep"></div>
        ${this._renderItem('edit.selectAll', 'Select all', 'Ctrl+A', !e)}
      </div>
    `;
  }

  _renderHelpMenu() {
    return html`
      <div class="panel" @pointerdown=${(e) => e.stopPropagation()}>
        ${this._renderItem('help.about', 'About rbxslicer')}
      </div>
    `;
  }

  _renderItem(action, label, hint, disabled = false) {
    return html`
      <div class="item ${disabled ? 'disabled' : ''}" aria-disabled=${disabled ? 'true' : 'false'}
           @click=${() => { if (!disabled) this._select(action); }}>
        <span>${label}</span>
        ${hint ? html`<span class="hint">${hint}</span>` : ''}
      </div>
    `;
  }

  _toggle(e, menu) {
    e.stopPropagation();
    // Sampled before opening: the menu must not steal focus (see the host's mousedown handler).
    if (menu === 'edit') {
      this._editable = isEditableFocus();
      const target = undoTarget();
      this._undo = { canUndo: !!target?.canUndo, canRedo: !!target?.canRedo, canPaste: !!target?.canPaste };
    }
    this._open = this._open === menu ? null : menu;
  }

  _select(action) {
    this._open = null;
    this.dispatchEvent(new CustomEvent('menu-action', {
      detail: action,
      bubbles: true,
      composed: true,
    }));
  }

  _onDocPointerDown() {
    this._open = null;
  }

  _onDocKeyDown(e) {
    if (e.key === 'Escape') this._open = null;
  }
}

customElements.define('menu-bar', MenuBar);
