/**
 * Bridge contract — paired with BridgeContract.java (Rule B-7).
 *
 * Both sides must define the same VERSION and command names.
 * Review and update them together in the same change.
 *
 * BridgeContractTest.java (Rule TE-4) fails when the two VERSIONs, or the two command name
 * sets, diverge without both being updated.
 */

/**
 * Bridge protocol version. Increment on any backwards-incompatible change
 * to command names or payload shapes (Rule B-7).
 *
 * @type {number}
 */
export const BRIDGE_VERSION = 12;

// ── Command names — keep in sync with BridgeContract.java ─────────────────

/** @type {string} */
export const CMD_HANDSHAKE = 'handshake';

/** @type {string} */
export const CMD_GET_APP_STATE = 'getAppState';

/** @type {string} */
export const CMD_OPEN_FILE = 'openFile';

/** @type {string} */
export const CMD_SET_MENU_STATE = 'setMenuState';

/**
 * Requests the same window close as clicking the frame's close button. On macOS, Quit lives in
 * the screen menu bar's application menu and never sends this — it's the win/linux menu-bar's
 * "Exit" item calling into shell lifecycle, the one menu action that isn't pure JS state (every
 * other menu item pushes/is handled entirely in JS — see MenuBarFactory.java). No payload.
 *
 * @type {string}
 */
export const CMD_REQUEST_QUIT = 'requestQuit';

/**
 * Shows the native About dialog. On macOS, About lives in the screen menu bar's application menu
 * and never sends this — it's the win/linux menu-bar's "About rbxslicer" item calling into shell
 * lifecycle, the same carve-out {@link CMD_REQUEST_QUIT} is (see MenuBarFactory.java). No payload.
 *
 * @type {string}
 */
export const CMD_SHOW_ABOUT = 'showAbout';

/** @type {string} */
export const CMD_GET_TITLE_BAR = 'getTitleBar';

/** @type {string} */
export const CMD_GET_MATERIALS = 'getMaterials';

/**
 * Persists an edit to one material. Payload: { id, patch } where patch carries only the 13
 * user-editable fields (see {@link MaterialPatch}) — never the material type or cost, which
 * Java preserves from the existing entry. Editing a bundled DEFAULT material writes a user
 * override, promoting it to OVERRIDDEN. Responds with the full refreshed MaterialSummary[],
 * identical in shape to CMD_GET_MATERIALS's response, so no follow-up read is needed.
 *
 * @type {string}
 */
export const CMD_SAVE_MATERIAL = 'saveMaterial';

/**
 * Deletes the user .rbxmaterial file behind one material. Payload: { id }. For an OVERRIDDEN
 * entry this restores the bundled default ("reset to base"); for a USER entry it removes the
 * material entirely — both are the same Java operation. Responds with the full refreshed
 * MaterialSummary[].
 *
 * @type {string}
 */
export const CMD_DELETE_MATERIAL = 'deleteMaterial';

/**
 * Returns every material type the library recognises, as {@link MaterialTypeOption}[] — the
 * full domain list, not just the types already represented in the effective library, so the
 * detail dialog's create-mode Material picker can offer a type with no bundled material of its
 * own. Fetched once alongside {@link CMD_GET_MATERIALS}.
 *
 * @type {string}
 */
export const CMD_GET_MATERIAL_TYPES = 'getMaterialTypes';

/**
 * Creates a new user-only material. Payload: { materialCode, patch }, where patch is exactly
 * {@link CMD_SAVE_MATERIAL}'s {@link MaterialPatch} shape — the create form is literally the
 * same tabbed edit form a save uses, opened against a blank draft, so the two writes speak the
 * same shape. The id is minted by Java, never supplied by the caller. Responds with
 * {@link AddMaterialResponse}.
 *
 * @type {string}
 */
export const CMD_ADD_MATERIAL = 'addMaterial';

