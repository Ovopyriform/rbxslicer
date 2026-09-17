import { LitElement, html, css } from 'lit';

/**
 * Win/linux menu bar — File/Help, rendered below the title bar strip in place of a native
 * `JMenuBar` (see `MenuBarFactory.java`'s class Javadoc, `jcef-lit-architecture.md` Rule M-1).
 * macOS never renders this component; its menu is the real AppKit screen menu bar instead.
 *
 * Net-new — no design-source component (same footing as `CMD_OPEN_EXTERNAL_URL`'s row in
 * rbxslicer-ui/CLAUDE.md's component map); built from tokens only, following the design's
 * sentence-case / hairline-border conventions used elsewhere (see window-chrome.js).
 *
 * Every click fires a composed, bubbling `menu-action` CustomEvent carrying the same command id
 * Java's menu actions use (`file.newProject`, `file.openProject`, `file.openFile`,
 * `file.newLibrary`, `file.openLibrary`, `file.quit`, `help.about`) — a click here and a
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
    this._onDocPointerDown = this._onDocPointerDown.bind(this);
    this._onDocKeyDown = this._onDocKeyDown.bind(this);
  }

  connectedCallback() {
    super.connectedCallback();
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

  _renderHelpMenu() {
    return html`
      <div class="panel" @pointerdown=${(e) => e.stopPropagation()}>
        ${this._renderItem('help.about', 'About rbxslicer')}
      </div>
    `;
  }

  _renderItem(action, label, hint) {
    return html`
      <div class="item" @click=${() => this._select(action)}>
        <span>${label}</span>
        ${hint ? html`<span class="hint">${hint}</span>` : ''}
      </div>
    `;
  }

  _toggle(e, menu) {
    e.stopPropagation();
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
