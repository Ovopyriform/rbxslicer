package org.rbxslicer.browser;

/**
 * Single source of truth for the Java–JavaScript bridge contract.
 *
 * <p>This class is paired with {@code ui/src/bridge/bridge-contract.js}.
 * Both sides define the same {@code VERSION} and the same command name
 * constants. They must be reviewed and updated together (Rule B-7).
 *
 * <p>A contract test should fail if {@code VERSION} diverges between the
 * two sides without both being updated (Rule TE-4 — TODO: implement once
 * the contract is stable).
 *
 * <p>Command payload shapes are documented here as inner records. The
 * matching JSDoc typedefs live in {@code bridge-contract.js}.
 */
public final class BridgeContract
{
	/**
	 * Bridge protocol version. Increment whenever command names or payload
	 * shapes change in a backwards-incompatible way (Rule B-7).
	 */
	public static final int VERSION = 2;

	// -------------------------------------------------------------------------
	// Command names — keep in sync with bridge-contract.js
	// -------------------------------------------------------------------------

	/** Startup handshake: UI sends its version, Java responds with its own. */
	public static final String CMD_HANDSHAKE = "handshake";

	/** Returns the current application state snapshot. */
	public static final String CMD_GET_APP_STATE = "getAppState";

	/** Opens the native file chooser and returns the chosen path. */
	public static final String CMD_OPEN_FILE = "openFile";

	/** Enables/disables menu items from JS state changes (Rule M-3). */
	public static final String CMD_SET_MENU_STATE = "setMenuState";

	/**
	 * Returns the custom title bar metrics ({@code supported}, {@code height},
	 * {@code leftInset}, {@code rightInset}) so the UI can pad its own header around the
	 * native macOS traffic lights instead of painting under them (see {@code MainWindow}).
	 */
	public static final String CMD_GET_TITLE_BAR = "getTitleBar";

	// -------------------------------------------------------------------------
	// Push events (Java → JS) — Java calls executeJavaScript with these names
	// -------------------------------------------------------------------------

	/** JS receiver for menu actions (Rule M-1). */
	public static final String PUSH_MENU_ACTION = "window.__appBridge.onMenuAction";

	/** JS receiver for state updates from background work (Rule B-6). */
	public static final String PUSH_STATE_UPDATE = "window.__appBridge.onStateUpdate";

	/** JS receiver for title bar metric changes, e.g. on fullscreen/maximize transitions. */
	public static final String PUSH_TITLE_BAR_CHANGED = "window.__appBridge.onTitleBarChanged";

	private BridgeContract() {}
}
