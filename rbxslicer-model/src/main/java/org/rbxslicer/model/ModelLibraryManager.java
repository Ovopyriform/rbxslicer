package org.rbxslicer.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Owns the open set of {@link ModelLibrary} archives: the read-only bundled sample libraries (the
 * main library plus the curated sunglasses/packing-clips/money-box/cookie-cutter libraries — see
 * {@link ModelLibrary#openAllBundled(java.util.function.Predicate)}), plus zero or more user
 * libraries opened from paths of the user's choosing. One open user library is the
 * <em>active</em> library — the target of {@link #addModel} — switched via {@link #setActiveLibrary}.
 *
 * <p>Each bundled library loads by default, but the user can eject one via {@link #closeLibrary}
 * just like a user library; doing so persists a per-library "don't reopen this one" preference
 * (via the same {@link ModelLibraryRegistryStore}, {@link ModelLibraryRegistryStore#isBundledLibraryEnabled}/
 * {@link ModelLibraryRegistryStore#setBundledLibraryEnabled}) so it stays closed across a relaunch
 * too, unlike a user library's registry entry there is no per-bundled-library re-enable operation
 * on this class — that preference is expected to be flipped back directly in the store.
 *
 * <p>The open set and the active selection are persisted via the injected
 * {@link ModelLibraryRegistryStore} ({@code null} disables persistence, matching the
 * {@code MaterialLibraryManager(null)}-style convention elsewhere in this reactor) so a relaunch
 * reopens whatever libraries the user had open and restores the active one. A persisted library
 * whose file has since been deleted or moved is dropped at startup with a warning, mirroring
 * {@code org.rbxslicer.project.manager.ProjectManager#restore()}.
 *
 * <p>Per-user favourites — {@link #isFavourite}/{@link #setFavourite}/{@link #getFavourites} — are
 * persisted separately via the injected {@link ModelFavouritesStore} ({@code null} disables that
 * persistence the same way). A favourite is kept across closing and reopening its library (it is
 * not archive content, so closing doesn't touch it), but pruned at {@link #restore()} if the
 * library it belongs to is being dropped because its file is gone.
 *
 * <p>There is deliberately no merged cross-library view — {@link ModelOrigin#BUNDLED}/
 * {@link ModelOrigin#USER}, model listing, and model ids are all scoped to one {@link ModelLibrary}
 * (two open libraries may legitimately contain a model with the same id). Callers work through
 * {@link #getLibraries()} handles directly, or resolve a qualified reference via
 * {@link #findById(String, String)}.
 *
 * <p>Not thread-safe — expected to be called from a single thread (e.g. the JavaFX Application
 * Thread), matching {@link ModelLibrary}.
 *
 * <p>If constructed with a non-null user directory, a default writable library ("My Models",
 * see {@link #DEFAULT_USER_LIBRARY_FILENAME}) is created and opened there on first run, so a
 * fresh install has somewhere to import models into rather than only the read-only bundled
 * libraries — see {@link #ensureDefaultUserLibrary()}.
 */
public class ModelLibraryManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Default file name for a new user library, if the caller has no preference of its own. */
	public static final String DEFAULT_LIBRARY_FILENAME = "Model Library.rbxmlib";

	/** File name of the default user library auto-created in the user directory on first run. */
	public static final String DEFAULT_USER_LIBRARY_FILENAME = "My Models.rbxmlib";

	/** Library-level name stamped into the auto-created default user library. */
	public static final String DEFAULT_USER_LIBRARY_NAME = "My Models";

	/** Category applied to every bundled sample model, so callers can distinguish shipped samples from user models. */
	public static final String BUNDLED_CATEGORY = "Sample";

	private final Path userDirectory;
	private final ModelLibraryRegistryStore store;
	private final ModelFavouritesStore favouritesStore;
	private final List<ModelLibrary> bundledLibraries;
	private final List<ModelLibrary> userLibraries = new ArrayList<>();
	private final Set<FavouriteRef> favourites = new LinkedHashSet<>();

	private volatile List<ModelLibrary> librariesView;
	private String activeLibraryId;

	/**
	 * No user directory — the default "My Models" library is not bootstrapped. See
	 * {@link #ModelLibraryManager(Path, ModelLibraryRegistryStore, ModelFavouritesStore)}.
	 *
	 * @param store           where the open library set and active selection are persisted, or
	 *                        {@code null} to disable persistence
	 * @param favouritesStore where favourites are persisted, or {@code null} to disable persistence
	 */
	public ModelLibraryManager(ModelLibraryRegistryStore store, ModelFavouritesStore favouritesStore)
	{
		this(null, store, favouritesStore);
	}

	/**
	 * @param userDirectory   where the default "My Models" library is created/opened on first
	 *                        run (see {@link #ensureDefaultUserLibrary()}), or {@code null} to
	 *                        disable that bootstrap
	 * @param store           where the open library set and active selection are persisted, or
	 *                        {@code null} to disable persistence
	 * @param favouritesStore where favourites are persisted, or {@code null} to disable persistence
	 */
	public ModelLibraryManager(Path userDirectory, ModelLibraryRegistryStore store, ModelFavouritesStore favouritesStore)
	{
		this.userDirectory = userDirectory == null ? null : userDirectory.toAbsolutePath().normalize();
		this.store = store;
		this.favouritesStore = favouritesStore;
		this.bundledLibraries = new ArrayList<>(ModelLibrary.openAllBundled(this::isBundledLibraryEnabled));
		rebuildLibrariesView();
		restore();
		ensureDefaultUserLibrary();
	}

	/** {@code true} unless the store has a persisted "ejected" preference for {@code bundledId}. */
	private boolean isBundledLibraryEnabled(String bundledId)
	{
		return store == null || store.isBundledLibraryEnabled(bundledId);
	}

	/** Every open library: every bundled library first (main library first among those), then user libraries in the order they were opened. */
	public List<ModelLibrary> getLibraries()
	{
		return librariesView;
	}

	/**
	 * The main bundled sample library ({@link ModelLibrary#BUNDLED_ID}), or {@code null} if the
	 * user has ejected it (see {@link #closeLibrary}) — see {@link #getBundledLibraries()} for the
	 * full (possibly reduced) bundled set.
	 */
	public ModelLibrary getBundledLibrary()
	{
		return findBundledLibrary(ModelLibrary.BUNDLED_ID).orElse(null);
	}

	/** Every currently open, read-only bundled library, main library first — a bundled library the
	 *  user has ejected (see {@link #closeLibrary}) is absent until it's re-enabled and the app relaunched. */
	public List<ModelLibrary> getBundledLibraries()
	{
		return Collections.unmodifiableList(bundledLibraries);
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
	 *         made active; {@code false} otherwise (unknown id, a bundled library, or a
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
	 * @param archiveFile the {@code .rbxmlib} file to open
	 * @return the newly opened (or already-open) library handle
	 * @throws IllegalArgumentException if {@code archiveFile} is not an existing regular file
	 */
	public ModelLibrary openLibrary(Path archiveFile) throws IOException
	{
		if (archiveFile == null || !Files.isRegularFile(archiveFile))
			throw new IllegalArgumentException("archiveFile must be an existing regular file: " + archiveFile);

		Optional<ModelLibrary> existing = findUserLibraryByPath(archiveFile);
		if (existing.isPresent())
			return existing.get();

		return register(ModelLibrary.openUser(archiveFile));
	}

	/**
	 * Create a new, empty user archive at {@code archiveFile} with no library-level name/description
	 * set. See {@link #createLibrary(Path, String, String)}.
	 *
	 * @throws IllegalArgumentException if {@code archiveFile} already exists — use {@link #openLibrary}
	 */
	public ModelLibrary createLibrary(Path archiveFile) throws IOException
	{
		return createLibrary(archiveFile, null, null);
	}

	/**
	 * Create a new, empty user archive at {@code archiveFile}, carrying {@code name}/
	 * {@code description} as its library-level metadata, and open it, adding it to the open set.
	 * See {@link #openLibrary} for the active-library and persistence behaviour.
	 *
	 * @throws IllegalArgumentException if {@code archiveFile} already exists — use {@link #openLibrary}
	 */
	public ModelLibrary createLibrary(Path archiveFile, String name, String description) throws IOException
	{
		if (archiveFile == null)
			throw new IllegalArgumentException("archiveFile must not be null");
		if (Files.exists(archiveFile))
			throw new IllegalArgumentException("archiveFile already exists — use openLibrary: " + archiveFile);

		RbxmlibArchive.create(archiveFile, name, description);
		return register(ModelLibrary.openUser(archiveFile));
	}

	/**
	 * Remove {@code libraryId} from the open set. For a user library, this also drops it from the
	 * persisted registry — the archive file on disk is never touched, this only stops the manager
	 * from reopening it next time — and if it was active, the manager falls back to the first
	 * remaining open, writable user library, or to no active library if none remains.
	 *
	 * <p>For a bundled library, ejecting it persists an "opt out" preference (see
	 * {@link ModelLibraryRegistryStore#setBundledLibraryEnabled}) so {@link ModelLibrary#openAllBundled}
	 * skips it on the next relaunch too; it stays un-openable and un-closeable again this session
	 * regardless (there is no "reopen a specific bundled library" operation — re-enabling it is a
	 * preference change that takes effect on the next launch).
	 *
	 * @return {@code true} if {@code libraryId} named an open library (user or bundled) and it was
	 *         closed; {@code false} for an unknown or already-closed id
	 */
	public boolean closeLibrary(String libraryId)
	{
		if (isBundledId(libraryId))
		{
			boolean removed = bundledLibraries.removeIf(l -> l.getId().equals(libraryId));
			if (!removed)
				return false;

			rebuildLibrariesView();
			if (store != null)
				store.setBundledLibraryEnabled(libraryId, false);
			return true;
		}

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

	/** Whether {@code (libraryId, modelId)} is currently favourited. */
	public boolean isFavourite(String libraryId, String modelId)
	{
		return favourites.contains(new FavouriteRef(libraryId, modelId));
	}

	/**
	 * Favourite or unfavourite {@code (libraryId, modelId)}.
	 *
	 * @return {@code true} if this call changed the favourited state — favouriting a model that
	 *         doesn't resolve via {@link #findById(String, String)} is refused (returns
	 *         {@code false}) rather than storing a dead reference; unfavouriting never validates
	 */
	public boolean setFavourite(String libraryId, String modelId, boolean favourite)
	{
		FavouriteRef ref = new FavouriteRef(libraryId, modelId);
		boolean changed;
		if (favourite)
		{
			changed = findById(libraryId, modelId).isPresent() && favourites.add(ref);
		}
		else
		{
			changed = favourites.remove(ref);
		}

		if (changed)
			persistFavourites();
		return changed;
	}

	/** Every current favourite, in insertion order. */
	public List<FavouriteRef> getFavourites()
	{
		return List.copyOf(favourites);
	}

	/** Every current favourite resolved against its (open) library; a favourite whose library is closed is skipped. */
	public List<RbxModel> getFavouriteModels()
	{
		return favourites.stream()
				.map(ref -> findById(ref.getLibraryId(), ref.getModelId()))
				.flatMap(Optional::stream)
				.toList();
	}

	/** Reload every open library (bundled and user) from disk, picking up any external changes. */
	public void reload()
	{
		for (ModelLibrary library : bundledLibraries)
			library.reload();
		for (ModelLibrary library : userLibraries)
			library.reload();
	}

	/**
	 * Add {@code library} to the open set, resolving a {@code libraryId} collision against an
	 * already-open library first (e.g. the user copied a {@code .rbxmlib} file — both copies carry
	 * the same minted id). A writable newcomer is re-minted a fresh id; a read-only one falls back
	 * to its path id instead, since it can't be backfilled. Either way the collision is logged —
	 * this is expected to be rare.
	 */
	private ModelLibrary register(ModelLibrary library)
	{
		library = addToOpenSet(library);
		rebuildLibrariesView();
		if (activeLibraryId == null && library.isWritable())
			activeLibraryId = library.getId();

		persist();
		persistActive();
		return library;
	}

	/**
	 * Add {@code library} to {@link #userLibraries}, resolving a {@code libraryId} collision
	 * against an already-open library first — see {@link #register}. Shared by {@link #register}
	 * and {@link #restore()} so a library reopened at startup goes through the same collision
	 * check as one opened live; neither {@link #rebuildLibrariesView()} nor persistence is done
	 * here, since {@link #restore()} batches both across the whole persisted set.
	 *
	 * @return {@code library}, or its re-identified replacement if its id collided
	 */
	private ModelLibrary addToOpenSet(ModelLibrary library)
	{
		if (findUserLibrary(library.getId()).isPresent())
		{
			LOGGER.warn("Model library id collision - another open library already uses id {}: {}",
					library.getId(), library.getPath());
			library = reidentify(library);
		}

		userLibraries.add(library);
		return library;
	}

	/**
	 * Re-mint a fresh {@code libraryId} for a writable colliding library and reopen it; a read-only
	 * one can't be backfilled, so it falls back to its path as id instead
	 * ({@link ModelLibrary#openUserWithPathId}).
	 */
	private ModelLibrary reidentify(ModelLibrary library)
	{
		if (!library.isWritable())
			return ModelLibrary.openUserWithPathId(library.getPath(), false);

		try
		{
			RbxmlibArchive.setLibraryId(library.getPath(), UUID.randomUUID().toString());
			return ModelLibrary.openUser(library.getPath());
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to re-mint colliding model library id - falling back to its path as id: {}", library.getPath(), e);
			return ModelLibrary.openUserWithPathId(library.getPath(), false);
		}
	}

	private Optional<ModelLibrary> findUserLibrary(String libraryId)
	{
		if (libraryId == null)
			return Optional.empty();
		return userLibraries.stream().filter(l -> l.getId().equals(libraryId)).findFirst();
	}

	private Optional<ModelLibrary> findUserLibraryByPath(Path archiveFile)
	{
		String canonical = canonicalId(archiveFile);
		return userLibraries.stream().filter(l -> canonicalId(l.getPath()).equals(canonical)).findFirst();
	}

	private void rebuildLibrariesView()
	{
		List<ModelLibrary> built = new ArrayList<>();
		built.addAll(bundledLibraries);
		built.addAll(userLibraries);
		this.librariesView = Collections.unmodifiableList(built);
	}

	private boolean isBundledId(String libraryId)
	{
		return bundledLibraries.stream().anyMatch(l -> l.getId().equals(libraryId));
	}

	private Optional<ModelLibrary> findBundledLibrary(String libraryId)
	{
		return bundledLibraries.stream().filter(l -> l.getId().equals(libraryId)).findFirst();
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
		Set<String> droppedLibraryIds = new LinkedHashSet<>();

		if (store != null)
		{
			boolean droppedAny = false;
			for (PersistedLibraryRef ref : store.load())
			{
				Path path;
				try
				{
					path = Path.of(ref.getPath());
				}
				catch (RuntimeException e)
				{
					LOGGER.warn("Skipping persisted model library - invalid path: {}", ref.getPath(), e);
					droppedAny = true;
					if (ref.getLibraryId() != null)
						droppedLibraryIds.add(ref.getLibraryId());
					continue;
				}
				if (!Files.isRegularFile(path))
				{
					LOGGER.warn("Skipping persisted model library - file no longer exists: {}", path);
					droppedAny = true;
					if (ref.getLibraryId() != null)
						droppedLibraryIds.add(ref.getLibraryId());
					continue;
				}
				addToOpenSet(ModelLibrary.openUser(path));
			}
			rebuildLibrariesView();

			String activeId = store.loadActiveLibraryId();
			Optional<ModelLibrary> active = findUserLibrary(activeId);
			activeLibraryId = active.isPresent() && active.get().isWritable() ? active.get().getId() : fallbackActiveLibraryId();

			if (droppedAny)
				persist();
			persistActive();
		}

		if (favouritesStore != null)
		{
			List<FavouriteRef> loaded = favouritesStore.load();
			boolean prunedAny = false;
			for (FavouriteRef ref : loaded)
			{
				if (droppedLibraryIds.contains(ref.getLibraryId()))
					prunedAny = true;
				else
					favourites.add(ref);
			}
			if (prunedAny)
				persistFavourites();
		}
	}

	private void persist()
	{
		if (store == null)
			return;

		List<PersistedLibraryRef> refs = userLibraries.stream()
				.map(l -> new PersistedLibraryRef(l.getPath().toString(), l.getDisplayName(), l.getId()))
				.toList();
		store.save(refs);
	}

	private void persistActive()
	{
		if (store == null)
			return;

		store.saveActiveLibraryId(activeLibraryId);
	}

	private void persistFavourites()
	{
		if (favouritesStore == null)
			return;

		favouritesStore.save(List.copyOf(favourites));
	}

	private static String canonicalId(Path path)
	{
		return path.toAbsolutePath().normalize().toString();
	}

	/**
	 * Create and open the default "My Models" library at
	 * {@code <userDirectory>/}{@value #DEFAULT_USER_LIBRARY_FILENAME} if it isn't there yet, so a
	 * fresh install has a writable library to import into rather than only the read-only bundled
	 * ones.
	 *
	 * <p>Existence of the file is the only gate: once created, whether it is open (and whether it
	 * is active) is decided by the persisted registry, exactly like any other user library —
	 * closing it keeps it closed across relaunches. Deleting the file re-creates it on the next
	 * launch.
	 *
	 * <p>A failure here is logged, not thrown — a missing default library must not stop the
	 * manager (and therefore the application) from starting.
	 */
	private void ensureDefaultUserLibrary()
	{
		if (userDirectory == null)
			return;

		Path defaultLibrary = userDirectory.resolve(DEFAULT_USER_LIBRARY_FILENAME);
		if (Files.exists(defaultLibrary))
			return;

		try
		{
			createLibrary(defaultLibrary, DEFAULT_USER_LIBRARY_NAME, null);
			LOGGER.info("Created default model library: {}", defaultLibrary);
		}
		catch (IOException | RuntimeException e)
		{
			LOGGER.warn("Failed to create the default model library: {}", defaultLibrary, e);
		}
	}
}
