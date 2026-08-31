package org.rbxslicer.browser;

import java.awt.FileDialog;
import java.awt.Frame;
import java.util.Map;

import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefMessageRouterHandlerAdapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jetbrains.WindowDecorations.CustomTitleBar;

/**
 * Handles all JavaScript-to-Java bridge calls dispatched by the
 * {@code CefMessageRouter} (Rule B-3).
 *
 * <p>Every message is JSON with a {@code command} field. Unknown commands
 * are rejected — there is no default pass-through (Rule S-3).
 *
 * <p>Handlers that touch AWT/Swing components always wrap in
 * {@link SwingUtilities#invokeLater} because {@code onQuery} arrives on a JCEF
 * callback thread, not the EDT (Rule B-4 / Rule T-2).
 *
 * <p>Each handler takes a parsed {@link JsonNode} and a {@link CefQueryCallback},
 * making them directly testable without a live browser (Rule TE-2).
 */
public class AppBridge extends CefMessageRouterHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final Frame ownerFrame;
	@SuppressWarnings("unused")
	private final BrowserPanel browserPanel;

	/** {@code null} off JBR — {@link org.rbxslicer.shell.MainWindow} keeps the system title bar there. */
	private final CustomTitleBar titleBar;

	/** Set once {@link org.rbxslicer.shell.MainWindow} builds the menu bar (Rule M-3). */
	private volatile Map<String, JMenuItem> menuItems = Map.of();

	public AppBridge(Frame ownerFrame, BrowserPanel browserPanel, CustomTitleBar titleBar)
	{
		this.ownerFrame = ownerFrame;
		this.browserPanel = browserPanel;
		this.titleBar = titleBar;
	}

	/** Wires the built menu items so {@link #handleSetMenuState} can enable/disable them. */
	public void setMenuItems(Map<String, JMenuItem> menuItems)
	{
		this.menuItems = menuItems;
	}

	// -------------------------------------------------------------------------
	// CefMessageRouterHandlerAdapter
	// -------------------------------------------------------------------------

	@Override
	public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId,
		String request, boolean persistent, CefQueryCallback callback)
	{
		try
		{
			JsonNode msg = MAPPER.readTree(request);
			String command = msg.get("command").asText();
			LOGGER.debug("Bridge command: {}", command);

			switch (command)
			{
				case BridgeContract.CMD_HANDSHAKE -> handleHandshake(msg, callback);
				case BridgeContract.CMD_GET_APP_STATE -> handleGetAppState(msg, callback);
				case BridgeContract.CMD_OPEN_FILE -> handleOpenFile(msg, callback);
				case BridgeContract.CMD_SET_MENU_STATE -> handleSetMenuState(msg, callback);
				case BridgeContract.CMD_GET_TITLE_BAR -> handleGetTitleBar(msg, callback);
				default ->
				{
					LOGGER.warn("Unknown bridge command rejected: {}", command);
					callback.failure(404, "Unknown command: " + command);
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.error("Bridge error processing request: {}", request, e);
			callback.failure(500, e.getMessage());
		}

		return true; // we handled (or will handle) this query
	}

	// -------------------------------------------------------------------------
	// Handlers — each takes parsed JSON + callback; testable independently
	// -------------------------------------------------------------------------

	/**
	 * Handshake: UI sends its bridge version; Java responds with its own and
	 * whether they match. On mismatch the UI shows a fatal error (Rule B-7).
	 */
	public void handleHandshake(JsonNode msg, CefQueryCallback callback)
	{
		int uiVersion = msg.path("version").asInt(-1);
		boolean ok = uiVersion == BridgeContract.VERSION;

		if (!ok)
			LOGGER.warn("Bridge version mismatch: ui={} java={}", uiVersion, BridgeContract.VERSION);
		else
			LOGGER.info("Bridge handshake OK (version={})", BridgeContract.VERSION);

		ObjectNode response = MAPPER.createObjectNode()
			.put("ok", ok)
			.put("javaVersion", BridgeContract.VERSION);
		callback.success(response.toString());
	}

	/**
	 * Returns a minimal application state snapshot.
	 * Expand as the real domain model grows.
	 */
	public void handleGetAppState(JsonNode msg, CefQueryCallback callback)
	{
		ObjectNode state = MAPPER.createObjectNode()
			.put("status", "idle")
			.put("version", BridgeContract.VERSION);
		callback.success(state.toString());
	}

	/**
	 * Opens a native file dialog and returns the selected path (Rule B-4).
	 * Must run on the EDT to show the native dialog.
	 */
	public void handleOpenFile(JsonNode msg, CefQueryCallback callback)
	{
		SwingUtilities.invokeLater(() -> {
			FileDialog dialog = new FileDialog(ownerFrame, "Open file", FileDialog.LOAD);
			dialog.setVisible(true);
			String fileName = dialog.getFile();
			if (fileName != null)
			{
				java.io.File file = new java.io.File(dialog.getDirectory(), fileName);
				ObjectNode response = MAPPER.createObjectNode()
					.put("path", file.getAbsolutePath());
				callback.success(response.toString());
			}
			else
			{
				callback.failure(0, "cancelled");
			}
		});
	}

	/**
	 * Updates menu item enabled state from JS (Rule M-3).
	 * The {@code state} object maps command IDs to booleans.
	 */
	public void handleSetMenuState(JsonNode msg, CefQueryCallback callback)
	{
		JsonNode state = msg.path("state");
		LOGGER.debug("setMenuState: {}", state);
		SwingUtilities.invokeLater(() -> state.properties().forEach(entry -> {
			JMenuItem item = menuItems.get(entry.getKey());
			if (item != null)
				item.setEnabled(entry.getValue().asBoolean(true));
			else
				LOGGER.warn("setMenuState: unknown command id '{}'", entry.getKey());
		}));
		callback.success("{}");
	}

	/**
	 * Returns the current custom title bar metrics (Rule J-1's full-bleed layout — see
	 * {@code MainWindow}), or {@code supported=false} off JBR.
	 */
	public void handleGetTitleBar(JsonNode msg, CefQueryCallback callback)
	{
		callback.success(titleBarStateJson());
	}

	/** Shared with {@link BrowserPanel#pushTitleBarChanged()} so the query response and the push
	 *  event carry the same shape. */
	String titleBarStateJson()
	{
		ObjectNode state = MAPPER.createObjectNode().put("supported", titleBar != null);
		if (titleBar != null)
		{
			state.put("height", titleBar.getHeight())
				.put("leftInset", titleBar.getLeftInset())
				.put("rightInset", titleBar.getRightInset());
		}
		return state.toString();
	}
}
