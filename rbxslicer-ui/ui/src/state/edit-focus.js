import { bridge } from '../bridge/java-bridge.js';

const TEXT_INPUT_TYPES = new Set(['', 'text', 'search', 'url', 'tel', 'email', 'password', 'number']);

/** Edit commands that only make sense on an editable target; `edit.copy` is always available. */
const EDIT_ONLY_IDS = ['edit.undo', 'edit.redo', 'edit.cut', 'edit.paste', 'edit.selectAll'];

/**
 * The focused element, resolved through any number of shadow roots (`document.activeElement`
 * stops at the first shadow host).
 *
 * @returns {Element|null}
 */
function deepActiveElement() {
  let el = document.activeElement;
  while (el?.shadowRoot?.activeElement) el = el.shadowRoot.activeElement;
  return el;
}

/**
 * True when the focused element accepts typed text — an enabled, writable text `<input>`,
 * `<textarea>`, or a contenteditable. Read-only values are never editable, so they only get Copy.
 *
 * @returns {boolean}
 */
export function isEditableFocus() {
  const el = deepActiveElement();
  if (!el) return false;
  if (el instanceof HTMLTextAreaElement) return !el.readOnly && !el.disabled;
  if (el instanceof HTMLInputElement)
    return TEXT_INPUT_TYPES.has(el.type) && !el.readOnly && !el.disabled;
  return el.isContentEditable;
}

/**
 * Mirrors "is a text field focused?" into the native Edit menu's enabled state (Rule M-3), so
 * Cut/Paste/Undo/Redo/Select all grey out when only Copy is meaningful. Calls `setMenuState`
 * only when the answer changes. Mac's screen menu is the consumer; win/linux's Lit menu bar
 * reads {@link isEditableFocus} itself when it opens.
 *
 * @param {{ setMenuState: (state: Record<string, boolean>) => Promise<unknown> }} [api]
 * @returns {() => void} uninstall
 */
export function installEditMenuSync(api = bridge) {
  let last = null;
  const sync = () => {
    const editable = isEditableFocus();
    if (editable === last) return;
    last = editable;
    const state = { 'edit.copy': true };
    for (const id of EDIT_ONLY_IDS) state[id] = editable;
    api.setMenuState(state).catch((err) => console.warn('setMenuState failed:', err.message));
  };
  // focusout fires while activeElement is momentarily <body>, before focus lands on the next
  // field — sampling then would flicker the menu disabled→enabled on a field-to-field move, so
  // defer a task to let focus settle.
  const syncSoon = () => setTimeout(sync, 0);
  document.addEventListener('focusin', sync, true);
  document.addEventListener('focusout', syncSoon, true);
  sync();
  return () => {
    document.removeEventListener('focusin', sync, true);
    document.removeEventListener('focusout', syncSoon, true);
  };
}
