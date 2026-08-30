package org.rbxslicer.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Singleton;

/**
 * Owns the open set of {@link ModelLibrary} archives: the single always-present, read-only
 * bundled sample library, plus zero or more user libraries opened from paths of the user's
 * choosing. One open user library is the <em>active</em> library — the target of
 * {@link #addModel} — switched via {@link #setActiveLibrary}.
 *
 * <p>The open set and the active selection are persisted via the injected
 * {@link ModelLibraryRegistryStore} ({@code null} disables persistence, matching the
 * {@code MaterialLibraryManager(null)}-style convention elsewhere in this reactor) so a relaunch
 * reopens whatever libraries the user had open and restores the active one. A persisted library
 * whose file has since been deleted or moved is dropped at startup with a warning, mirroring
 * {@code org.rbxslicer.project.manager.ProjectManager#restore()}.
 *
 * <p>There is deliberately no merged cross-library view — {@link ModelOrigin#BUNDLED}/
 * {@link ModelOrigin#USER}, model listing, and model ids are all scoped to one {@link ModelLibrary}
 * (two open libraries may legitimately contain a model with the same id). Callers work through
 * {@link #getLibraries()} handles directly, or resolve a qualified reference via
 * {@link #findById(String, String)}.
 *
 * <p>Not thread-safe — expected to be called from a single thread (e.g. the JavaFX Application
 * Thread), matching {@link ModelLibrary}.
 */
