/**
 * The one place the Edit menu's Undo/Redo find out whether a project can be undone right now.
 *
 * Project undo is only meaningful while the Prepare view shows an active project, so the mounted
 * `<prepare-view>` registers itself here as the *undo target* and withdraws on unmount. Everything
 * else — `edit-focus.js` (menu enabled state), `app-root.js` (menu dispatch), `menu-bar.js`
 * (win/linux menu) — reads it from here instead of reaching into the view (Rule L-7).
 *
 * @typedef {Object} UndoTarget
 * @property {boolean} canUndo
 * @property {boolean} canRedo
 * @property {() => Promise<unknown>} undo
 * @property {() => Promise<unknown>} redo
 */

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
 * availability changed, so a re-register with the same flags is silent.
 *
 * @param {?UndoTarget} next
 */
export function setUndoTarget(next) {
  const changed = (target?.canUndo ?? false) !== (next?.canUndo ?? false)
    || (target?.canRedo ?? false) !== (next?.canRedo ?? false);
  target = next;
  if (changed) for (const listener of listeners) listener();
}

/**
 * @param {() => void} listener called when Undo/Redo availability changes
 * @returns {() => void} unsubscribe
 */
export function onUndoTargetChange(listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}
