/**
 * The one place the menus' Undo/Redo, Copy/Paste, Delete and Group/Ungroup find out whether the
 * Prepare view's project can take them right now.
 *
 * Project undo, and copying and pasting models, are only meaningful while the Prepare view shows an
 * active project, so the mounted `<prepare-view>` registers itself here as the *undo target* and
 * withdraws on unmount. Everything else — `edit-focus.js` (menu enabled state), `app-root.js` (menu
 * dispatch), `menu-availability.js` (accelerators) — reads it from here instead of reaching into the view
 * (Rule L-7).
 *
 * @typedef {Object} UndoTarget
 * @property {boolean} canUndo
 * @property {boolean} canRedo
 * @property {boolean} canCopy — a single top-level model or group is selected
 * @property {boolean} canPaste — a model has been copied
 * @property {boolean} canDelete — one model, group or node inside a group is selected
 * @property {boolean} canGroup — two or more models are picked
 * @property {boolean} canUngroup — a group the user made is selected
 * @property {() => Promise<unknown>} undo
 * @property {() => Promise<unknown>} redo
 * @property {() => Promise<unknown>} copy
 * @property {() => Promise<unknown>} paste
 * @property {() => void} delete
 * @property {() => void} group
 * @property {() => void} ungroup
 */

const SYNCED_FLAGS = ['canUndo', 'canRedo', 'canPaste', 'canDelete', 'canGroup', 'canUngroup'];

/** @type {?UndoTarget} */
let target = null;

/** @type {Set<() => void>} */
const listeners = new Set();

/** @returns {?UndoTarget} the registered target, or `null` when no Prepare view is showing a project */
export function undoTarget() {
  return target;
}

/**
 * Registers (or, with `null`, withdraws) the undo target. Listeners are told only when
 * availability (all but Copy, which is always on) changed, so a re-register with the same flags is silent.
 *
 * @param {?UndoTarget} next
 */
export function setUndoTarget(next) {
  const changed = SYNCED_FLAGS.some((flag) => (target?.[flag] ?? false) !== (next?.[flag] ?? false));
  target = next;
  if (changed) for (const listener of listeners) listener();
}

/**
 * @param {() => void} listener called when availability changes
 * @returns {() => void} unsubscribe
 */
export function onUndoTargetChange(listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}
