/**
 * Bridge contract — paired with BridgeContract.java (Rule B-7).
 *
 * Both sides must define the same VERSION and command names.
 * Review and update them together in the same change.
 *
 * A contract test should fail when the two VERSIONs diverge
 * without both being updated (Rule TE-4 — TODO once contract is stable).
 */

/**
 * Bridge protocol version. Increment on any backwards-incompatible change
 * to command names or payload shapes (Rule B-7).
 *
 * @type {number}
 */
export const BRIDGE_VERSION = 2;

// ── Command names — keep in sync with BridgeContract.java ─────────────────

/** @type {string} */
export const CMD_HANDSHAKE = 'handshake';

/** @type {string} */
export const CMD_GET_APP_STATE = 'getAppState';

/** @type {string} */
export const CMD_OPEN_FILE = 'openFile';

/** @type {string} */
export const CMD_SET_MENU_STATE = 'setMenuState';

/** @type {string} */
export const CMD_GET_TITLE_BAR = 'getTitleBar';

// ── Payload typedefs (JSDoc only — no runtime values) ────────────────────

/**
 * @typedef {Object} HandshakeRequest
 * @property {string} command — always 'handshake'
 * @property {number} version — BRIDGE_VERSION
 */

/**
 * @typedef {Object} HandshakeResponse
 * @property {boolean} ok          — true when versions match
 * @property {number}  javaVersion — Java's BRIDGE_VERSION
 */

/**
 * @typedef {Object} OpenFileResponse
 * @property {string} path — absolute path chosen by the user
 */

/**
 * @typedef {Object} AppState
 * @property {string} status  — e.g. 'idle'
 * @property {number} version — bridge contract version
 */

/**
 * @typedef {Object} TitleBarState
 * @property {boolean} supported  — false off JBR; the system title bar is kept in that case
 * @property {number}  [height]     — client-area height reserved for the strip, in px
 * @property {number}  [leftInset]  — space occupied by title bar controls on the left, in px
 * @property {number}  [rightInset] — space occupied by title bar controls on the right, in px
 */
