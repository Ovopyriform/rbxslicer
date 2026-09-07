package org.rbxslicer.browser;

import java.awt.FileDialog;
import java.awt.Frame;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jetbrains.WindowDecorations.CustomTitleBar;

import org.rbxslicer.material.MaterialEntry;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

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
 *
 * <p>Material reads and writes all run on a single dedicated {@code material-io} thread rather
 * than the JCEF callback thread or the EDT: {@link MaterialLibraryManager}'s own contract calls
 * for a single writer, and routing {@code getMaterials} through the same thread as the writes
 * gives total ordering — a read issued after a write is guaranteed to observe it, which is what
 * makes a write's own refreshed-array response trustworthy (Rule T-2 / T-3).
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

	private final MaterialLibraryManager materialLibraryManager;

	/** Serialises all material reads and writes onto one thread (see class Javadoc). Daemon, so a
	 *  missed {@link #dispose()} can never wedge JVM exit. */
	private final ExecutorService materialIo =
		Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, "material-io");
			t.setDaemon(true);
			return t;
		});

	/** Set once {@link org.rbxslicer.shell.MainWindow} builds the menu bar (Rule M-3). */
	private volatile Map<String, JMenuItem> menuItems = Map.of();

	public AppBridge(Frame ownerFrame, BrowserPanel browserPanel, CustomTitleBar titleBar,
		MaterialLibraryManager materialLibraryManager)
	{
		this.ownerFrame = ownerFrame;
		this.browserPanel = browserPanel;
		this.titleBar = titleBar;
		this.materialLibraryManager = materialLibraryManager;
	}

	/** Shuts down the material-io thread. Call on shell close (Rule J-5), alongside the browser
	 *  panel and CEF app disposal in {@code MainWindow.onClose()}. */
	public void dispose()
	{
		materialIo.shutdown();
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
				case BridgeContract.CMD_GET_MATERIALS -> handleGetMaterials(msg, callback);
				case BridgeContract.CMD_SAVE_MATERIAL -> handleSaveMaterial(msg, callback);
				case BridgeContract.CMD_DELETE_MATERIAL -> handleDeleteMaterial(msg, callback);
				case BridgeContract.CMD_GET_MATERIAL_TYPES -> handleGetMaterialTypes(msg, callback);
				case BridgeContract.CMD_ADD_MATERIAL -> handleAddMaterial(msg, callback);
				case BridgeContract.CMD_SET_FAVOURITE -> handleSetFavourite(msg, callback);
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

	/**
	 * Returns the full effective material library as a flat JSON array (Rule B-5: Java marshals
	 * the data; the UI does its own search/faceting over the returned set). Runs on the
	 * material-io thread, same as the writes below (see class Javadoc).
	 */
	public void handleGetMaterials(JsonNode msg, CefQueryCallback callback)
	{
		materialIo.submit(() -> {
			try
			{
				callback.success(materialsArrayJson());
			}
			catch (Exception e)
			{
				LOGGER.error("getMaterials failed", e);
				callback.failure(500, String.valueOf(e.getMessage()));
			}
		});
	}

	/**
	 * Persists an edit to one material. See {@link BridgeContract#CMD_SAVE_MATERIAL}. The id is
	 * only ever used as a lookup key into the effective library (Rule S-3 applied to command
	 * arguments) — it is never used to build a filesystem path itself, and
	 * {@link MaterialJson#requireSafeId} rejects an implausible shape as a second layer.
	 */
	public void handleSaveMaterial(JsonNode msg, CefQueryCallback callback)
	{
		String id = msg.path("id").asText(null);
		JsonNode patch = msg.path("patch");
		materialIo.submit(() -> {
			try
			{
				MaterialJson.requireSafeId(id);
				MaterialEntry existing = materialLibraryManager.findEntryById(id)
					.orElseThrow(() -> new NoSuchElementException("Unknown material: " + id));
				RbxMaterial merged = MaterialJson.applyPatch(existing.getMaterial(), patch);
				MaterialJson.validate(merged);
				materialLibraryManager.saveUserMaterial(merged);
				callback.success(materialsArrayJson());
			}
			catch (NoSuchElementException e)
			{
				callback.failure(404, e.getMessage());
			}
			catch (IllegalArgumentException e)
			{
				callback.failure(400, e.getMessage());
			}
			catch (IllegalStateException e)
			{
				callback.failure(409, e.getMessage());
			}
			catch (Exception e)
			{
				LOGGER.error("saveMaterial failed for id '{}'", id, e);
				callback.failure(500, String.valueOf(e.getMessage()));
			}
		});
	}

	/**
	 * Deletes the user file behind one material — a reset for an {@code OVERRIDDEN} entry, a
	 * removal for a {@code USER} one. See {@link BridgeContract#CMD_DELETE_MATERIAL}.
	 */
	public void handleDeleteMaterial(JsonNode msg, CefQueryCallback callback)
	{
		String id = msg.path("id").asText(null);
		materialIo.submit(() -> {
			try
			{
				MaterialJson.requireSafeId(id);
				if (materialLibraryManager.findEntryById(id).isEmpty())
					throw new NoSuchElementException("Unknown material: " + id);
				materialLibraryManager.deleteUserMaterial(id);
				callback.success(materialsArrayJson());
			}
			catch (NoSuchElementException e)
			{
				callback.failure(404, e.getMessage());
			}
			catch (IllegalArgumentException e)
			{
				callback.failure(400, e.getMessage());
			}
			catch (IllegalStateException e)
			{
				callback.failure(409, e.getMessage());
			}
			catch (Exception e)
			{
				LOGGER.error("deleteMaterial failed for id '{}'", id, e);
				callback.failure(500, String.valueOf(e.getMessage()));
			}
		});
	}

	/**
	 * Returns every {@link MaterialType} the library recognises, as {@code {code, name}} pairs —
	 * see {@link BridgeContract#CMD_GET_MATERIAL_TYPES}. Pure/static, so unlike the material reads
	 * and writes above this needs neither the material-io thread nor Swing's EDT.
	 */
	public void handleGetMaterialTypes(JsonNode msg, CefQueryCallback callback)
	{
		ArrayNode types = MAPPER.createArrayNode();
		for (MaterialType type : MaterialType.values())
			types.add(MaterialJson.materialTypeJson(type));
		callback.success(types.toString());
	}

	/**
	 * Creates a new user-only material. See {@link BridgeContract#CMD_ADD_MATERIAL}. The id is
	 * minted by {@link MaterialLibraryManager#newMaterial}, not the request; the patch is merged
	 * onto that blank draft by the same {@link MaterialJson#applyPatch}/{@link MaterialJson#validate}
	 * pair a save uses, so a create and an edit are checked identically before either ever reaches
	 * disk.
	 */
	public void handleAddMaterial(JsonNode msg, CefQueryCallback callback)
	{
		String materialCode = msg.path("materialCode").asText(null);
		JsonNode patch = msg.path("patch");
		materialIo.submit(() -> {
			try
			{
				MaterialType type = MaterialJson.requireMaterialCode(materialCode);
				RbxMaterial candidate =
					MaterialJson.applyPatch(materialLibraryManager.newMaterial(type), patch);
				MaterialJson.validate(candidate);
				materialLibraryManager.saveUserMaterial(candidate);

				ObjectNode response = MAPPER.createObjectNode();
				response.put("id", candidate.getId());
				response.set("materials", materialsArray());
				callback.success(response.toString());
			}
			catch (IllegalArgumentException e)
			{
				callback.failure(400, e.getMessage());
			}
			catch (IllegalStateException e)
			{
				callback.failure(409, e.getMessage());
			}
			catch (Exception e)
			{
				LOGGER.error("addMaterial failed for type '{}'", materialCode, e);
				callback.failure(500, String.valueOf(e.getMessage()));
			}
		});
	}

	/**
	 * Favourites or unfavourites one material — a per-user preference persisted outside the
	 * {@code .rbxmaterial} file, never material file content (Rule P-2). See
	 * {@link BridgeContract#CMD_SET_FAVOURITE}. Runs on the material-io thread alongside the other
	 * material writes/reads so a subsequent {@code getMaterials} observes it (see class Javadoc).
	 * {@link MaterialLibraryManager#setFavourite}'s {@code boolean} result (whether the state
	 * actually changed) is deliberately ignored — re-favouriting an already-favourited id is a
	 * successful no-op, not a conflict, and this handler always responds with the refreshed array.
	 */
	public void handleSetFavourite(JsonNode msg, CefQueryCallback callback)
	{
		String id = msg.path("id").asText(null);
		boolean favourite = msg.path("favourite").asBoolean(false);
		materialIo.submit(() -> {
			try
			{
				MaterialJson.requireSafeId(id);
				if (materialLibraryManager.findEntryById(id).isEmpty())
					throw new NoSuchElementException("Unknown material: " + id);
				materialLibraryManager.setFavourite(id, favourite);
				callback.success(materialsArrayJson());
			}
			catch (NoSuchElementException e)
			{
				callback.failure(404, e.getMessage());
			}
			catch (IllegalArgumentException e)
			{
				callback.failure(400, e.getMessage());
			}
			catch (IllegalStateException e)
			{
				callback.failure(409, e.getMessage());
			}
			catch (Exception e)
			{
				LOGGER.error("setFavourite failed for id '{}'", id, e);
				callback.failure(500, String.valueOf(e.getMessage()));
			}
		});
	}

	/** The full effective library, marshalled the same way for a plain read and after a write. */
	private String materialsArrayJson()
	{
		return materialsArray().toString();
	}

	/** {@link #materialsArrayJson()}, unserialized — lets {@link #handleAddMaterial} embed it as
	 *  one field of a larger response object instead of the whole response body. */
	private ArrayNode materialsArray()
	{
		ArrayNode materials = MAPPER.createArrayNode();
		for (MaterialEntry entry : materialLibraryManager.getEntries())
			materials.add(MaterialJson.materialSummaryJson(entry,
				materialLibraryManager.isFavourite(entry.getMaterial().getId())));
		return materials;
	}
}