/**
 * Favourites or unfavourites one material. Payload: { id, favourite }. A favourite is a per-user
 * preference persisted outside the .rbxmaterial file — it never promotes a DEFAULT material to
 * OVERRIDDEN, unlike {@link CMD_SAVE_MATERIAL}. Responds with the full refreshed
 * MaterialSummary[], same convention as the other material writes.
 *
 * @type {string}
 */
export const CMD_SET_FAVOURITE = 'setFavourite';

/**
 * Returns every open model library plus every model across all of them, flattened into one
 * {@link ModelLibraryState}. Java marshals the full set in one call; search and faceting over it
 * are the UI's responsibility (Rule B-5), same convention as {@link CMD_GET_MATERIALS}. Model
 * identity is a `(libraryId, modelId)` pair, not a single id — a model id is only unique within
 * its own library.
 *
 * @type {string}
 */
export const CMD_GET_MODEL_LIBRARIES = 'getModelLibraries';

/**
 * Favourites or unfavourites one model. Payload: { libraryId, modelId, favourite }. A favourite
 * is a per-user preference persisted outside any `.rbxmlib` archive. Responds with the full
 * refreshed {@link ModelLibraryState}, same convention as {@link CMD_SET_FAVOURITE}.
 *
 * @type {string}
 */
export const CMD_SET_MODEL_FAVOURITE = 'setModelFavourite';

/**
 * Persists an edit to one model's catalog metadata. Payload: { libraryId, modelId, patch } where
 * patch carries only {@link ModelPatch}'s two fields — categories are preserved by Java, matching
 * the design's detail modal, which renders them read-only even in edit mode. Fails with a
 * conflict if the owning library is read-only (including the always-read-only bundled library).
 * Responds with the full refreshed {@link ModelLibraryState}.
 *
 * @type {string}
 */
export const CMD_SAVE_MODEL = 'saveModel';

/**
 * Persists an edit to one library's own name/description/colour metadata (as opposed to a
 * model's — see {@link CMD_SAVE_MODEL}). Payload: { libraryId, patch } where patch carries only
 * {@link LibraryPatch}'s three fields. Fails with a conflict for a read-only library (including
 * the always-read-only bundled libraries). Responds with the full refreshed
 * {@link ModelLibraryState}.
 *
 * @type {string}
 */
export const CMD_SAVE_LIBRARY = 'saveLibrary';

/**
 * Closes (un-registers) one open user library. Payload: { libraryId }. Non-destructive — the
 * `.rbxmlib` file on disk is never touched, only the open set and the persisted registry entry
 * are dropped; that library's favourites are kept (they are not archive content). Fails with a
 * conflict for a bundled library, which can never be closed. Responds with the full refreshed
 * {@link ModelLibraryState}.
 *
 * @type {string}
 */
export const CMD_CLOSE_LIBRARY = 'closeLibrary';

/**
 * Reveals one library's `.rbxmlib` archive in the platform file manager (Finder on macOS).
 * Payload: { libraryId }. Fails with a conflict for a bundled library — its path is a per-run
 * temp extraction with no stable location to reveal. Responds with the full refreshed
 * {@link ModelLibraryState}, though the reveal itself never changes it — the response is only
 * for calling-convention consistency with the other model-library commands.
 *
 * @type {string}
 */
export const CMD_REVEAL_LIBRARY = 'revealLibrary';

/**
 * Opens a native file chooser restricted to `.rbxmlib` files and, on a selection, opens it as a
 * user model library — the "Open existing library" branch of the "Add library" sidebar footer
 * action (see {@link CMD_CREATE_LIBRARY} for its sibling "Create new library" branch). Rejects
 * with message 'cancelled' when the dialog is dismissed, matching {@link CMD_OPEN_FILE}. Responds
 * with the full refreshed {@link ModelLibraryState} plus a `libraryId` field naming the opened
 * library, so the UI can select it in the sidebar — both the in-mode "Add library" chooser and
 * the File menu's "Open library…" item (which navigates to Library mode only after this call
 * succeeds, not before) rely on that field.
 *
 * @type {string}
 */
