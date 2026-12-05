import { LitElement, html, css } from 'lit';
import '../design-system/rbx-button.js';
import '../design-system/rbx-icon.js';
import './printer-head-section.js';
import './printer-materials-section.js';
import './print-settings-section.js';
import './bed-viewport.js';
import { bridge } from '../bridge/java-bridge.js';
import { setUndoTarget, undoTarget } from '../state/project-undo.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').PrintProfileState} PrintProfileState */

/**
 * `<prepare-view>` — the Prepare screen's shell: a viewport stage on the left, a 320px settings
 * panel on the right. Ported from `ui_kits/rbxslicer/Prepare.jsx`'s layout. The stage is a real
 * `<bed-viewport>` (the active printer's bed plus its print volume as a dashed outline — see
 * `BED_MODELS.md`); a model can be selected there and edited through its floating toolbar — see
 * "Model edits" below.
 *
 * The Print head and Materials sections are real and identical to the Monitor idle page's
 * (`printer-head-section.js`/`printer-materials-section.js`, fed by the active printer's
 * `PrinterSummary`). They stay fixed at the top of the panel; below them the Print settings
 * (`print-settings-section.js`, fed by `printProfiles` — profile picker plus the overridable
 * settings) scroll in a region with no scrollbar, and a round button at its edge jumps to the end
 * that isn't in view, as in the design. The button has a hairline border rather than the design's
 * drop shadow: `--shadow-md` isn't a design token and the product has exactly two real shadows.
 * Deliberately absent, because the pieces they'd show don't exist yet:
 * - No tool strip (move/rotate/scale…), orient gizmo, or `ViewportInfo` overlay (a selected model's
 *   move/rotate grab handles and Move/Rotate details panel are real, in `bed-viewport.js`) — `Viewport.jsx` is
 *   itself a static SVG mock in the design source, not a real renderer to port.
 *
 * **Model edits.** `<bed-viewport>` re-emits `model-extruder-change` `{index, extruder}`,
 * `model-scale-change` `{index, scale}` (from its toolbar) and `model-placement-change`
 * `{index, x, y, z, turn, lean, twist}` (from its grab handles / details panel) and
 * `model-delete` `{index, path}` (toolbar trash button, or Delete/Backspace on the canvas — no confirm,
 * but undoable; `path` names a node inside a group, `[]` the whole model — `model-extruder-change`
 * carries one too), `model-ungroup` `{index, path}` (the toolbar's Ungroup on a group the user made),
 * `model-lock-change` `{index, path, locked}` (its padlock on a top-level user group)
 * and `model-group` `{indices, name}` (the group toolbar over two or more models picked
 * together); this view makes the bridge round trip under one
 * in-flight lock (passed back down as `busy`, with a failure as `error`). Nothing changes locally —
 * the new value arrives by the `projectModels` push, like every other project edit.
 *
 * **Undo.** While mounted this view is the Edit menu's *undo target* (`state/project-undo.js`):
 * Cmd/Ctrl+Z and Shift+Z, or Edit > Undo/Redo, reach `undo()`/`redo()` here and make the
 * `CMD_UNDO_PROJECT`/`CMD_REDO_PROJECT` round trip under the same in-flight lock as every edit.
 * `projectUndo` (`{canUndo, canRedo}`, from the push) says what the active project has; both are
 * withheld while there is no project or it is slicing. Other views never register, so the menu is
 * unavailable there.
 *
 * **Copy and paste.** The same target carries Edit > Copy/Paste and Cmd/Ctrl+C / +V. Copy needs
 * exactly one top-level model or group selected (`bed-viewport`'s `selection-change` `{copyIndex, canDelete, canGroup, canUngroup}`;
 * nothing, several picks, or a node inside a group is `null`) and makes the `CMD_COPY_PROJECT_MODEL`
 * round trip; Paste (enabled once anything was copied this session) makes `CMD_PASTE_PROJECT_MODEL`
 * under the same lock — one undo step — and has the viewport select the new model when it arrives.
 * The clipboard itself lives in Java, so it also pastes into another project.
 *
 * **No projects.** With `noProjects` set (an active printer that has no open project, decided by
 * `workspace-mode.js`), the stage and side panel are dimmed and `inert` and a centred card offers
 * "Create new project" / "Open existing project". Ported from `Prepare.jsx`'s `empty` state, with
 * the drop-zone affordances (dashed border, hover tint, "drop a file" copy) and the "Recent
 * models" grid left out — there is no drag-and-drop, and the card is about projects, not models.
 * The buttons make no bridge call (Rule B-5/L-7): they fire the same `project-source-chosen`
 * `{mode: 'create' | 'open'}` event `add-project-modal.js` does, so the parent's one handler runs
 * both routes.
 *
 * Those halves instead name themselves honestly rather than hiding — "the app never hides an
 * unavailable action" (Rule L-9's source guidance), extended here to an unavailable screen.
 */
