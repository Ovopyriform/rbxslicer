/**
 * Keyboard accelerators off macOS (Rule M-2). Java owns the bindings — `MenuBarFactory` builds each
 * `Action`'s `KeyStroke` and the handshake hands the table to the page — but the page has to listen
 * for them: JBR's windowed JCEF never calls a Java `CefKeyboardHandler` on Windows and the browser
 * owns key focus, so no key press on the page reaches Swing. Matching a `keydown` here and running the
 * same dispatch a menu click uses is the only path that delivers them.
 *
 * @typedef {Object} Accelerator
 * @property {string} id command id, as `MenuBarFactory` keys it (e.g. `file.newProject`)
 * @property {string} key the key, one character (`N`, `1`, `,`)
 * @property {boolean} ctrl
 * @property {boolean} shift
 * @property {boolean} alt
 * @property {boolean} meta
 */

/** Commands the browser already performs natively on a focused text field — left alone there. */
const NATIVE_EDIT_IDS = new Set(['edit.undo', 'edit.redo', 'edit.cut', 'edit.copy', 'edit.paste', 'edit.selectAll']);

/**
 * @param {Accelerator[]} table
 * @param {KeyboardEvent} event
 * @returns {string|null} the id of the accelerator the key press matches, if any
 */
export function matchAccelerator(table, event) {
  if (!event.key) return null;
  const key = event.key.toLowerCase();
  const hit = table.find((a) =>
    a.key.toLowerCase() === key
    && a.ctrl === event.ctrlKey && a.shift === event.shiftKey
    && a.alt === event.altKey && a.meta === event.metaKey);
  return hit ? hit.id : null;
}

/**
 * Whether a matched accelerator should be handled by the app rather than left to the browser.
 * A focused text field keeps the native editing shortcuts; anything the menu shows as unavailable is
 * left for Chromium too (e.g. Ctrl+A selecting page text while Select all is disabled).
 *
 * @param {string} id
 * @param {{ editable: boolean, enabled: boolean }} context
 * @returns {boolean}
 */
export function shouldHandle(id, { editable, enabled }) {
  if (editable && NATIVE_EDIT_IDS.has(id)) return false;
  return enabled;
}