@Singleton
public class ModelLibraryManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Default file name for a new user library, if the caller has no preference of its own. */
	public static final String DEFAULT_LIBRARY_FILENAME = "Model Library.rbxmlib";

	/** Category applied to every bundled sample model, so callers can distinguish shipped samples from user models. */
	public static final String BUNDLED_CATEGORY = "Sample";

	private final ModelLibraryRegistryStore store;
	private final ModelLibrary bundled;
	private final List<ModelLibrary> userLibraries = new ArrayList<>();

	private volatile List<ModelLibrary> librariesView;
	private String activeLibraryId;

	/** @param store where the open library set and active selection are persisted, or {@code null} to disable persistence */
	public ModelLibraryManager(ModelLibraryRegistryStore store)
	{
		this.store = store;
		this.bundled = ModelLibrary.openBundled();
		rebuildLibrariesView();
		restore();
	}

	/** Every open library: the bundled library first, then user libraries in the order they were opened. */
	public List<ModelLibrary> getLibraries()
	{
		return librariesView;
	}

	public ModelLibrary getBundledLibrary()
	{
		return bundled;
	}

	public Optional<ModelLibrary> findLibrary(String libraryId)
	{
		return librariesView.stream().filter(l -> l.getId().equals(libraryId)).findFirst();
	}

	/** The library {@link #addModel} targets, if one is set. */
	public Optional<ModelLibrary> getActiveLibrary()
	{
		return findUserLibrary(activeLibraryId);
	}

	/**
	 * Make the open, writable user library {@code libraryId} the active library.
	 *
	 * @return {@code true} if {@code libraryId} named an open, writable user library and it was
	 *         made active; {@code false} otherwise (unknown id, the bundled library, or a
	 *         read-only library) — the active selection is left unchanged
	 */
	public boolean setActiveLibrary(String libraryId)
	{
		Optional<ModelLibrary> library = findUserLibrary(libraryId);
		if (library.isEmpty() || !library.get().isWritable())
			return false;

		activeLibraryId = libraryId;
		persistActive();
		return true;
	}

	/**
	 * Open an existing user archive at {@code archiveFile}, adding it to the open set. Idempotent:
	 * re-opening an already-open path returns the existing handle. If no library is currently
	 * active and {@code archiveFile} turns out to be writable, it becomes the active library.
	 *
	 * @throws IllegalArgumentException if {@code archiveFile} is not an existing regular file
	 */
	public ModelLibrary openLibrary(Path archiveFile) throws IOException
	{
		if (archiveFile == null || !Files.isRegularFile(archiveFile))
			throw new IllegalArgumentException("archiveFile must be an existing regular file: " + archiveFile);

		Optional<ModelLibrary> existing = findUserLibrary(canonicalId(archiveFile));
		if (existing.isPresent())
			return existing.get();

		return register(ModelLibrary.openUser(archiveFile));
	}

	/**
	 * Create a new, empty user archive at {@code archiveFile} and open it, adding it to the open
	 * set. See {@link #openLibrary} for the active-library and persistence behaviour.
	 *
	 * @throws IllegalArgumentException if {@code archiveFile} already exists — use {@link #openLibrary}
	 */
	public ModelLibrary createLibrary(Path archiveFile) throws IOException
	{
		if (archiveFile == null)
			throw new IllegalArgumentException("archiveFile must not be null");
		if (Files.exists(archiveFile))
			throw new IllegalArgumentException("archiveFile already exists — use openLibrary: " + archiveFile);

		RbxmlibArchive.create(archiveFile);
		return register(ModelLibrary.openUser(archiveFile));
	}

	/**
	 * Remove {@code libraryId} from the open set and the persisted registry. The archive file on
	 * disk is never touched — this only stops the manager from reopening it next time. If the
	 * closed library was active, the manager falls back to the first remaining open, writable user
	 * library, or to no active library if none remains.
	 *
	 * @return {@code true} if {@code libraryId} named an open user library and it was closed;
	 *         {@code false} for an unknown id or the bundled library (which can't be closed)
	 */
	public boolean closeLibrary(String libraryId)
	{
		if (ModelLibrary.BUNDLED_ID.equals(libraryId))
			return false;

		boolean removed = userLibraries.removeIf(l -> l.getId().equals(libraryId));
		if (!removed)
			return false;

		rebuildLibrariesView();
		if (libraryId.equals(activeLibraryId))
			activeLibraryId = fallbackActiveLibraryId();

		persist();
		persistActive();
		return true;
	}

	/** Resolve {@code modelId} within {@code libraryId} specifically — model ids are unique per library, not globally. */
	public Optional<RbxModel> findById(String libraryId, String modelId)
	{
		return findLibrary(libraryId).flatMap(l -> l.findById(modelId));
	}

	/**
	 * Import {@code sourceFile} into the active library. See {@link ModelLibrary#addModel} for the
	 * accepted formats and companion-{@code .mtl} handling.
	 *
	 * @throws IllegalStateException if no library is currently active
	 */
	public RbxModel addModel(Path sourceFile, String description, List<String> categories) throws IOException
	{
		ModelLibrary active = getActiveLibrary()
				.orElseThrow(() -> new IllegalStateException("No active model library"));
		return active.addModel(sourceFile, description, categories);
	}

	/** Reload every open library (bundled and user) from disk, picking up any external changes. */
	public void reload()
	{
		bundled.reload();
		for (ModelLibrary library : userLibraries)
			library.reload();
	}

	private ModelLibrary register(ModelLibrary library)
	{
		userLibraries.add(library);
		rebuildLibrariesView();
		if (activeLibraryId == null && library.isWritable())
			activeLibraryId = library.getId();

		persist();
		persistActive();
		return library;
	}

	private Optional<ModelLibrary> findUserLibrary(String libraryId)
	{
		if (libraryId == null)
			return Optional.empty();
		return userLibraries.stream().filter(l -> l.getId().equals(libraryId)).findFirst();
	}

	private void rebuildLibrariesView()
	{
		List<ModelLibrary> built = new ArrayList<>();
		built.add(bundled);
		built.addAll(userLibraries);
		this.librariesView = Collections.unmodifiableList(built);
	}

	private String fallbackActiveLibraryId()
	{
		return userLibraries.stream()
				.filter(ModelLibrary::isWritable)
				.map(ModelLibrary::getId)
				.findFirst()
				.orElse(null);
	}

	private void restore()
	{
		if (store == null)
			return;

		boolean droppedAny = false;
		for (PersistedLibraryRef ref : store.load())
		{
			Path path = Path.of(ref.getPath());
			if (!Files.isRegularFile(path))
			{
				LOGGER.warn("Skipping persisted model library — file no longer exists: {}", path);
				droppedAny = true;
				continue;
			}
			userLibraries.add(ModelLibrary.openUser(path));
		}
		rebuildLibrariesView();

		String activePath = store.loadActiveLibraryPath();
		Optional<ModelLibrary> active = findUserLibrary(activePath);
		activeLibraryId = active.isPresent() && active.get().isWritable() ? active.get().getId() : fallbackActiveLibraryId();

		if (droppedAny)
			persist();
		persistActive();
	}

	private void persist()
	{
		if (store == null)
			return;

		List<PersistedLibraryRef> refs = userLibraries.stream()
				.map(l -> new PersistedLibraryRef(l.getPath().toString(), l.getDisplayName()))
				.toList();
		store.save(refs);
	}

	private void persistActive()
	{
		if (store == null)
			return;

		store.saveActiveLibraryPath(activeLibraryId);
	}

	private static String canonicalId(Path path)
	{
		return path.toAbsolutePath().normalize().toString();
	}
}
