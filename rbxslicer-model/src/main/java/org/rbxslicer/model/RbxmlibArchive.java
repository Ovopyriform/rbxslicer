package org.rbxslicer.model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Reads and writes a {@code .rbxmlib} archive: a ZIP container holding one {@code manifest.json}
 * (see {@link RbxmlibManifest}) plus each model's bytes at {@code models/<id>/<originalFileName>},
 * optionally an {@code .obj} model's companion {@code .mtl} at
 * {@code models/<id>/<companionFileName>}, optionally {@code models/<id>/thumbnail.png} (see
 * {@link #writeThumbnail}), and for a STEP model optionally {@code models/<id>/preview.stl} (see
 * {@link #writePreview}).
 *
 * <p>Stateless static utility operating on a real filesystem {@link Path} via the JDK's NIO ZIP
 * FileSystem provider ({@code jdk.zipfs}), the same mechanism {@code RbxprojWriter} in
 * {@code openautomaker-project} uses for {@code .rbxproj}. Every method opens the archive, does
 * one unit of work, and closes it — callers needing several operations in a row (as
 * {@link ModelLibraryManager} does) pay that cost per call; the archives in this library are
 * small enough that this is not a concern.
 */
public final class RbxmlibArchive
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String MANIFEST_ENTRY = "manifest.json";
	private static final String MODELS_DIR = "models/";
	private static final String THUMBNAIL_FILENAME = "thumbnail.png";
	private static final String PREVIEW_FILENAME = "preview.stl";
	private static final int FORMAT_VERSION = 2;

	private static final ObjectMapper MAPPER = newObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private RbxmlibArchive()
	{
	}

	/**
	 * A plain, unconfigured {@link ObjectMapper} — the one place this module builds one, so any
	 * future shared Jackson configuration (a module registration, a deserialization feature) has a
	 * single spot to land in rather than drifting between this class's own manifest mapper (which
	 * layers {@link SerializationFeature#INDENT_OUTPUT} on top) and {@link ModelInjectFactory}'s
	 * separate mapper for the {@code Preferences}-backed stores.
	 */
	static ObjectMapper newObjectMapper()
	{
		return new ObjectMapper();
	}

	/** Read the manifest from an existing archive, or an empty one if {@code archivePath} does not exist. */
	public static RbxmlibManifest readManifest(Path archivePath) throws IOException
	{
		if (!Files.exists(archivePath))
			return emptyManifest();

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			return readManifest(zip);
		}
	}

	/**
	 * Create a new, empty archive at {@code archivePath} with no library-level name/description
	 * set. See {@link #create(Path, String, String)}.
	 *
	 * @throws IOException if {@code archivePath} already exists
	 */
	public static void create(Path archivePath) throws IOException
	{
		create(archivePath, null, null);
	}

	/**
	 * Create a new, empty archive at {@code archivePath} (and its parent directory, if absent) with
	 * an empty manifest carrying {@code name}/{@code description} as its library-level metadata (no
	 * {@code colour} — see {@link #setColour}). Unlike {@link #addModel}, which also creates the
	 * archive lazily on first use, this lets a caller (e.g. {@link ModelLibraryManager#createLibrary})
	 * persist an empty library that survives a restart before any model is added to it.
	 *
	 * @throws IOException if {@code archivePath} already exists
	 */
	public static void create(Path archivePath, String name, String description) throws IOException
	{
		if (Files.exists(archivePath))
			throw new IOException("Archive already exists: " + archivePath);

		if (archivePath.getParent() != null)
			Files.createDirectories(archivePath.getParent());

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of("create", "true")))
		{
			writeManifest(zip, new RbxmlibManifest(FORMAT_VERSION, mintLibraryId(), name, description, null, List.of()));
		}
	}

	/**
	 * Update the library-level {@code name}/{@code description} metadata in {@code archivePath}'s
	 * manifest, leaving its format version, {@code libraryId}, {@code colour} and model list
	 * untouched. Equivalent to {@link #updateLibraryMetadata(Path, String, String, String)} passing
	 * the manifest's current colour.
	 */
	public static void updateLibraryMetadata(Path archivePath, String name, String description) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			writeManifest(zip, new RbxmlibManifest(manifest.getVersion(), manifest.getLibraryId(), name, description,
					manifest.getColour(), manifest.getModels()));
		}
	}

	/**
	 * Update the library-level {@code name}/{@code description}/{@code colour} metadata in
	 * {@code archivePath}'s manifest, leaving its format version, {@code libraryId} and model list
	 * untouched.
	 */
	public static void updateLibraryMetadata(Path archivePath, String name, String description, String colour) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			writeManifest(zip, new RbxmlibManifest(manifest.getVersion(), manifest.getLibraryId(), name, description,
					colour, manifest.getModels()));
		}
	}

	/**
	 * Unconditionally set {@code archivePath}'s manifest {@code colour} to {@code colour} (an RGB
	 * hex string, e.g. {@code "#639922"}, or {@code null} to clear it), leaving every other field
	 * untouched. Used to stamp the bundled archives with the {@code rbxslicer Design system}'s
	 * library-list colours — see {@code RBXMLIB_FORMAT.md}'s "The bundled set".
	 */
	public static void setColour(Path archivePath, String colour) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			writeManifest(zip, new RbxmlibManifest(manifest.getVersion(), manifest.getLibraryId(), manifest.getName(),
					manifest.getDescription(), colour, manifest.getModels()));
		}
	}

	/**
	 * Return {@code archivePath}'s manifest {@code libraryId}, minting and persisting one (bumping
	 * the manifest to {@link #FORMAT_VERSION}) if it is absent — i.e. a version-1 archive that
	 * predates this field. Idempotent: a second call against the same archive returns the same id
	 * without rewriting the manifest again.
	 */
	public static String ensureLibraryId(Path archivePath) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			if (manifest.getLibraryId() != null && !manifest.getLibraryId().isBlank())
				return manifest.getLibraryId();

			String libraryId = mintLibraryId();
			writeManifest(zip, new RbxmlibManifest(FORMAT_VERSION, libraryId, manifest.getName(),
					manifest.getDescription(), manifest.getColour(), manifest.getModels()));
			return libraryId;
		}
	}

	/**
	 * Unconditionally set {@code archivePath}'s manifest {@code libraryId} to {@code libraryId},
	 * leaving every other field untouched. Used by {@code SeedArchiveBuilder} to stamp the bundled
	 * archive with {@code ModelLibrary.BUNDLED_ID} rather than a random UUID — real user archives
	 * should use {@link #ensureLibraryId} instead, which mints rather than takes a caller-supplied id.
	 */
	public static void setLibraryId(Path archivePath, String libraryId) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			writeManifest(zip, new RbxmlibManifest(FORMAT_VERSION, libraryId, manifest.getName(),
					manifest.getDescription(), manifest.getColour(), manifest.getModels()));
		}
	}

	/**
	 * Add {@code model} to the archive at {@code archivePath}, copying {@code sourceFile}'s bytes
	 * to {@code models/<model.getId()>/<model.getOriginalFileName()>}. Creates the archive (and
	 * its parent directory) if absent.
	 */
	public static void addModel(Path archivePath, RbxModel model, Path sourceFile) throws IOException
	{
		addModel(archivePath, model, sourceFile, null);
	}

	/**
	 * Add {@code model} to the archive at {@code archivePath}, copying {@code sourceFile}'s bytes
	 * to {@code models/<model.getId()>/<model.getOriginalFileName()>} and, if {@code companionFile}
	 * is non-{@code null} (an {@code .obj}'s {@code .mtl}), its bytes to
	 * {@code models/<model.getId()>/<companionFile file name>}. Creates the archive (and its
	 * parent directory) if absent.
	 *
	 * @param archivePath the archive to add {@code model} to
	 * @param model the new model's catalog metadata (already assigned its id)
	 * @param sourceFile the model's primary file, copied in verbatim
	 * @param companionFile the model's companion {@code .mtl} file, or {@code null} if none
	 * @throws IOException if {@code sourceFile} or {@code companionFile} can't be copied, or the
	 *                      manifest can't be written — the archive is left without a partial
	 *                      {@code models/<model.getId()>/} entry either way (see below)
	 */
	public static void addModel(Path archivePath, RbxModel model, Path sourceFile, Path companionFile) throws IOException
	{
		if (archivePath.getParent() != null)
			Files.createDirectories(archivePath.getParent());

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of("create", "true")))
		{
			Path modelDir = zip.getPath(MODELS_DIR + model.getId());
			try
			{
				Files.createDirectories(modelDir);
				Files.copy(sourceFile, modelDir.resolve(model.getOriginalFileName()), StandardCopyOption.REPLACE_EXISTING);
				if (companionFile != null)
					Files.copy(companionFile, modelDir.resolve(companionFile.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);

				RbxmlibManifest manifest = readManifest(zip);
				List<RbxModel> updated = new ArrayList<>(manifest.getModels());
				updated.add(model);
				writeManifest(zip, manifest.withModels(updated));
			}
			catch (IOException e)
			{
				// The zip FileSystem provider commits everything written so far on close(), even when
				// this block exits via exception — clean up any partial models/<id>/ content now so a
				// failed add never leaves an orphaned, unindexed blob behind.
				try
				{
					deleteRecursively(modelDir);
				}
				catch (IOException cleanupFailure)
				{
					e.addSuppressed(cleanupFailure);
				}
				throw e;
			}
		}
	}

	/**
	 * Remove the model with {@code id} from the archive, deleting its {@code models/<id>/} subtree
	 * and manifest entry.
	 *
	 * @return {@code true} if a model with that id was present, {@code false} if the archive
	 *         doesn't exist or has no such entry
	 */
	public static boolean removeModel(Path archivePath, String id) throws IOException
	{
		if (!Files.exists(archivePath))
			return false;

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			List<RbxModel> remaining = manifest.getModels().stream()
					.filter(m -> !m.getId().equals(id))
					.toList();

			if (remaining.size() == manifest.getModels().size())
				return false;

			deleteRecursively(zip.getPath(MODELS_DIR + id));
			writeManifest(zip, manifest.withModels(remaining));
			return true;
		}
	}

	/**
	 * Replace the manifest entry for {@code updated.getId()} with {@code updated} (a metadata-only
	 * edit; the stored model bytes are untouched).
	 *
	 * @return {@code true} if a model with that id was present and replaced, {@code false} if the
	 *         archive doesn't exist or has no such entry
	 */
	public static boolean updateModel(Path archivePath, RbxModel updated) throws IOException
	{
		if (!Files.exists(archivePath))
			return false;

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			boolean found = manifest.getModels().stream().anyMatch(m -> m.getId().equals(updated.getId()));
			if (!found)
				return false;

			List<RbxModel> replaced = manifest.getModels().stream()
					.map(m -> m.getId().equals(updated.getId()) ? updated : m)
					.toList();
			writeManifest(zip, manifest.withModels(replaced));
			return true;
		}
	}

	/** Read {@code model}'s stored bytes from the archive. */
	public static byte[] readModelData(Path archivePath, RbxModel model) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			Path target = zip.getPath(MODELS_DIR + model.getId() + "/" + model.getOriginalFileName());
			return Files.readAllBytes(target);
		}
	}

	/** Read {@code model}'s companion {@code .mtl} bytes, if {@link RbxModel#getCompanionFileName()} is set. */
	public static Optional<byte[]> readCompanionData(Path archivePath, RbxModel model) throws IOException
	{
		if (model.getCompanionFileName() == null)
			return Optional.empty();

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			Path target = zip.getPath(MODELS_DIR + model.getId() + "/" + model.getCompanionFileName());
			if (!Files.exists(target))
				return Optional.empty();
			return Optional.of(Files.readAllBytes(target));
		}
	}

	/** Read the thumbnail for {@code id}, if one has been generated and stored. */
	public static Optional<byte[]> readThumbnail(Path archivePath, String id) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			Path thumbnail = zip.getPath(MODELS_DIR + id + "/" + THUMBNAIL_FILENAME);
			if (!Files.exists(thumbnail))
				return Optional.empty();
			return Optional.of(Files.readAllBytes(thumbnail));
		}
	}

	/**
	 * Write (or replace) {@code id}'s thumbnail as {@code models/<id>/thumbnail.png} and stamp its
	 * manifest entry's {@code thumbnailPath} accordingly. {@code pngBytes} is stored verbatim — no
	 * image decoding/validation happens here, the same opaque-bytes discipline {@link #addModel}
	 * already applies to a model's own mesh bytes.
	 *
	 * @return {@code true} if a model with that id was present and its thumbnail written,
	 *         {@code false} if the archive doesn't exist or has no such entry
	 */
	public static boolean writeThumbnail(Path archivePath, String id, byte[] pngBytes) throws IOException
	{
		if (!Files.exists(archivePath))
			return false;

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			RbxmlibManifest manifest = readManifest(zip);
			boolean found = manifest.getModels().stream().anyMatch(m -> m.getId().equals(id));
			if (!found)
				return false;

			Path modelDir = zip.getPath(MODELS_DIR + id);
			Files.createDirectories(modelDir);
			Files.write(modelDir.resolve(THUMBNAIL_FILENAME), pngBytes);

			String thumbnailPath = MODELS_DIR + id + "/" + THUMBNAIL_FILENAME;
			String thumbnailUpdatedAt = Instant.now().toString();
			List<RbxModel> updated = manifest.getModels().stream()
					.map(m -> m.getId().equals(id) ? m.withThumbnail(thumbnailPath, thumbnailUpdatedAt) : m)
					.toList();
			writeManifest(zip, manifest.withModels(updated));
			return true;
		}
	}

	/** Read the preview mesh for {@code id}, if one has been stored. */
	public static Optional<byte[]> readPreview(Path archivePath, String id) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			Path preview = zip.getPath(MODELS_DIR + id + "/" + PREVIEW_FILENAME);
			if (!Files.exists(preview))
				return Optional.empty();
			return Optional.of(Files.readAllBytes(preview));
		}
	}

	/**
	 * Write (or replace) {@code id}'s preview mesh as {@code models/<id>/preview.stl}, stored
	 * verbatim. The manifest is unchanged: the entry's presence is the whole record.
	 *
	 * @return {@code true} if a model with that id was present and the preview written,
	 *         {@code false} if the archive doesn't exist or has no such entry
	 */
	public static boolean writePreview(Path archivePath, String id, byte[] stlBytes) throws IOException
	{
		if (!Files.exists(archivePath))
			return false;

		try (FileSystem zip = FileSystems.newFileSystem(archivePath, Map.of()))
		{
			if (readManifest(zip).getModels().stream().noneMatch(m -> m.getId().equals(id)))
				return false;

			Path modelDir = zip.getPath(MODELS_DIR + id);
			Files.createDirectories(modelDir);
			Files.write(modelDir.resolve(PREVIEW_FILENAME), stlBytes);
			return true;
		}
	}

	private static RbxmlibManifest readManifest(FileSystem zip) throws IOException
	{
		Path manifestPath = zip.getPath(MANIFEST_ENTRY);
		if (!Files.exists(manifestPath))
			return emptyManifest();

		RbxmlibManifest manifest = MAPPER.readValue(Files.readAllBytes(manifestPath), RbxmlibManifest.class);
		if (manifest.getVersion() > FORMAT_VERSION)
			LOGGER.warn("Model library manifest version {} is newer than the version this build understands ({})",
					manifest.getVersion(), FORMAT_VERSION);
		return manifest;
	}

	private static void writeManifest(FileSystem zip, RbxmlibManifest manifest) throws IOException
	{
		Files.write(zip.getPath(MANIFEST_ENTRY), MAPPER.writeValueAsBytes(manifest));
	}

	private static RbxmlibManifest emptyManifest()
	{
		return new RbxmlibManifest(FORMAT_VERSION, null, null, null, null, List.of());
	}

	private static String mintLibraryId()
	{
		return UUID.randomUUID().toString();
	}

	private static void deleteRecursively(Path dir) throws IOException
	{
		if (!Files.exists(dir))
			return;

		try (Stream<Path> walk = Files.walk(dir))
		{
			walk.sorted(Comparator.reverseOrder()).forEach(p ->
			{
				try
				{
					Files.delete(p);
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			});
		}
	}
}
