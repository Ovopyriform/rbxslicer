/**
 * Single module encapsulating all Java bridge calls (Rule B-5).
 *
 * No component calls window.javaCall directly — all bridge traffic
 * goes through the functions exported from this module. This is the
 * sole abstraction boundary, making it straightforward to swap in a
 * mock during unit tests (Rule TE-2).
 *
 * All calls return a Promise (Rule B-1). Java resolves or rejects
 * asynchronously; never block either thread waiting for the other.
 */

import {
  BRIDGE_VERSION,
  CMD_HANDSHAKE,
  CMD_GET_APP_STATE,
  CMD_OPEN_FILE,
  CMD_SET_MENU_STATE,
  CMD_GET_TITLE_BAR,
} from './bridge-contract.js';

// ── Low-level call ────────────────────────────────────────────────────────

/**
 * Sends a JSON command to Java and returns a Promise for the response.
 *
 * @param {string} command  - command name (from bridge-contract.js)
 * @param {Object} [payload] - additional payload fields merged into the message
 * @returns {Promise<any>}
 */
function call(command, payload = {}) {
  return new Promise((resolve, reject) => {
    if (typeof window.javaCall !== 'function') {
      reject(new Error('javaCall is not available — is the JCEF bridge initialised?'));
      return;
    }
    window.javaCall({
      request: JSON.stringify({ command, ...payload }),
      onSuccess: (response) => {
        try {
          resolve(JSON.parse(response));
        } catch (e) {
          resolve(response); // non-JSON response — pass through as string
        }
      },
      onFailure: (_code, message) => reject(new Error(message)),
    });
  });
}

// ── Public bridge API ─────────────────────────────────────────────────────

export const bridge = {
  /**
   * Startup handshake — first call the UI makes after the bridge is available.
   * On version mismatch the caller must surface a fatal error (Rule B-7).
   *
   * @returns {Promise<import('./bridge-contract.js').HandshakeResponse>}
   */
  handshake: () => call(CMD_HANDSHAKE, { version: BRIDGE_VERSION }),

  /**
   * Requests the current application state from Java.
   *
   * @returns {Promise<import('./bridge-contract.js').AppState>}
   */
  getAppState: () => call(CMD_GET_APP_STATE),

  /**
   * Opens the native file chooser and returns the chosen path.
   * Rejects with message 'cancelled' when the user dismisses the dialog.
   *
   * @returns {Promise<import('./bridge-contract.js').OpenFileResponse>}
   */
  openFile: () => call(CMD_OPEN_FILE),

  /**
   * Updates menu item states from JS (Rule M-3).
   *
   * @param {Object<string, boolean>} state - map of command IDs to enabled flag
   * @returns {Promise<void>}
   */
  setMenuState: (state) => call(CMD_SET_MENU_STATE, { state }),

  /**
   * Requests the current custom title bar metrics (full-bleed layout, see MainWindow.java).
   *
   * @returns {Promise<import('./bridge-contract.js').TitleBarState>}
   */
  getTitleBar: () => call(CMD_GET_TITLE_BAR),
};