export const CMD_OPEN_LIBRARY = 'openLibrary';

/**
 * Opens a native SAVE-mode file chooser and, on a name, creates a new empty user library there —
 * the "Create new library" branch of the "Add library" sidebar footer action (see
 * {@link CMD_OPEN_LIBRARY} for its sibling "Open existing library" branch). The typed name is
 * stamped as the library's display name; `.rbxmlib` is appended if not typed. No payload. Rejects
 * with status 400 if the resolved path already exists (an existing archive is never overwritten —
 * use {@link CMD_OPEN_LIBRARY} instead) or with message 'cancelled' when the dialog is dismissed.
 * Responds with the full refreshed {@link ModelLibraryState} plus a `libraryId` field naming the
 * created library, same convention (and same reason) as {@link CMD_OPEN_LIBRARY}'s own `libraryId`.
 *
 * @type {string}
 */
export const CMD_CREATE_LIBRARY = 'createLibrary';

/**
 * Opens a native file chooser restricted to `.stl`/`.obj` files and, on a selection, imports it
 * into the library named by the required `libraryId` payload field. The caller resolves which
 * library to target before sending this: directly if exactly one writable library is open, or via
 * a picker otherwise. Rejects with message 'cancelled' when the dialog is dismissed, matching
 * {@link CMD_OPEN_LIBRARY}. Responds with the full refreshed {@link ModelLibraryState}, same
 * convention as the other model-library writes.
 *
 * @type {string}
 */
export const CMD_ADD_MODEL = 'addModel';

/**
 * Returns the user's per-library enable/disable preference for each of rbxslicer-model's
 * always-present bundled libraries, as a flat array of {@link LibraryPreference}. `enabled` is the
 * persisted preference; `open` is whether that library is actually loaded this session — the two
 * can disagree, since turning a library back on only takes effect on the next relaunch (see
 * {@link CMD_SET_LIBRARY_PREFERENCE}). Backs the Settings > Libraries page.
 *
 * @type {string}
 */
export const CMD_GET_LIBRARY_PREFERENCES = 'getLibraryPreferences';

/**
 * Sets one bundled library's enable/disable preference. Payload: { id, enabled }. Disabling a
 * currently-open library ejects it immediately; enabling only persists the preference — it does
 * not reopen the library in this session. Responds with the full refreshed
 * {@link LibraryPreference}[], same shape as {@link CMD_GET_LIBRARY_PREFERENCES}.
 *
 * @type {string}
 */
export const CMD_SET_LIBRARY_PREFERENCE = 'setLibraryPreference';

/**
 * Opens a URL in the platform's default web browser — never inside the embedded JCEF browser,
 * which has no general external-navigation support. Payload: { url }. Backs the Settings >
 * Information page's third-party library website/license/repository links. Java rejects anything
 * other than an `https://` URL.
 *
 * @type {string}
 */
export const CMD_OPEN_EXTERNAL_URL = 'openExternalUrl';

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
 * @property {'mac'|'windows'|'linux'} platform — which native menu strategy is in play: 'mac'
 *   means the screen menu bar already carries File/Help (menu-bar.js renders nothing);
 *   'windows'/'linux' means app-root renders menu-bar.js itself, below the title bar strip
 *   (see MenuBarFactory.java, jcef-lit-architecture.md Rule M-1)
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

