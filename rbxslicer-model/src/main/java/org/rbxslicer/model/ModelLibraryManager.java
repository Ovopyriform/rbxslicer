package org.rbxslicer.model;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Loads the bundled sample model set (classpath resource {@code /models/models.rbxmlib}) and,
 * optionally, a user's own library archive from an arbitrary file path on disk (any name; see
 * {@link #DEFAULT_LIBRARY_FILENAME} for the suggested default).
 *
 * <p>Unlike {@code MaterialLibraryManager}, there is no id-shadowing override layer: a bundled
 * sample is always {@link ModelOrigin#BUNDLED} and read-only, and every user model is a distinct
 * {@link ModelOrigin#USER} addition with its own minted id. The effective view is bundled models
 * followed by user models (sorted by display name), published via a volatile snapshot swap so
 * readers on other threads always see a consistent view.
 *
 * <p>Not thread-safe for concurrent writers — {@link #addModel}, {@link #removeModel},
 * {@link #updateMetadata} and {@link #reload()} are expected to be called from a single thread
 * (e.g. the JavaFX Application Thread).
 */
public class ModelLibraryManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String BUNDLED_RESOURCE = "/models/models.rbxmlib";

	/** Category applied to every bundled sample model, so callers can distinguish shipped samples from user models. */
	public static final String BUNDLED_CATEGORY = "Sample";

	/** Default file name for a user library archive, if the caller has no preference of its own. */
	public static final String DEFAULT_LIBRARY_FILENAME = "Model Library.rbxmlib";

	/** File formats {@link #addModel} accepts, lower-case without the leading dot. */
	private static final Set<String> SUPPORTED_FORMATS = Set.of("stl", "obj");

	private static final String MTL_EXTENSION = "mtl";

	private final Path userArchivePath;
	private final Path bundledArchivePath;
	private final List<RbxModel> bundledDefaults;
	private final Map<String, RbxModel> defaultsById;

	private volatile List<ModelEntry> entries;
	private volatile Map<String, ModelEntry> entriesById;

	/**
	 * @param userLibraryFile path to the user library archive (may be named anything; does not need
	 *                        to exist yet — it is created on the first {@link #addModel}), or
	 *                        {@code null} to load only the bundled sample set
	 */
	public ModelLibraryManager(Path userLibraryFile)
	{
		this.userArchivePath = userLibraryFile;
		ensureWritable(userArchivePath);
		this.bundledArchivePath = extractBundledArchive();
		this.bundledDefaults = List.copyOf(loadBundledDefaults());

		Map<String, RbxModel> byId = new LinkedHashMap<>();
		for (RbxModel def : bundledDefaults)
			byId.put(def.getId(), def);
		this.defaultsById = Collections.unmodifiableMap(byId);

		rebuild();
	}

	/** All effective models: bundled samples followed by user models. */
	public List<RbxModel> getModels()
	{
		return entries.stream().map(ModelEntry::getModel).toList();
	}

	/** All effective models paired with their {@link ModelOrigin}. */
	public List<ModelEntry> getEntries()
	{
		return entries;
	}

	public Optional<RbxModel> findById(String id)
	{
		ModelEntry entry = entriesById.get(id);
		return entry == null ? Optional.empty() : Optional.of(entry.getModel());
	}

	public Optional<ModelEntry> findEntryById(String id)
	{
		return Optional.ofNullable(entriesById.get(id));
	}

	/** How {@code id} is currently classified in the effective library, or {@code null} if unknown. */
	public ModelOrigin classify(String id)
	{
		ModelEntry entry = entriesById.get(id);
		return entry == null ? null : entry.getOrigin();
	}

	/**
	 * Import {@code sourceFile} into the user library: the file's bytes are stored verbatim
	 * (opaque — no mesh parsing), keyed by a freshly minted id, with its original file name
	 * preserved and {@code displayName} defaulted from it. Only {@code .stl} and {@code .obj}
	 * files are accepted. For an {@code .obj}, a sibling {@code .mtl} file with the same base name
	 * in the same directory, if present, is imported alongside it.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 * @throws IllegalArgumentException if {@code sourceFile} is not an existing regular file, or
	 *                                   its format is not {@code stl} or {@code obj}
	 */
	public RbxModel addModel(Path sourceFile, String description, List<String> categories) throws IOException
	{
		if (userArchivePath == null)
			throw new IllegalStateException("No user model library directory configured");
		if (sourceFile == null || !Files.isRegularFile(sourceFile))
			throw new IllegalArgumentException("sourceFile must be an existing regular file: " + sourceFile);

		String originalFileName = sourceFile.getFileName().toString();
		String format = extensionOf(originalFileName);
		if (!SUPPORTED_FORMATS.contains(format))
			throw new IllegalArgumentException("Unsupported model format '" + format + "' — only stl and obj are supported");

		Path companion = format.equals("obj") ? findCompanionMtl(sourceFile) : null;
		String id = generateUniqueId();

		RbxModel model = new RbxModel(id, originalFileName, baseNameOf(originalFileName), description,
				categories == null ? List.of() : List.copyOf(categories), format,
				Files.size(sourceFile), Instant.now().toString(), null,
				companion == null ? null : companion.getFileName().toString());

		RbxmlibArchive.addModel(userArchivePath, model, sourceFile, companion);
		rebuild();
		return model;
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
	 * Remove the user model with {@code id}. A bundled sample cannot be removed.
	 *
	 * @return {@code true} if a user model with that id was removed, {@code false} otherwise
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public boolean removeModel(String id) throws IOException
	{
		if (userArchivePath == null)
			throw new IllegalStateException("No user model library directory configured");

		ModelEntry entry = entriesById.get(id);
		if (entry == null || entry.getOrigin() != ModelOrigin.USER)
			return false;

		boolean removed = RbxmlibArchive.removeModel(userArchivePath, id);
		if (removed)
			rebuild();
		return removed;
	}

	/**
	 * Edit the display name, description and categories of a user model. The stored model bytes
	 * and id are unchanged. A bundled sample's metadata cannot be edited.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 * @throws IllegalArgumentException if {@code id} is not a user model in the effective library
	 */
	public RbxModel updateMetadata(String id, String displayName, String description, List<String> categories) throws IOException
	{
		if (userArchivePath == null)
			throw new IllegalStateException("No user model library directory configured");

		ModelEntry entry = entriesById.get(id);
		if (entry == null || entry.getOrigin() != ModelOrigin.USER)
			throw new IllegalArgumentException("No user model with id '" + id + "'");

		RbxModel updated = entry.getModel().copy(displayName, description,
				categories == null ? List.of() : List.copyOf(categories));
		RbxmlibArchive.updateModel(userArchivePath, updated);
		rebuild();
		return updated;
	}

	/** Open the stored bytes for {@code id}'s model, from whichever archive (bundled or user) it lives in. */
	public InputStream openModelData(String id) throws IOException
	{
		ModelEntry entry = entriesById.get(id);
		if (entry == null)
			throw new IllegalArgumentException("No model with id '" + id + "'");

		Path archivePath = archivePathFor(entry.getOrigin());
		if (archivePath == null)
			throw new IllegalStateException("No archive available for model '" + id + "'");

		return new ByteArrayInputStream(RbxmlibArchive.readModelData(archivePath, entry.getModel()));
	}

	/** Open {@code id}'s companion {@code .mtl} data, if it was imported with one — empty otherwise. */
	public Optional<InputStream> openCompanionData(String id) throws IOException
	{
		ModelEntry entry = entriesById.get(id);
		if (entry == null)
			return Optional.empty();

		Path archivePath = archivePathFor(entry.getOrigin());
		if (archivePath == null)
			return Optional.empty();

		return RbxmlibArchive.readCompanionData(archivePath, entry.getModel()).map(ByteArrayInputStream::new);
	}

	/** Open {@code id}'s thumbnail, if one has been generated and stored — empty otherwise (generation is not implemented here). */
	public Optional<InputStream> openThumbnail(String id) throws IOException
	{
		ModelEntry entry = entriesById.get(id);
		if (entry == null)
			return Optional.empty();

		Path archivePath = archivePathFor(entry.getOrigin());
		if (archivePath == null)
			return Optional.empty();

		return RbxmlibArchive.readThumbnail(archivePath, id).map(ByteArrayInputStream::new);
	}

	/** Re-read the user archive and rebuild the effective view, picking up any external changes. */
	public void reload()
	{
		rebuild();
	}

	/**
	 * If {@code archiveFile} already exists on disk and isn't writable, try to make it so — a
	 * user library archive is expected to accept {@link #addModel}/{@link #removeModel}/
	 * {@link #updateMetadata} writes, unlike the read-only bundled archive (see
	 * {@link #extractBundledArchive()}). A file that still can't be made writable is left alone;
	 * the write it's needed for will fail naturally with an {@link IOException} at that point.
	 */
	private static void ensureWritable(Path archiveFile)
	{
		if (archiveFile == null || !Files.isRegularFile(archiveFile) || Files.isWritable(archiveFile))
			return;

		if (!archiveFile.toFile().setWritable(true))
			LOGGER.warn("User model library archive is not writable and could not be made so: {}", archiveFile);
	}

	private Path archivePathFor(ModelOrigin origin)
	{
		return origin == ModelOrigin.BUNDLED ? bundledArchivePath : userArchivePath;
	}

	private void rebuild()
	{
		List<RbxModel> userModels = loadUserModels();

		List<ModelEntry> built = new ArrayList<>();
		Map<String, ModelEntry> byId = new LinkedHashMap<>();

		for (RbxModel def : bundledDefaults)
		{
			ModelEntry entry = new ModelEntry(def, ModelOrigin.BUNDLED);
			built.add(entry);
			byId.put(def.getId(), entry);
		}

		userModels.stream()
				.sorted(Comparator.comparing(RbxModel::getDisplayName, String.CASE_INSENSITIVE_ORDER))
				.forEach(m ->
				{
					ModelEntry entry = new ModelEntry(m, ModelOrigin.USER);
					built.add(entry);
					byId.put(m.getId(), entry);
				});

		this.entries = Collections.unmodifiableList(built);
		this.entriesById = Collections.unmodifiableMap(byId);
	}

	private List<RbxModel> loadUserModels()
	{
		if (userArchivePath == null || !Files.exists(userArchivePath))
			return List.of();

		try
		{
			return RbxmlibArchive.readManifest(userArchivePath).getModels();
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read user model archive: {}", userArchivePath, e);
			return List.of();
		}
	}

	private List<RbxModel> loadBundledDefaults()
	{
		if (bundledArchivePath == null)
			return List.of();

		try
		{
			return RbxmlibArchive.readManifest(bundledArchivePath).getModels();
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read bundled model archive: {}", BUNDLED_RESOURCE, e);
			return List.of();
		}
	}

	/**
	 * Copy the bundled {@code /models/models.rbxmlib} classpath resource to a temp file. The NIO
	 * ZIP FileSystem provider needs a real, seekable {@link Path} (a ZIP's central directory is
	 * read from the end of the file) — a classpath {@link InputStream} can't be opened that way,
	 * unlike the plain-JSON classpath resources the sibling library modules read directly.
	 *
	 * @return the temp file's path, or {@code null} if the resource is missing or extraction fails
	 */
	static Path extractBundledArchive()
	{
		try (InputStream in = ModelLibraryManager.class.getResourceAsStream(BUNDLED_RESOURCE))
		{
			if (in == null)
			{
				LOGGER.warn("Bundled model archive not found on classpath: {}", BUNDLED_RESOURCE);
				return null;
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
			LOGGER.warn("Failed to extract bundled model archive: {}", BUNDLED_RESOURCE, e);
			return null;
		}
	}

	private String generateUniqueId()
	{
		String id;
		do
		{
			id = generateUserId();
		}
		while (entriesById.containsKey(id) || defaultsById.containsKey(id));
		return id;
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
