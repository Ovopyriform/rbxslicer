package org.rbxslicer.model;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One open {@code .rbxmlib} archive — either the single bundled sample library or a user library
 * opened from a path of the user's choosing (see {@link ModelLibraryManager}, which owns the open
 * set of these).
 *
 * <p>{@link #getId()} is the library's own minted {@code libraryId}, read from (and, for a v1
 * archive, backfilled into) the manifest — see {@link RbxmlibArchive#ensureLibraryId}. It survives
 * a relaunch <em>and</em> the archive file being moved or renamed, unlike the archive's path. A
 * read-only archive can't be backfilled, so it falls back to its absolute, normalized path string
 * (with a warning) if its manifest has no {@code libraryId} yet — that fallback id does not survive
 * a move. The bundled library has no on-disk identity of its own (it is extracted to a fresh temp
 * file every run), so it uses the fixed constant {@link #BUNDLED_ID}.
 *
 * <p>{@link #isWritable()} is sampled once at open (and again on {@link #reload()}) — a
 * best-effort repair ({@link #ensureWritable}) runs first, but a library that still can't be made
 * writable opens successfully anyway, read-only, rather than failing outright. Every mutator here
 * guards on it and throws {@link IllegalStateException}, which is this class's single enforcement
 * point for both "this is the bundled library" and "this file turned out to be read-only".
 *
 * <p>Not thread-safe for concurrent writers — {@link #addModel}, {@link #removeModel},
 * {@link #updateMetadata} and {@link #reload()} are expected to be called from a single thread
 * (e.g. the JavaFX Application Thread).
 */
public final class ModelLibrary
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Fixed id for the main bundled sample library — it has no stable on-disk path of its own. */
	public static final String BUNDLED_ID = "bundled";

	/** Fixed ids for the curated bundled sample libraries alongside the main one — see {@link #BUNDLED_SPECS}. */
	public static final String SUNGLASSES_BUNDLED_ID = "bundled-sunglasses";
	public static final String PACKING_CLIPS_BUNDLED_ID = "bundled-packing-clips";
	public static final String MONEY_BOX_BUNDLED_ID = "bundled-money-box";
	public static final String COOKIE_CUTTER_BUNDLED_ID = "bundled-cookie-cutter";

	/** Main bundled library's accent colour — the {@code rbxslicer Design system}'s own bundled
	 *  library-list dot ({@code --success}, {@code tokens/colors.css}). Used by
	 *  {@code SeedArchiveBuilder} to stamp a regenerated archive; the curated archives' colours are
	 *  hand-stamped since they're hand-built (see {@code RBXMLIB_FORMAT.md}'s "The curated sample
	 *  sets"). */
	public static final String BUNDLED_COLOUR = "#639922";

	private static final String BUNDLED_RESOURCE = "/models/models.rbxmlib";
	private static final String BUNDLED_DISPLAY_NAME = "Sample Models";

	/** One entry per always-present, read-only bundled classpath archive. */
	private record BundledSpec(String resource, String id, String displayName) { }

	/**
	 * Every bundled archive opened by {@link #openAllBundled()}, main library first. The curated
	 * archives (sunglasses/packing clips/money box/cookie cutter) each hold one multi-part sample
	 * model that used to live in the main archive — see {@code RBXMLIB_FORMAT.md}'s "The curated
	 * sample sets".
	 */
	private static final List<BundledSpec> BUNDLED_SPECS = List.of(
			new BundledSpec(BUNDLED_RESOURCE, BUNDLED_ID, BUNDLED_DISPLAY_NAME),
			new BundledSpec("/models/sunglasses.rbxmlib", SUNGLASSES_BUNDLED_ID, "Sunglasses"),
			new BundledSpec("/models/packing-clips.rbxmlib", PACKING_CLIPS_BUNDLED_ID, "Packing Clips"),
			new BundledSpec("/models/money-box.rbxmlib", MONEY_BOX_BUNDLED_ID, "Money Box"),
			new BundledSpec("/models/cookie-cutter.rbxmlib", COOKIE_CUTTER_BUNDLED_ID, "Cookie Cutter"));

	/** One always-present bundled library's id and display name, independent of whether it's
	 *  currently enabled/open — see {@link #bundledLibraryInfo()}. */
	public record BundledLibraryInfo(String id, String displayName) { }

	/**
	 * Every bundled library's id and display name, main library first (same order as
	 * {@link #openAllBundled}), regardless of the caller's enabled/ejected preference for any of
	 * them. Lets a caller (e.g. a settings screen) list a currently-ejected bundled library so the
	 * user can turn it back on, which {@link #openAllBundled(Predicate)} alone can't offer since it
	 * only opens the ones a given predicate currently accepts.
	 */
	public static List<BundledLibraryInfo> bundledLibraryInfo()
	{
		return BUNDLED_SPECS.stream()
				.map(spec -> new BundledLibraryInfo(spec.id(), spec.displayName()))
				.toList();
	}

	/** File formats {@link #addModel} accepts, lower-case without the leading dot. */
	private static final Set<String> SUPPORTED_FORMATS = Set.of("stl", "obj", "step", "stp");

	private static final String MTL_EXTENSION = "mtl";

	private final String id;
	private final Path path;
	private final String displayName;
	private final ModelOrigin origin;
	private final boolean writable;

	private volatile List<RbxModel> models;
	private volatile Map<String, RbxModel> modelsById;
	private volatile String libraryName;
	private volatile String libraryDescription;
	private volatile String libraryColour;

	private ModelLibrary(String id, Path path, String displayName, ModelOrigin origin, boolean writable)
	{
		this.id = id;
		this.path = path;
		this.displayName = displayName;
		this.origin = origin;
		this.writable = writable;
		reload();
	}

	/**
	 * Open an existing user archive at {@code archiveFile}. A best-effort write-access repair
	 * runs first ({@link #ensureWritable}); if the file still isn't writable afterwards, the
	 * library opens anyway with {@link #isWritable()} {@code false}.
	 */
	static ModelLibrary openUser(Path archiveFile)
	{
		ensureWritable(archiveFile);
		boolean writable = Files.isWritable(archiveFile);
		String id = resolveLibraryId(archiveFile, writable);
		String displayName = baseNameOf(archiveFile.getFileName().toString());
		return new ModelLibrary(id, archiveFile, displayName, ModelOrigin.USER, writable);
	}

	/**
	 * Resolve this archive's {@code libraryId} — backfilling it into the manifest (bumping the
	 * archive to {@link RbxmlibArchive} {@code FORMAT_VERSION}) if {@code writable} and the
	 * manifest doesn't have one yet. A read-only archive, or one whose manifest can't be read at
	 * all, falls back to the path id used before {@code libraryId} existed, with a warning — that
	 * fallback does not survive the archive being moved.
	 */
	private static String resolveLibraryId(Path archiveFile, boolean writable)
	{
		String pathId = archiveFile.toAbsolutePath().normalize().toString();
		try
		{
			if (writable)
				return RbxmlibArchive.ensureLibraryId(archiveFile);

			String manifestId = RbxmlibArchive.readManifest(archiveFile).getLibraryId();
			if (manifestId != null && !manifestId.isBlank())
				return manifestId;

			LOGGER.warn("Read-only model library has no libraryId and can't be backfilled - falling back to its path as id: {}", archiveFile);
			return pathId;
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to resolve libraryId for model library archive - falling back to its path as id: {}", archiveFile, e);
			return pathId;
		}
	}

	/**
	 * Extract and open the main bundled sample archive (classpath resource
	 * {@link #BUNDLED_RESOURCE}), marked read-only on disk as defense-in-depth on top of this
	 * class's own read-only guards. See {@link #openAllBundled()} for the full bundled set.
	 */
	static ModelLibrary openBundled()
	{
		return openBundled(BUNDLED_SPECS.get(0));
	}

	/**
	 * Extract and open every always-present, read-only bundled archive — the main sample library
	 * plus the curated sunglasses/packing-clips/money-box/cookie-cutter libraries, main library
	 * first (see {@link #BUNDLED_SPECS}). Equivalent to {@link #openAllBundled(Predicate)} with a
	 * predicate that accepts everything.
	 */
	static List<ModelLibrary> openAllBundled()
	{
		return openAllBundled(id -> true);
	}

	/**
	 * Extract and open every always-present, read-only bundled archive whose id passes
	 * {@code enabled} — main library first, in {@link #BUNDLED_SPECS} order. Used by
	 * {@link ModelLibraryManager} to skip a bundled library the user has ejected (see
	 * {@link ModelLibraryRegistryStore#isBundledLibraryEnabled}) rather than extracting and opening
	 * an archive nobody wants.
	 */
	static List<ModelLibrary> openAllBundled(Predicate<String> enabled)
	{
		return BUNDLED_SPECS.stream()
				.filter(spec -> enabled.test(spec.id()))
				.map(ModelLibrary::openBundled)
				.toList();
	}

	private static ModelLibrary openBundled(BundledSpec spec)
	{
		Path temp = extractBundledArchive(spec.resource());
		return new ModelLibrary(spec.id(), temp, spec.displayName(), ModelOrigin.BUNDLED, false);
	}

	/**
	 * Test-only seam: build a {@code USER}-origin library with an explicit writability, bypassing
	 * {@link #openUser}'s best-effort write-access repair. Forcing a real archive file to stay
	 * genuinely unwritable to its own owner is unreliable across platforms/CI (the owner can
	 * usually {@code chmod} it back), so this is how the read-only-user-library guard behaviour is
	 * exercised instead.
	 */
	static ModelLibrary forTesting(Path archiveFile, boolean writable)
	{
		String id = resolveLibraryId(archiveFile, writable);
		String displayName = baseNameOf(archiveFile.getFileName().toString());
		return new ModelLibrary(id, archiveFile, displayName, ModelOrigin.USER, writable);
	}

	/**
	 * Open {@code archiveFile} using its path as id, bypassing the manifest's {@code libraryId}
	 * entirely. Used only by {@link ModelLibraryManager#reidentify} for a read-only library whose
	 * manifest {@code libraryId} collides with an already-open library's — it can't be backfilled
	 * with a fresh one (the archive isn't writable), so falling back to its path is the only
	 * remaining way to give it a distinct id.
	 */
	static ModelLibrary openUserWithPathId(Path archiveFile, boolean writable)
	{
		String id = archiveFile.toAbsolutePath().normalize().toString();
		String displayName = baseNameOf(archiveFile.getFileName().toString());
		return new ModelLibrary(id, archiveFile, displayName, ModelOrigin.USER, writable);
	}

	public String getId() { return id; }
	public Path getPath() { return path; }

	/** The manifest's library-level {@code name}, if set; otherwise the archive file's base name. */
	public String getDisplayName()
	{
		return libraryName != null && !libraryName.isBlank() ? libraryName : displayName;
	}

	/** The manifest's library-level description, or {@code null} if never set. */
	public String getDescription() { return libraryDescription; }

	/** The manifest's library-level accent colour (an RGB hex string, e.g. {@code "#639922"}), or {@code null} if never set. */
	public String getColour() { return libraryColour; }

	public ModelOrigin getOrigin() { return origin; }
	public boolean isWritable() { return writable; }

	/**
	 * Edit this library's own {@code name}/{@code description} metadata (as opposed to a model's —
	 * see {@link #updateMetadata}), leaving its {@code colour} untouched. Equivalent to
	 * {@link #updateLibraryMetadata(String, String, String)} passing this library's current
	 * {@link #getColour()}.
	 *
	 * @throws IllegalStateException if this library is read-only
	 */
	public void updateLibraryMetadata(String name, String description) throws IOException
	{
		updateLibraryMetadata(name, description, libraryColour);
	}

	/**
	 * Edit this library's own {@code name}/{@code description}/{@code colour} metadata (as opposed
	 * to a model's — see {@link #updateMetadata}).
	 *
	 * @throws IllegalStateException if this library is read-only
	 */
	public void updateLibraryMetadata(String name, String description, String colour) throws IOException
	{
		requireWritable();
		RbxmlibArchive.updateLibraryMetadata(path, name, description, colour);
		reload();
	}

	/** This library's models, sorted by display name. */
	public List<RbxModel> getModels()
	{
		return models;
	}

	/** This library's models paired with this library's origin and writability. */
	public List<ModelEntry> getEntries()
	{
		return models.stream().map(m -> new ModelEntry(m, origin, writable)).toList();
	}

	public Optional<RbxModel> findById(String modelId)
	{
		return Optional.ofNullable(modelsById.get(modelId));
	}

	/**
	 * Import {@code sourceFile} into this library: the file's bytes are stored verbatim
	 * (opaque — no mesh parsing), keyed by a freshly minted id, with its original file name
	 * preserved and {@code displayName} defaulted from it. Only {@code .stl}, {@code .obj},
	 * {@code .step} and {@code .stp} files are accepted. For an {@code .obj}, a sibling {@code .mtl} file with the same base name
	 * in the same directory, if present, is imported alongside it.
	 *
	 * @param sourceFile the {@code .stl}, {@code .obj}, {@code .step} or {@code .stp} file to import
	 * @param description the new model's description, or {@code null}
	 * @param categories the new model's categories, or {@code null} for none
	 * @return the newly imported model's catalog metadata
	 * @throws IllegalStateException if this library is read-only
	 * @throws IllegalArgumentException if {@code sourceFile} is not an existing regular file, or
	 *                                   its format is not {@code stl}, {@code obj}, {@code step} or {@code stp}
	 */
	public RbxModel addModel(Path sourceFile, String description, List<String> categories) throws IOException
	{
		requireWritable();
		if (sourceFile == null || !Files.isRegularFile(sourceFile))
			throw new IllegalArgumentException("sourceFile must be an existing regular file: " + sourceFile);

		String originalFileName = sourceFile.getFileName().toString();
		String format = extensionOf(originalFileName);
		if (!SUPPORTED_FORMATS.contains(format))
			throw new IllegalArgumentException("Unsupported model format '" + format + "' — only stl, obj, step and stp are supported");

		Path companion = format.equals("obj") ? findCompanionMtl(sourceFile) : null;
		String modelId = generateUniqueId();

		RbxModel model = new RbxModel(modelId, originalFileName, baseNameOf(originalFileName), description,
				categories == null ? List.of() : List.copyOf(categories), format,
				Files.size(sourceFile), Instant.now().toString(), null,
				companion == null ? null : companion.getFileName().toString(), null);

		RbxmlibArchive.addModel(path, model, sourceFile, companion);
		reload();
		return model;
	}

	/**
	 * Remove the model with {@code modelId} from this library.
	 *
	 * @return {@code true} if a model with that id was present and removed, {@code false} if absent
	 * @throws IllegalStateException if this library is read-only
	 */
	public boolean removeModel(String modelId) throws IOException
	{
		requireWritable();

		boolean removed = RbxmlibArchive.removeModel(path, modelId);
		if (removed)
			reload();
		return removed;
	}

	/**
	 * Edit the display name, description and categories of a model in this library. The stored
	 * model bytes and id are unchanged.
	 *
	 * @throws IllegalStateException if this library is read-only
	 * @throws IllegalArgumentException if {@code modelId} is not a model in this library
	 */
	public RbxModel updateMetadata(String modelId, String displayName, String description, List<String> categories) throws IOException
	{
		requireWritable();

		RbxModel existing = modelsById.get(modelId);
		if (existing == null)
			throw new IllegalArgumentException("No model with id '" + modelId + "' in library '" + this.displayName + "'");

		RbxModel updated = existing.copy(displayName, description,
				categories == null ? List.of() : List.copyOf(categories));
		boolean applied = RbxmlibArchive.updateModel(path, updated);
		if (!applied)
			throw new IllegalStateException("Model '" + modelId + "' is no longer present in the underlying archive — library state is stale: " + path);
		reload();
		return updated;
	}

	/** Open the stored bytes for {@code modelId}. */
	public InputStream openModelData(String modelId) throws IOException
	{
		RbxModel model = modelsById.get(modelId);
		if (model == null)
			throw new IllegalArgumentException("No model with id '" + modelId + "' in library '" + displayName + "'");

		return new ByteArrayInputStream(RbxmlibArchive.readModelData(path, model));
	}

	/** Open {@code modelId}'s companion {@code .mtl} data, if it was imported with one — empty otherwise. */
	public Optional<InputStream> openCompanionData(String modelId) throws IOException
	{
		RbxModel model = modelsById.get(modelId);
		if (model == null)
			return Optional.empty();

		return RbxmlibArchive.readCompanionData(path, model).map(ByteArrayInputStream::new);
	}

	/** Open {@code modelId}'s thumbnail, if one has been generated and stored — empty otherwise. */
	public Optional<InputStream> openThumbnail(String modelId) throws IOException
	{
		if (!modelsById.containsKey(modelId))
			return Optional.empty();

		return RbxmlibArchive.readThumbnail(path, modelId).map(ByteArrayInputStream::new);
	}

	/**
	 * Generate (or replace) {@code modelId}'s thumbnail from already-encoded PNG bytes — this
	 * library does no image processing of its own, it only stores what the caller hands it (the
	 * model preview's own rendered snapshot). The stored model bytes and catalog metadata other
	 * than {@link RbxModel#getThumbnailPath()} are unchanged.
	 *
	 * @throws IllegalStateException if this library is read-only
	 * @throws IllegalArgumentException if {@code modelId} is not a model in this library
	 */
	public RbxModel saveThumbnail(String modelId, byte[] pngBytes) throws IOException
	{
		requireWritable();

		if (!modelsById.containsKey(modelId))
			throw new IllegalArgumentException("No model with id '" + modelId + "' in library '" + this.displayName + "'");

		boolean applied = RbxmlibArchive.writeThumbnail(path, modelId, pngBytes);
		if (!applied)
			throw new IllegalStateException("Model '" + modelId + "' is no longer present in the underlying archive — library state is stale: " + path);
		reload();
		return modelsById.get(modelId);
	}

	/**
	 * Open {@code modelId}'s preview mesh, a binary STL tessellated from a STEP model, if one has
	 * been stored — empty otherwise.
	 */
	public Optional<InputStream> openPreview(String modelId) throws IOException
	{
		RbxModel model = modelsById.get(modelId);
		if (model == null || !isTessellated(model))
			return Optional.empty();

		return RbxmlibArchive.readPreview(path, modelId).map(ByteArrayInputStream::new);
	}

	/**
	 * Store (or replace) the preview mesh of a STEP model, so showing it needs no tessellation. The
	 * bytes are stored as given — this library parses no geometry. The preview is for display only:
	 * the STEP file stays the model.
	 *
	 * @param stlBytes a binary STL
	 * @throws IllegalStateException if this library is read-only
	 * @throws IllegalArgumentException if {@code modelId} is not a STEP model in this library
	 */
	public void savePreview(String modelId, byte[] stlBytes) throws IOException
	{
		requireWritable();

		RbxModel model = modelsById.get(modelId);
		// Only STEP: another format's own file could be the very entry a preview is written to.
		if (model == null || !isTessellated(model))
			throw new IllegalArgumentException("No STEP model with id '" + modelId + "' in library '" + displayName + "'");

		if (!RbxmlibArchive.writePreview(path, modelId, stlBytes))
			throw new IllegalStateException("Model '" + modelId + "' is no longer present in the underlying archive — library state is stale: " + path);
	}

	/** Whether {@code model} has to be tessellated to be seen, so can carry a preview mesh. */
	public static boolean isTessellated(RbxModel model)
	{
		return model.getFormat().equals("step") || model.getFormat().equals("stp");
	}

	/**
	 * Re-read the archive from disk, picking up any external changes. A read failure on the very
	 * first load (from the constructor) degrades to an empty library, since there is no previous
	 * state to fall back on; a failure on a later reload instead keeps whatever was last
	 * successfully loaded, so a transient read error (e.g. a momentary file lock right after this
	 * library's own write) doesn't make an otherwise-healthy library appear to have lost everything.
	 */
	public void reload()
	{
		RbxmlibManifest manifest;
		try
		{
			manifest = RbxmlibArchive.readManifest(path);
		}
		catch (IOException e)
		{
			if (models != null)
			{
				LOGGER.warn("Failed to read model library archive - keeping previously loaded contents: {}", path, e);
				return;
			}
			LOGGER.warn("Failed to read model library archive: {}", path, e);
			manifest = new RbxmlibManifest(1, null, null, null, null, List.of());
		}

		this.libraryName = manifest.getName();
		this.libraryDescription = manifest.getDescription();
		this.libraryColour = manifest.getColour();

		List<RbxModel> sorted = manifest.getModels().stream()
				.sorted(Comparator.comparing(RbxModel::getDisplayName, String.CASE_INSENSITIVE_ORDER))
				.toList();

		Map<String, RbxModel> byId = new LinkedHashMap<>();
		for (RbxModel m : sorted)
			byId.put(m.getId(), m);

		this.models = sorted;
		this.modelsById = Collections.unmodifiableMap(byId);
	}

	@Override
	public String toString()
	{
		return "ModelLibrary{id='" + id + "', displayName='" + displayName + "', origin=" + origin
				+ ", writable=" + writable + '}';
	}

	private void requireWritable()
	{
		if (!writable)
			throw new IllegalStateException("Library is read-only: " + displayName);
	}

	/**
	 * Look for a sibling {@code <baseName>.mtl} next to {@code objFile}, matched case-insensitively
	 * since a `.obj`/`.mtl` pair may come from a case-insensitive filesystem. Returns {@code null}
	 * if none is found.
	 */
	private static Path findCompanionMtl(Path objFile)
	{
		Path dir = objFile.getParent();
		if (dir == null)
			return null;

		String wantedName = baseNameOf(objFile.getFileName().toString()) + "." + MTL_EXTENSION;
		try (Stream<Path> siblings = Files.list(dir))
		{
			return siblings
					.filter(p -> p.getFileName().toString().equalsIgnoreCase(wantedName))
					.findFirst()
					.orElse(null);
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to look for companion .mtl file next to {}", objFile, e);
			return null;
		}
	}

	/**
	 * If {@code archiveFile} already exists on disk and isn't writable, try to make it so. A file
	 * that still can't be made writable is left alone — the library opens read-only instead of
	 * failing (see class javadoc).
	 */
	private static void ensureWritable(Path archiveFile)
	{
		if (!Files.isRegularFile(archiveFile) || Files.isWritable(archiveFile))
			return;

		if (!archiveFile.toFile().setWritable(true))
			LOGGER.warn("Model library archive is not writable and could not be made so: {}", archiveFile);
	}

	/**
	 * Extract the main bundled archive ({@link #BUNDLED_RESOURCE}) — see
	 * {@link #extractBundledArchive(String)}.
	 */
	static Path extractBundledArchive()
	{
		return extractBundledArchive(BUNDLED_RESOURCE);
	}

	/**
	 * Copy a bundled classpath {@code .rbxmlib} resource to a temp file. The NIO ZIP FileSystem
	 * provider needs a real, seekable {@link Path} (a ZIP's central directory is read from the end
	 * of the file) — a classpath {@link InputStream} can't be opened that way, unlike the
	 * plain-JSON classpath resources the sibling library modules read directly.
	 *
	 * @return the temp file's path, or a path to a deliberately nonexistent file if the resource
	 *         is missing or extraction fails — {@link #reload()} degrades that to an empty library
	 *         with a warning, since {@link RbxmlibArchive#readManifest} treats a missing archive
	 *         as an empty one rather than throwing
	 */
	private static Path extractBundledArchive(String resource)
	{
		try (InputStream in = ModelLibrary.class.getResourceAsStream(resource))
		{
			if (in == null)
			{
				LOGGER.warn("Bundled model archive not found on classpath: {}", resource);
				return missingBundledArchivePlaceholder();
			}

			Path temp = Files.createTempFile("rbxslicer-model-bundled-", ".rbxmlib");
			temp.toFile().deleteOnExit();
			Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
			if (!temp.toFile().setReadOnly())
				LOGGER.warn("Could not mark bundled model archive read-only: {}", temp);
			return temp;
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to extract bundled model archive: {}", resource, e);
			return missingBundledArchivePlaceholder();
		}
	}

	/** A path guaranteed not to exist, so {@code RbxmlibArchive.readManifest} treats it as an empty archive. */
	private static Path missingBundledArchivePlaceholder()
	{
		return Path.of(System.getProperty("java.io.tmpdir"), "rbxslicer-model-bundled-missing-" + UUID.randomUUID() + ".rbxmlib");
	}

	private String generateUniqueId()
	{
		String candidate;
		do
		{
			candidate = generateUserId();
		}
		while (modelsById.containsKey(candidate));
		return candidate;
	}

	private static String generateUserId()
	{
		String hex = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
		return "M" + hex.substring(0, 15);
	}

	private static String extensionOf(String fileName)
	{
		int dot = fileName.lastIndexOf('.');
		return dot < 0 || dot == fileName.length() - 1 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	private static String baseNameOf(String fileName)
	{
		int dot = fileName.lastIndexOf('.');
		return dot <= 0 ? fileName : fileName.substring(0, dot);
	}
}