/**
 * One material (filament) definition, as flattened by AppBridge#materialSummaryJson.
 * The full effective library (bundled defaults + user overrides/additions) comes back as a
 * flat array in one {@link CMD_GET_MATERIALS} call — search and faceting over it are done
 * entirely in the UI (Rule B-5), not re-requested from Java per keystroke/filter.
 *
 * @typedef {Object} MaterialSummary
 * @property {string}  id                           — e.g. "RBX-PLA-NT001", or a "U..." user id
 * @property {string}  name                          — e.g. "Robox® Natural Clear"
 * @property {string}  materialCode                  — wire code, e.g. "PTG"
 * @property {string}  materialName                  — friendly name, e.g. "PETG"
 * @property {number}  densityGcm3
 * @property {string}  brand
 * @property {string}  category
 * @property {number}  diameterMm
 * @property {number}  filamentMultiplier
 * @property {number}  feedRateMultiplier
 * @property {number}  ambientTemperatureC
 * @property {number}  firstLayerBedTemperatureC
 * @property {number}  bedTemperatureC
 * @property {number}  firstLayerNozzleTemperatureC
 * @property {number}  nozzleTemperatureC
 * @property {string}  displayColourHex             — bare "RRGGBB", no leading '#'
 * @property {number}  costGbpPerKg
 * @property {number}  defaultLengthM
 * @property {boolean} filled
 * @property {'DEFAULT'|'OVERRIDDEN'|'USER'} origin
 * @property {boolean} mutable — whether a user file already backs this entry; does NOT mean a
 *   DEFAULT entry can't be edited — editing one is exactly how an override gets created, so the
 *   detail dialog's Edit/Override affordance deliberately does not gate on this flag
 * @property {boolean} deletable
 * @property {boolean} resettable
 * @property {MaterialFields} [original] — the bundled default this entry shadows, present only
 *   when origin is 'OVERRIDDEN'; lets the detail dialog flag which fields were changed
 * @property {boolean} favourite — per-user preference, persisted outside the .rbxmaterial file;
 *   survives a DEFAULT → OVERRIDDEN → DEFAULT round trip unchanged, since a material id is global
 */

/**
 * The value fields shared by {@link MaterialSummary} and its {@link MaterialSummary#original}
 * (everything except id/origin/mutable/deletable/resettable, which only apply to the effective
 * entry itself, not the shadowed default).
 *
 * @typedef {Object} MaterialFields
 * @property {string}  name
 * @property {string}  materialCode
 * @property {string}  materialName
 * @property {number}  densityGcm3
 * @property {string}  brand
 * @property {string}  category
 * @property {number}  diameterMm
 * @property {number}  filamentMultiplier
 * @property {number}  feedRateMultiplier
 * @property {number}  ambientTemperatureC
 * @property {number}  firstLayerBedTemperatureC
 * @property {number}  bedTemperatureC
 * @property {number}  firstLayerNozzleTemperatureC
 * @property {number}  nozzleTemperatureC
 * @property {string}  displayColourHex
 * @property {number}  costGbpPerKg
 * @property {number}  defaultLengthM
 * @property {boolean} filled
 */

/**
 * The 13 fields a user can actually edit in the detail dialog — a subset of
 * {@link MaterialFields}. Deliberately excludes materialCode/materialName/densityGcm3 (derived
 * from the material type, which is a reel-EEPROM ordinal wire contract never exposed to the UI)
 * and costGbpPerKg (not shown in the dialog at all); Java preserves both from the existing
 * entry when merging a patch. All 13 keys are optional — an absent key keeps the material's
 * current value (see AppBridge#handleSaveMaterial / MaterialJson#applyPatch).
 *
 * @typedef {Object} MaterialPatch
 * @property {string}  [name]
 * @property {string}  [brand]
 * @property {string}  [category]
 * @property {number}  [diameterMm]
 * @property {number}  [filamentMultiplier]
 * @property {number}  [feedRateMultiplier]
 * @property {number}  [ambientTemperatureC]
 * @property {number}  [firstLayerBedTemperatureC]
 * @property {number}  [bedTemperatureC]
 * @property {number}  [firstLayerNozzleTemperatureC]
 * @property {number}  [nozzleTemperatureC]
 * @property {string}  [displayColourHex] — bare "RRGGBB", no leading '#'
 * @property {number}  [defaultLengthM]
 * @property {boolean} [filled]
 */

