import { LitElement, html, css } from 'lit';
import { isEditableFocus } from '../state/edit-focus.js';
import { undoTarget } from '../state/project-undo.js';
import { workspaceCommand, WORKSPACE_COMMAND_IDS } from '../state/workspace-commands.js';

const SEP = null;

/** The menus in bar order. Items are `[command id, label, accelerator hint]`; `SEP` is a separator.
 *  Keep in step with `MenuBarFactory.java` and `messages.properties`. */
const MENUS = [
  {
    id: 'file',
    label: 'File',
    items: [
      ['file.newProject', 'New Project…', 'Ctrl+N'],
      ['file.openProject', 'Open Project…', 'Ctrl+O'],
      ['file.closeProject', 'Close Project', 'Ctrl+W'],
      SEP,
      ['file.newLibrary', 'New Library…'],
      ['file.openLibrary', 'Open Library…'],
      SEP,
      ['app.settings', 'Settings…', 'Ctrl+,'],
      ['file.quit', 'Quit', 'Ctrl+Q'],
    ],
  },
  {
    id: 'edit',
    label: 'Edit',
    items: [
      ['edit.undo', 'Undo', 'Ctrl+Z'],
      ['edit.redo', 'Redo', 'Ctrl+Shift+Z'],
      SEP,
      ['edit.cut', 'Cut', 'Ctrl+X'],
      ['edit.copy', 'Copy', 'Ctrl+C'],
      ['edit.paste', 'Paste', 'Ctrl+V'],
      ['edit.delete', 'Delete'],
      SEP,
      ['edit.selectAll', 'Select All', 'Ctrl+A'],
    ],
  },
  {
    id: 'view',
    label: 'View',
    items: [
      ['view.workspace', 'Workspace', 'Ctrl+1'],
      ['view.library', 'Library', 'Ctrl+2'],
      ['view.materials', 'Materials', 'Ctrl+3'],
      ['view.heads', 'Print Heads', 'Ctrl+4'],
      SEP,
      ['view.prepare', 'Prepare'],
      ['view.preview', 'Preview'],
      ['view.monitor', 'Monitor'],
      SEP,
      ['view.togglePrinters', 'Toggle Printers Panel'],
    ],
  },
  {
    id: 'project',
    label: 'Project',
    items: [
      ['project.addFromFile', 'Add Model from File…', 'Ctrl+I'],
      ['project.addFromLibrary', 'Add Model from Library'],
      SEP,
      ['project.group', 'Group', 'Ctrl+G'],
      ['project.ungroup', 'Ungroup', 'Ctrl+Shift+G'],
      ['project.arrange', 'Arrange'],
      SEP,
      ['project.slice', 'Slice', 'Ctrl+R'],
    ],
  },
  {
    id: 'printer',
    label: 'Printer',
    items: [
      ['printer.add', 'Add Printer…'],
      SEP,
      ['printer.send', 'Send to Printer'],
      ['printer.pause', 'Pause Print'],
      ['printer.resume', 'Resume Print'],
      ['printer.cancel', 'Cancel Print'],
    ],
  },
  {
    id: 'help',
    label: 'Help',
    items: [['help.about', 'About rbxslicer']],
  },
];

/**
 * Whether the menu item `id` can be chosen right now. Anything not listed is always available.
 *
 * @param {string} id
 * @returns {boolean}
 */
export function isEnabled(id) {
  const editable = isEditableFocus();
  const target = undoTarget();
  switch (id) {
    case 'edit.undo': return editable || !!target?.canUndo;
    case 'edit.redo': return editable || !!target?.canRedo;
    case 'edit.paste': return editable || !!target?.canPaste;
    case 'edit.cut':
    case 'edit.selectAll': return editable;
    case 'edit.delete': return !editable && !!target?.canDelete;
    case 'project.group': return !!target?.canGroup;
    case 'project.ungroup': return !!target?.canUngroup;
    default: return !WORKSPACE_COMMAND_IDS.includes(id) || !!workspaceCommand(id)?.enabled;
  }
}

/**
 * Win/linux menu bar — File/Edit/View/Project/Printer/Help, rendered below the title bar strip in
 * place of a native `JMenuBar` (see `MenuBarFactory.java`'s class Javadoc,
 * `jcef-lit-architecture.md` Rule M-1). macOS never renders this component; its menu is the real
 * AppKit screen menu bar instead.
 *
 * Net-new — no design-source component (same footing as `CMD_OPEN_EXTERNAL_URL`'s row in
 * rbxslicer-ui/CLAUDE.md's component map); built from tokens only. Menu text is **title case**
 * (`rbxslicer` stays lowercase) as desktop menus are, unlike the design's sentence case elsewhere.
 *
 * Every click fires a composed, bubbling `menu-action` CustomEvent carrying the same command id
 * Java's menu actions use (see `MENUS`) — a click here and a Java-side accelerator both end up in
 * app-root's one `_handleMenuAction` dispatch table (Rule L-7).
 *
 * The accelerator hints shown next to each item (e.g. "Ctrl+N") are display-only text — the real
 * keyboard bindings are Java's (`MenuBarFactory` defines them, the handshake sends the table);
 * `app-root.js` listens for them via `state/accelerators.js` (Rule M-2).
 */
class MenuBar extends LitElement {
  static properties = {
    /** @private which top-level menu is open, if any */
    _open: { state: true },
    /** @private ids that were unavailable when the open menu was opened */
    _disabled: { state: true },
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
    this._disabled = new Set();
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
    return MENUS.map((menu) => html`
      <div class="trigger ${this._open === menu.id ? 'open' : ''}"
           @pointerdown=${(e) => this._toggle(e, menu)}>
        ${menu.label}
        ${this._open === menu.id ? this._renderMenu(menu) : ''}
      </div>
    `);
  }

  _renderMenu(menu) {
    return html`
      <div class="panel" @pointerdown=${(e) => e.stopPropagation()}>
        ${menu.items.map((item) => {
          if (item === SEP) return html`<div class="sep"></div>`;
          const [id, label, hint] = item;
          return this._renderItem(id, label, hint, this._disabled.has(id));
        })}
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
    this._disabled = new Set(menu.items.filter((item) => item && !isEnabled(item[0])).map(([id]) => id));
    this._open = this._open === menu.id ? null : menu.id;
  }

  _select(action) {
    this._open = null;
    this.dispatchEvent(new CustomEvent('menu-action', {
      detail: action,
      bubbles: true,
      composed: true,
    }));
  }

  _onDocPointerDown(e) {
    // A press inside the bar is the trigger's (`_toggle`) or the panel's own to handle; closing here
    // would re-render the panel away before the item's `click` fires.
    if (e.composedPath().includes(this)) return;
    this._open = null;
  }

  _onDocKeyDown(e) {
    if (e.key === 'Escape') this._open = null;
  }
}

customElements.define('menu-bar', MenuBar);
