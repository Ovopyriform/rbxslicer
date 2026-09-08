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
  CMD_GET_MATERIALS,
  CMD_SAVE_MATERIAL,
  CMD_DELETE_MATERIAL,
  CMD_GET_MATERIAL_TYPES,
  CMD_ADD_MATERIAL,
  CMD_SET_FAVOURITE,
  CMD_GET_MODEL_LIBRARIES,
  CMD_SET_MODEL_FAVOURITE,
  CMD_SAVE_MODEL,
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

  /**
   * Requests the full effective material library — bundled defaults plus any user
   * overrides/additions — as a flat array. One call; search/faceting happens in the UI.
   *
   * @returns {Promise<import('./bridge-contract.js').MaterialSummary[]>}
   */
  getMaterials: () => call(CMD_GET_MATERIALS),

  /**
   * Persists an edit to one material. Editing a bundled DEFAULT material writes a user
   * override, promoting it to OVERRIDDEN.
   *
   * @param {string} id
   * @param {import('./bridge-contract.js').MaterialPatch} patch
   * @returns {Promise<import('./bridge-contract.js').MaterialSummary[]>} the refreshed library
   */
  saveMaterial: (id, patch) => call(CMD_SAVE_MATERIAL, { id, patch }),

  /**
   * Deletes the user file behind one material — resets an OVERRIDDEN entry to its bundled
   * default, or removes a USER entry entirely.
   *
   * @param {string} id
   * @returns {Promise<import('./bridge-contract.js').MaterialSummary[]>} the refreshed library
   */
  deleteMaterial: (id) => call(CMD_DELETE_MATERIAL, { id }),

  /**
   * Requests every material type the library recognises, for the detail dialog's create-mode
   * Material picker.
   *
   * @returns {Promise<import('./bridge-contract.js').MaterialTypeOption[]>}
   */
  getMaterialTypes: () => call(CMD_GET_MATERIAL_TYPES),

  /**
   * Creates a new user-only material from a blank Java-side draft of the given type plus the
   * same 13-field patch a {@link saveMaterial} sends — the create form is literally the edit
   * form, so the two writes speak the same shape.
   *
   * @param {string} materialCode
   * @param {import('./bridge-contract.js').MaterialPatch} patch
   * @returns {Promise<import('./bridge-contract.js').AddMaterialResponse>}
   */
  addMaterial: (materialCode, patch) => call(CMD_ADD_MATERIAL, { materialCode, patch }),

  /**
   * Favourites or unfavourites one material. A favourite is a per-user preference, not material
   * file content — this never promotes a DEFAULT material to OVERRIDDEN.
   *
   * @param {string} id
   * @param {boolean} favourite
   * @returns {Promise<import('./bridge-contract.js').MaterialSummary[]>} the refreshed library
   */
  setFavourite: (id, favourite) => call(CMD_SET_FAVOURITE, { id, favourite }),

  /**
   * Requests every open model library plus every model across all of them, flattened into one
   * state. One call; search/faceting happens in the UI.
   *
   * @returns {Promise<import('./bridge-contract.js').ModelLibraryState>}
   */
  getModelLibraries: () => call(CMD_GET_MODEL_LIBRARIES),

  /**
   * Favourites or unfavourites one model. A favourite is a per-user preference, not archive
   * content.
   *
   * @param {string} libraryId
   * @param {string} modelId
   * @param {boolean} favourite
   * @returns {Promise<import('./bridge-contract.js').ModelLibraryState>} the refreshed state
   */
  setModelFavourite: (libraryId, modelId, favourite) =>
    call(CMD_SET_MODEL_FAVOURITE, { libraryId, modelId, favourite }),

  /**
   * Persists an edit to one model's catalog metadata (name/description only — categories are
   * preserved by Java). Fails with a conflict if the owning library is read-only.
   *
   * @param {string} libraryId
   * @param {string} modelId
   * @param {import('./bridge-contract.js').ModelPatch} patch
   * @returns {Promise<import('./bridge-contract.js').ModelLibraryState>} the refreshed state
   */
  saveModel: (libraryId, modelId, patch) => call(CMD_SAVE_MODEL, { libraryId, modelId, patch }),
};