/**
 * Whether anything has been copied since the app started. The clipboard is in Java; this only lets a
 * freshly mounted view (the user came back from another mode) know Paste is available.
 */
let clipboardFilled = false;

class PrepareView extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} the active printer, for the Print head / Materials sections */
    printer: { type: Object },
    /** @type {?PrintProfileState} the Quality picker's state, from `AppState#printProfiles` */
    printProfiles: { type: Object },
    /** @type {Object<string, import('../bridge/bridge-contract.js').PrintSettingSpec>} the Advanced settings dialog's controls, from `AppState#printSettingSpecs` */
    printSettingSpecs: { type: Object },
    /** @type {import('../bridge/bridge-contract.js').ProjectModel[]} the active project's models */
    models: { type: Array },
    /** @type {?string} the active project's id, under which the stage remembers its camera view */
    projectKey: { type: String },
    /** Show the "no projects" overlay (create / open a project) over the dimmed stage and panel. */
    noProjects: { type: Boolean },
    /** The active project is being sliced: it refuses edits (409), so the stage and panel are dimmed and `inert`
     *  (`workspace-mode.js` puts the slice progress dialog over this view). */
    slicing: { type: Boolean },
    /** @type {{canUndo: boolean, canRedo: boolean}} what the active project can undo/redo, from `AppState#projectUndo` */
    projectUndo: { type: Object },
    _busy: { state: true },
    _error: { state: true },
    /** The top-level index of the one model or group selected on the stage (what Copy would take), or `null`. */
    _copyIndex: { state: true },
    /** @private bed-viewport's last `selection-change` detail */
    _selection: { state: true },
    /** A model has been copied (see {@link clipboardFilled}). */
    _clipped: { state: true },
    /** The settings scroller's overflow: `over` = content taller than the region, `atEnd` = scrolled to the bottom. */
    _scroll: { state: true },
  };

  static styles = css`
    :host {
      display: grid;
      grid-template-columns: 1fr var(--w-side-panel);
      height: 100%;
      min-height: 0;
      overflow: hidden;
    }

    .stage {
      background: var(--surface);
      padding: 0 var(--sp-2) var(--sp-5) var(--sp-5);
      min-width: 0;
      min-height: 0;
    }

    .canvas {
      position: relative;
      height: 100%;
      overflow: hidden;
      border-radius: var(--r-lg);
      border: var(--hairline) solid var(--border);
      background: linear-gradient(180deg, var(--canvas-from) 0%, var(--canvas-to) 100%);
    }

    .side {
      display: flex;
      flex-direction: column;
      min-width: 0;
      min-height: 0;
      border-left: var(--hairline) solid var(--border);
      background: var(--surface);
      overflow: hidden;
    }

    .settings {
      position: relative;
      flex: 1;
      min-height: 0;
    }

    .scroller {
      height: 100%;
      overflow-y: auto;
      scrollbar-width: none;
    }

    .scroll-button {
      position: absolute;
      left: 50%;
      transform: translateX(-50%);
      z-index: 2;
      width: 28px;
      height: 28px;
      padding: 0;
      display: flex;
      align-items: center;
      justify-content: center;
      border: var(--hairline) solid var(--border);
      border-radius: 50%;
      background: var(--surface);
      color: var(--text-2);
      cursor: pointer;
    }
    .scroll-button:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }
    .scroll-button.down {
      bottom: 8px;
    }
    .scroll-button.up {
      top: 8px;
    }
    .scroll-button.up rbx-icon {
      transform: rotate(180deg);
    }

    .viewport {
      height: 100%;
    }
    .viewport[inert] {
      opacity: 0.3;
    }
    .side[inert] {
      opacity: 0.45;
    }

    .empty {
      position: absolute;
      inset: 0;
      z-index: 1;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 40px;
      overflow-y: auto;
    }

    .empty-card {
      box-sizing: border-box;
      width: 100%;
      max-width: 480px;
      padding: 44px 60px;
      text-align: center;
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-lg);
    }

    .empty-badge {
      width: 48px;
      height: 48px;
      margin: 0 auto 16px;
      display: grid;
      place-items: center;
      background: var(--surface-2);
      color: var(--text-2);
      border-radius: var(--r-md);
    }

    .empty-title {
      margin: 0 0 6px;
      font-size: var(--fs-16);
      font-weight: var(--fw-medium);
      color: var(--text);
    }

    .empty-description {
      margin: 0 0 18px;
      font-size: var(--fs-13);
      color: var(--text-3);
    }

    .empty-actions {
      display: flex;
      gap: 8px;
      justify-content: center;
      flex-wrap: wrap;
    }
  `;

  constructor() {
    super();
    this.printer = null;
    this.printProfiles = null;
    this.printSettingSpecs = {};
    this.models = [];
    this.noProjects = false;
    this.slicing = false;
    this.projectUndo = { canUndo: false, canRedo: false };
    this._busy = false;
    this._error = '';
    this._copyIndex = null;
    this._selection = {};
    this._clipped = clipboardFilled;
    this._scroll = { over: false, atEnd: false };
  }

  #resizeObserver = new ResizeObserver(() => this.#measure());

  connectedCallback() {
    super.connectedCallback();
    if (this.hasUpdated) this.updated(); // re-attached without a render: register again
  }

  firstUpdated() {
    const scroller = this.shadowRoot.querySelector('.scroller');
    this.#resizeObserver.observe(scroller);
    if (scroller.firstElementChild) this.#resizeObserver.observe(scroller.firstElementChild);
    this.#measure();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#resizeObserver.disconnect();
    if (undoTarget() === this.#undoTarget) setUndoTarget(null);
    this.#undoTarget = null;
  }

  /** The target this view last registered, so unmounting withdraws only its own. */
  #undoTarget = null;

  updated() {
    const editable = !this.noProjects && !this.slicing;
    this.#undoTarget = {
      canUndo: editable && !!this.projectUndo?.canUndo,
      canRedo: editable && !!this.projectUndo?.canRedo,
      canCopy: editable && this._copyIndex !== null,
      canPaste: editable && this._clipped,
      canDelete: editable && !!this._selection.canDelete,
      canGroup: editable && !!this._selection.canGroup,
      canUngroup: editable && !!this._selection.canUngroup,
      undo: () => this.#editModel('undoProject', () => bridge.undoProject()),
      redo: () => this.#editModel('redoProject', () => bridge.redoProject()),
      copy: () => this.#copySelection(),
      paste: () => this.#paste(),
      delete: () => this.renderRoot.querySelector('bed-viewport')?.deleteSelected(),
      group: () => this.renderRoot.querySelector('bed-viewport')?.groupPicked(),
      ungroup: () => this.renderRoot.querySelector('bed-viewport')?.ungroupSelected(),
    };
    setUndoTarget(this.#undoTarget);
  }

  #measure() {
    const el = this.shadowRoot?.querySelector('.scroller');
    if (!el) return;
    const over = el.scrollHeight > el.clientHeight + 1;
    const atEnd = el.scrollTop + el.clientHeight >= el.scrollHeight - 2;
    if (over !== this._scroll.over || atEnd !== this._scroll.atEnd) this._scroll = { over, atEnd };
  }

  #scrollTo(down) {
    const el = this.shadowRoot.querySelector('.scroller');
    el.scrollTo({ top: down ? el.scrollHeight : 0, behavior: 'smooth' });
  }

  #renderScrollButton() {
    const { over, atEnd } = this._scroll;
    if (!over) return '';
    const down = !atEnd;
    const label = down ? 'Scroll to bottom' : 'Scroll to top';
    return html`
      <button type="button" class="scroll-button ${down ? 'down' : 'up'}" aria-label=${label} title=${label}
        @click=${() => this.#scrollTo(down)}>
        <rbx-icon name="chevronDown" size="14"></rbx-icon>
      </button>
    `;
  }

  /** One write at a time; a failure is shown under the toolbar until the next attempt. */
  async #editModel(label, write) {
    if (this._busy) return;
    this._error = '';
    this._busy = true;
    try {
      await write();
    } catch (err) {
      console.error(`${label} failed:`, err);
      this._error = err.message;
    } finally {
      this._busy = false;
    }
  }

  #onSelectionChange(e) {
    this._copyIndex = e.detail.copyIndex;
    this._selection = e.detail;
  }

  /** Copies the selected top-level model or group; the project is untouched, so there is nothing to wait for on the stage. */
  #copySelection() {
    const index = this._copyIndex;
    if (index === null) return;
    return this.#editModel('copyProjectModel', async () => {
      await bridge.copyProjectModel(index);
      clipboardFilled = true;
      this._clipped = true;
    });
  }

  /** Pastes the copied model and selects it once it arrives in the push. */
  #paste() {
    return this.#editModel('pasteProjectModel', async () => {
      const { index } = await bridge.pasteProjectModel();
      this.renderRoot.querySelector('bed-viewport')?.selectModel(index);
    });
  }

  #onExtruderChange(e) {
    const { index, path, extruder } = e.detail;
    return this.#editModel('setProjectModelExtruder', () => bridge.setProjectModelExtruder(index, extruder, path));
  }

  #onScaleChange(e) {
    const { index, scale } = e.detail;
    return this.#editModel('setProjectModelScale', () => bridge.setProjectModelScale(index, scale));
  }

  #onPlacementChange(e) {
    const { index, ...placement } = e.detail;
    return this.#editModel('setProjectModelPlacement', () => bridge.setProjectModelPlacement(index, placement));
  }

  #onDelete(e) {
    const { index, path } = e.detail;
    return this.#editModel('removeProjectModel', () => bridge.removeProjectModel(index, path));
  }

  #onUngroup(e) {
    const { index, path } = e.detail;
    return this.#editModel('ungroupProjectModel', () => bridge.ungroupProjectModel(index, path));
  }

  #onLockChange(e) {
    const { index, locked } = e.detail;
    return this.#editModel('setProjectGroupLocked', () => bridge.setProjectGroupLocked(index, locked));
  }

  #onGroup(e) {
    const { indices, name } = e.detail;
    return this.#editModel('groupProjectModels', () => bridge.groupProjectModels(indices, name));
  }

  #chooseProjectSource(mode) {
    this.dispatchEvent(new CustomEvent('project-source-chosen', {
      detail: { mode },
      bubbles: true,
      composed: true,
    }));
  }

  #renderNoProjects() {
    const name = this.printer?.name;
    return html`
      <div class="empty">
        <div class="empty-card">
          <div class="empty-badge"><rbx-icon name="brandMark" size="22"></rbx-icon></div>
          <h3 class="empty-title">No projects yet</h3>
          <p class="empty-description">
            ${name ? `Projects belong to ${name}.` : 'Projects belong to a printer.'}
            Create a new one, or open a .rbxproj file already on disk.
          </p>
          <div class="empty-actions">
            <rbx-button variant="primary" @click=${() => this.#chooseProjectSource('create')}>
              <rbx-icon name="plus" size="12"></rbx-icon> Create new project
            </rbx-button>
            <rbx-button variant="outlined" @click=${() => this.#chooseProjectSource('open')}>
              <rbx-icon name="folder" size="12"></rbx-icon> Open existing project
            </rbx-button>
          </div>
        </div>
      </div>
    `;
  }

  render() {
    return html`
      <div class="stage">
        <div class="canvas">
          <div class="viewport" ?inert=${this.noProjects || this.slicing}>
            <bed-viewport .printer=${this.printer} .models=${this.models ?? []}
              .projectKey=${this.projectKey}
              .busy=${this._busy} .error=${this._error}
              @selection-change=${this.#onSelectionChange}
              @model-extruder-change=${this.#onExtruderChange}
              @model-scale-change=${this.#onScaleChange}
              @model-placement-change=${this.#onPlacementChange}
              @model-delete=${this.#onDelete}
              @model-ungroup=${this.#onUngroup}
              @model-lock-change=${this.#onLockChange}
              @model-group=${this.#onGroup}></bed-viewport>
          </div>
          ${this.noProjects ? this.#renderNoProjects() : ''}        </div>
      </div>
      <div class="side" ?inert=${this.noProjects || this.slicing}>
        <printer-head-section .printer=${this.printer}></printer-head-section>
        <printer-materials-section .printer=${this.printer}></printer-materials-section>
        <div class="settings">
          <div class="scroller" @scroll=${this.#measure}>
            <print-settings-section .state=${this.printProfiles} .specs=${this.printSettingSpecs}></print-settings-section>
          </div>
          ${this.#renderScrollButton()}
        </div>
      </div>
    `;
  }
}

customElements.define('prepare-view', PrepareView);