/**
 * One selectable material family for the "add material" dialog's type dropdown.
 *
 * @typedef {Object} MaterialTypeOption
 * @property {string} code — the wire code, e.g. "PLA" — sent back as {@link CMD_ADD_MATERIAL}'s materialCode
 * @property {string} name — friendly name, e.g. "PLA"
 */

/**
 * Response to {@link CMD_ADD_MATERIAL}.
 *
 * @typedef {Object} AddMaterialResponse
 * @property {string} id — the newly created material's id
 * @property {MaterialSummary[]} materials — the full refreshed effective library
 */

/**
 * Response to {@link CMD_GET_MODEL_LIBRARIES}, and every model-library write below.
 *
 * @typedef {Object} ModelLibraryState
 * @property {ModelLibrarySummary[]} libraries
 * @property {?string} activeLibraryId — the library {@link CMD_SAVE_MODEL}'s implicit "add"
 *   analogue would target; `null` if none is active
 * @property {ModelSummary[]} models — flattened across every open library
 */

/**
 * One open `.rbxmlib` library, as flattened by AppBridge#librarySummaryJson.
 *
 * @typedef {Object} ModelLibrarySummary
 * @property {string}  id
 * @property {string}  name — ModelLibrary#getDisplayName(): the manifest's name, or the archive
 *   file's base name if unset
 * @property {?string} description
 * @property {?string} colour — manifest accent hex, e.g. "#639922"; `null` if never set
 * @property {?string} path — absolute archive path; `null` for a `BUNDLED` library (its path is a
 *   per-run temp extraction, meaningless to show a user)
 * @property {'BUNDLED'|'USER'} origin
 * @property {boolean} writable
 * @property {number}  modelCount
 */

/**
 * One model in one library, as flattened by AppBridge#modelSummaryJson. `libraryId`/`libraryName`
 * are denormalised onto every row so a card can chip its owning library with no separate lookup.
 *
 * @typedef {Object} ModelSummary
 * @property {string}   libraryId
 * @property {string}   libraryName
 * @property {string}   id — unique within `libraryId` only, NOT globally — two different
 *   libraries may legitimately use the same id for unrelated models
 * @property {string}   displayName
 * @property {string}   originalFileName — the file name as originally imported, with extension
 * @property {?string}  description
 * @property {string[]} categories
 * @property {string}   format — lower-case file extension, no dot, e.g. "stl"
 * @property {number}   fileSizeBytes
 * @property {string}   dateAdded — ISO-8601 instant string, passed through verbatim
 * @property {'BUNDLED'|'USER'} origin
 * @property {boolean}  mutable — whether this entry's catalog metadata can be edited (USER origin
 *   in a writable library); the always-read-only bundled library is never mutable
 * @property {boolean}  favourite — per-user preference, persisted outside any `.rbxmlib` archive
 */

/**
 * One always-present bundled model library's enable/disable state, as flattened by
 * AppBridge#libraryPreferencesJson. Backs the Settings > Libraries page.
 *
 * @typedef {Object} LibraryPreference
 * @property {string}  id
 * @property {string}  displayName
 * @property {boolean} enabled — the user's persisted preference
 * @property {boolean} open — whether this library is actually loaded this session; can be false
 *   even when `enabled` is true, right after re-enabling one (takes effect on next relaunch)
 */

/**
 * The two fields a user can edit in the model detail dialog. Categories are deliberately absent —
 * they're read-only even in edit mode, matching the design source — so Java always preserves the
 * existing entry's categories on a {@link CMD_SAVE_MODEL} write.
 *
 * @typedef {Object} ModelPatch
 * @property {string} [displayName]
 * @property {string} [description]
 */

/**
 * The three fields a user can edit in the library info dialog's edit mode.
 *
 * @typedef {Object} LibraryPatch
 * @property {string} [name]
 * @property {string} [description]
 * @property {?string} [colour] — "#RRGGBB", or `null` to clear
 */
