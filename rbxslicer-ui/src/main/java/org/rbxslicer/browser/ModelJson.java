package org.rbxslicer.browser;

import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.model.ModelEntry;
import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.ModelLibraryRegistryStore;
import org.rbxslicer.model.ModelOrigin;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.printer.ColourHex;

/**
 * The outbound JSON shape for the model library (the whole {@code ModelLibraryState} — every
 * open library plus every model across all of them, flattened), and the guards a metadata save
 * must pass before it reaches {@link ModelLibrary#updateMetadata}.
 *
 * <p>Unlike {@code rbxslicer-material}, this module has no standalone codec class of its own —
 * models are never serialized as JSON outside a {@code .rbxmlib} archive (see
 * {@code rbxslicer-model}'s {@code RbxModel} class Javadoc) — so this marshalling is written from
 * scratch here rather than delegated.
 *
 * <p>Model identity is a {@code (libraryId, modelId)} pair, not a single id — a model id is only
 * unique within its own library ({@code ModelLibraryManager#findById(String, String)}). Every
 * outbound row is stamped with both, plus a denormalised {@code libraryName} so the UI's card
 * chip needs no separate lookup.
 */
final class ModelJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** `^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$` — same shape as {@link MaterialJson}'s id guard. Applied
	 *  only to {@code modelId}, which is used to build a ZIP entry path
	 *  ({@code models/<id>/...}) inside the archive — see {@link #requireSafeModelId}. */
	private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

	private ModelJson() {}

	/**
	 * The full state a Library-mode screen needs in one call: every open library's summary, the
	 * active library id (or {@code null}), and every model across all of them (Rule B-5 — Java
	 * marshals the raw set, the UI does its own search/facet/sort over it).
	 */
	static ObjectNode modelLibraryStateJson(ModelLibraryManager manager)
	{
		ArrayNode libraries = MAPPER.createArrayNode();
		ArrayNode models = MAPPER.createArrayNode();

		for (ModelLibrary library : manager.getLibraries())
		{
			libraries.add(librarySummaryJson(library));
			for (ModelEntry entry : library.getEntries())
			{
				boolean favourite = manager.isFavourite(library.getId(), entry.getModel().getId());
				models.add(modelSummaryJson(library, entry, favourite));
			}
		}

		String activeLibraryId = manager.getActiveLibrary().map(ModelLibrary::getId).orElse(null);

		ObjectNode state = MAPPER.createObjectNode();
		state.set("libraries", libraries);
		state.put("activeLibraryId", activeLibraryId);
		state.set("models", models);
		return state;
	}

	/**
	 * The Settings &gt; Libraries page's data: one row per always-present bundled library
	 * ({@link ModelLibrary#bundledLibraryInfo()}, main library first), each stamped with the user's
	 * persisted enable/disable preference ({@code store}) and whether it's actually loaded in this
	 * running session ({@code manager}) — see {@link org.rbxslicer.browser.BridgeContract#CMD_GET_LIBRARY_PREFERENCES}
	 * for why those two can disagree.
	 */
	static ArrayNode libraryPreferencesJson(ModelLibraryManager manager, ModelLibraryRegistryStore store)
	{
		ArrayNode rows = MAPPER.createArrayNode();
		for (ModelLibrary.BundledLibraryInfo info : ModelLibrary.bundledLibraryInfo())
		{
			rows.add(MAPPER.createObjectNode()
				.put("id", info.id())
				.put("displayName", info.displayName())
				.put("enabled", store.isBundledLibraryEnabled(info.id()))
				.put("open", manager.findLibrary(info.id()).isPresent()));
		}
		return rows;
	}

	/** One {@link ModelLibrary} flattened to the shape the sidebar's "By library" facet consumes. */
	static ObjectNode librarySummaryJson(ModelLibrary library)
	{
		String path = library.getOrigin() == ModelOrigin.BUNDLED ? null : library.getPath().toString();
		return MAPPER.createObjectNode()
			.put("id", library.getId())
			.put("name", library.getDisplayName())
			.put("description", library.getDescription())
			.put("colour", bareColourOrNull(library.getColour()))
			.put("path", path)
			.put("origin", library.getOrigin().name())
			.put("writable", library.isWritable())
			.put("modelCount", library.getModels().size());
	}

	/**
	 * One {@link ModelEntry} flattened to the JSON shape the UI's model grid/list/detail dialog
	 * consumes, qualified with the owning {@code library}'s id/name (Rule B-5 — a model id alone
	 * is not enough to look it back up).
	 */
	static ObjectNode modelSummaryJson(ModelLibrary library, ModelEntry entry, boolean favourite)
	{
		RbxModel model = entry.getModel();
		ObjectNode json = MAPPER.createObjectNode()
			.put("libraryId", library.getId())
			.put("libraryName", library.getDisplayName())
			.put("id", model.getId())
			.put("displayName", model.getDisplayName())
			.put("originalFileName", model.getOriginalFileName())
			.put("description", model.getDescription())
			.put("format", model.getFormat())
			.put("fileSizeBytes", model.getFileSizeBytes())
			.put("dateAdded", model.getDateAdded())
			.put("origin", entry.getOrigin().name())
			.put("mutable", entry.isMutable())
			.put("favourite", favourite)
			.put("hasThumbnail", model.getThumbnailPath() != null)
			.put("thumbnailVersion", model.getThumbnailUpdatedAt());
		json.set("categories", MAPPER.valueToTree(model.getCategories()));
		return json;
	}

	/**
	 * Merges {@code patch}'s editable fields ({@code displayName}/{@code description}) onto
	 * {@code base}, preserving id, file name, format, size, date, categories, thumbnail and
	 * companion file verbatim — none of those ever cross the wire inbound. A key absent from
	 * {@code patch} keeps {@code base}'s current value.
	 */
	static RbxModel applyPatch(RbxModel base, JsonNode patch)
	{
		return base.copy(
			patch.path("displayName").asText(base.getDisplayName()),
			patch.path("description").asText(base.getDescription()),
			base.getCategories());
	}

	/**
	 * Validates a merged model's catalog metadata before it is written to disk. Every message
	 * here is shown to the user verbatim (the bridge discards failure codes).
	 *
	 * @throws IllegalArgumentException with a user-presentable message if a value is invalid
	 */
	static void validate(RbxModel model)
	{
		if (model.getDisplayName() == null || model.getDisplayName().isBlank())
			throw new IllegalArgumentException("Name must not be empty");
	}

	/** `^[0-9A-Fa-f]{6}$` — the manifest's {@code colour} shape as written: bare RRGGBB (see {@code RBXMLIB_FORMAT.md}). */
	private static final Pattern COLOUR = Pattern.compile("^[0-9A-Fa-f]{6}$");

	/**
	 * A library colour as the bridge carries it: bare uppercase {@code RRGGBB}, or {@code null} if
	 * never set. Tolerates a legacy {@code "#RRGGBB"} manifest value (the bundled archives are
	 * stamped that way) so the web layer never sees a {@code #}.
	 */
	private static String bareColourOrNull(String stored)
	{
		if (stored == null)
			return null;
		String bare = ColourHex.normalise(stored);
		return bare.isEmpty() ? null : bare;
	}

	/** Bare form of {@code raw} if it is a recognisable hex colour, else {@code raw} unchanged so validation can reject it. */
	private static String canonicalColour(String raw)
	{
		if (raw == null)
			return null;
		String bare = ColourHex.normalise(raw);
		return bare.isEmpty() ? raw : bare;
	}

	/** The three values to call {@link ModelLibrary#updateLibraryMetadata(String, String, String)} with. */
	record LibraryEdit(String name, String description, String colour) {}

	/**
	 * Merges {@code patch}'s editable fields ({@code name}/{@code description}/{@code colour}) onto
	 * {@code library}'s current values. A key absent from {@code patch} keeps the library's current
	 * value; a present {@code colour} key with a JSON null clears it.
	 */
	static LibraryEdit applyLibraryPatch(ModelLibrary library, JsonNode patch)
	{
		String name = patch.path("name").asText(library.getDisplayName());
		String description = patch.path("description").asText(library.getDescription());
		String colour = patch.has("colour")
			? (patch.get("colour").isNull() ? null : canonicalColour(patch.get("colour").asText()))
			: canonicalColour(library.getColour());
		return new LibraryEdit(name, description, colour);
	}

	/**
	 * Validates a merged library's name/colour before it is written to disk. Every message here is
	 * shown to the user verbatim (the bridge discards failure codes).
	 *
	 * @throws IllegalArgumentException with a user-presentable message if a value is invalid
	 */
	static void validateLibrary(String name, String colour)
	{
		if (name == null || name.isBlank())
			throw new IllegalArgumentException("Name must not be empty");
		if (colour != null && !COLOUR.matcher(colour).matches())
			throw new IllegalArgumentException("Colour must be a 6-digit hex value, e.g. 639922");
	}

	/**
	 * Rejects a model id that isn't a plausible shape, before it is ever used to build a ZIP
	 * entry path inside the archive ({@code models/<id>/...}). Defence in depth — the load-bearing
	 * guard is that a save/favourite only ever acts on an id already present in the resolved
	 * library's own {@code findById}, which a traversal string can never be.
	 *
	 * <p>Deliberately not applied to {@code libraryId}: a read-only v1 archive's library id can
	 * fall back to its absolute, normalized <em>path</em> string (see {@code ModelLibrary}'s class
	 * Javadoc), which this shape would reject. {@code libraryId} is instead validated by exact
	 * match against {@link ModelLibraryManager#findLibrary}, from which no path is ever built.
	 *
	 * @throws IllegalArgumentException if {@code modelId} doesn't match the expected shape
	 */
	static void requireSafeModelId(String modelId)
	{
		if (modelId == null || !SAFE_ID.matcher(modelId).matches())
			throw new IllegalArgumentException("Invalid model id");
	}

	/** `data:image/png;base64,<payload>` — the shape a canvas's {@code toDataURL('image/png')}
	 *  produces client-side; {@link #decodePngDataUrl} accepts exactly this and nothing else. */
	private static final Pattern PNG_DATA_URL = Pattern.compile("^data:image/png;base64,(.+)$", Pattern.DOTALL);

	/**
	 * Decodes a {@code data:image/png;base64,...} string — the snapshot payload
	 * {@link BridgeContract#CMD_SAVE_MODEL_THUMBNAIL} carries — into raw PNG bytes ready for
	 * {@link org.rbxslicer.model.ModelLibrary#saveThumbnail}.
	 *
	 * @throws IllegalArgumentException with a user-presentable message if {@code imageDataUrl}
	 *                                  isn't shaped like a base64 PNG data URL
	 */
	static byte[] decodePngDataUrl(String imageDataUrl)
	{
		if (imageDataUrl == null)
			throw new IllegalArgumentException("Missing snapshot image data");

		Matcher matcher = PNG_DATA_URL.matcher(imageDataUrl);
		if (!matcher.matches())
			throw new IllegalArgumentException("Snapshot image must be a PNG data URL");

		try
		{
			return Base64.getDecoder().decode(matcher.group(1));
		}
		catch (IllegalArgumentException e)
		{
			throw new IllegalArgumentException("Snapshot image is not valid base64");
		}
	}
}
