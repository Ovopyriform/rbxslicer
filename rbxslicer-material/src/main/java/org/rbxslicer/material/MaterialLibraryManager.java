package org.rbxslicer.material;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Loads the bundled default material set (classpath resources under {@code /materials},
 * migrated from the legacy {@code .roboxfilament} catalog) and, optionally, user-saved
 * {@code .rbxmaterial} files from a user directory on disk.
 *
 * <p>A user file whose id matches a bundled default shadows it in the effective library
 * ({@link MaterialOrigin#OVERRIDDEN}); a user file with no matching default is appended
 * ({@link MaterialOrigin#USER}). Deleting the override file restores the bundled default.
 * The bundled set is loaded once at construction; the effective view is rebuilt whenever the
 * user directory is mutated via this manager, or explicitly via {@link #reload()}.
 *
 * <p>Not thread-safe for concurrent writers — {@link #saveUserMaterial}, {@link #deleteUserMaterial}
 * and {@link #reload()} are expected to be called from a single thread (e.g. the JavaFX
 * Application Thread); the effective view is published via a volatile swap so readers on other
 * threads always see a consistent snapshot.
 *
 * <p>Also tracks a per-user set of favourited material ids — {@link #isFavourite}/
 * {@link #setFavourite}/{@link #getFavourites}/{@link #getFavouriteMaterials} — persisted via the
 * injected {@link MaterialFavouritesStore} ({@code null} keeps them in memory only, for this
 * manager's lifetime). A favourite is a bare id, not a qualified reference as in
 * {@code rbxslicer-model}, because a material id is global across DEFAULT/OVERRIDDEN/USER and
 * survives a save-override-then-reset round trip unchanged (see {@link #rebuild()}). It is dropped
 * only when {@link #deleteUserMaterial} makes the id vanish outright — not, unlike
 * {@code rbxslicer-model}'s registry-backed pruning, at load: this manager has no library registry
 * to compare against, and a manager constructed with a {@code null} or different user directory
 * (as several consumers' tests do) must not have that treated as every user favourite disappearing.
 */
public class MaterialLibraryManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String BUNDLED_INDEX = "/materials/index.json";
	private static final String BUNDLED_MATERIAL_PATH = "/materials/";
	private static final String USER_MATERIAL_EXTENSION = ".rbxmaterial";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper();

	// Generic starting values for {@link #newMaterial} — conservative, tuneable-afterward
	// defaults, not a recommendation for any particular material type.
	private static final float NEW_MATERIAL_DIAMETER_MM = 1.75f;
	private static final float NEW_MATERIAL_MULTIPLIER = 1.0f;
	private static final int NEW_MATERIAL_AMBIENT_C = 40;
	private static final int NEW_MATERIAL_FIRST_LAYER_BED_C = 60;
	private static final int NEW_MATERIAL_BED_C = 55;
	private static final int NEW_MATERIAL_FIRST_LAYER_NOZZLE_C = 205;
	private static final int NEW_MATERIAL_NOZZLE_C = 200;
	private static final float NEW_MATERIAL_COST_GBP_PER_KG = 0f;
	private static final int NEW_MATERIAL_LENGTH_M = 240;
	private static final String NEW_MATERIAL_COLOUR_HEX = "000000";

	private final Path userMaterialDirectory;
	private final MaterialFavouritesStore favouritesStore;
	private final List<RbxMaterial> bundledDefaults;
	private final Map<String, RbxMaterial> defaultsById;

	private volatile List<MaterialEntry> entries;
	private volatile Map<String, MaterialEntry> entriesById;

	/** Copy-on-write, published volatile like {@link #entries}/{@link #entriesById} — see this class's thread-safety note. */
	private volatile Set<String> favourites = Set.of();

	/**
	 * @param userMaterialDirectory directory to scan for user-saved {@code .rbxmaterial} files,
	 *                              or {@code null} to load only the bundled default set
	 * @see #MaterialLibraryManager(Path, MaterialFavouritesStore) to also persist favourites
	 */
	public MaterialLibraryManager(Path userMaterialDirectory)
	{
		this(userMaterialDirectory, null);
	}

	/**
	 * @param userMaterialDirectory directory to scan for user-saved {@code .rbxmaterial} files,
	 *                              or {@code null} to load only the bundled default set
	 * @param favouritesStore       where per-user favourites are persisted, or {@code null} to keep
	 *                              them in memory only for this manager's lifetime
	 */
	public MaterialLibraryManager(Path userMaterialDirectory, MaterialFavouritesStore favouritesStore)
	{
		this.userMaterialDirectory = userMaterialDirectory == null
			? null : userMaterialDirectory.toAbsolutePath().normalize();
		this.favouritesStore = favouritesStore;
		this.bundledDefaults = List.copyOf(loadBundledDefaults());

		Map<String, RbxMaterial> byId = new LinkedHashMap<>();
		for (RbxMaterial def : bundledDefaults)
			byId.put(def.getId(), def);
		this.defaultsById = Collections.unmodifiableMap(byId);

		rebuild();
		restoreFavourites();
	}

	/** All effective materials: bundled defaults (overrides replacing them in place) followed by user-only materials. */
	public List<RbxMaterial> getMaterials()
	{
		return entries.stream().map(MaterialEntry::getMaterial).toList();
	}

	/** All effective materials paired with their {@link MaterialOrigin}. */
	public List<MaterialEntry> getEntries()
	{
		return entries;
	}

	public Optional<RbxMaterial> findById(String id)
	{
		MaterialEntry entry = entriesById.get(id);
		return entry == null ? Optional.empty() : Optional.of(entry.getMaterial());
	}

	public Optional<MaterialEntry> findEntryById(String id)
	{
		return Optional.ofNullable(entriesById.get(id));
	}

	/** How {@code id} is currently classified in the effective library, or {@code null} if unknown. */
	public MaterialOrigin classify(String id)
	{
		MaterialEntry entry = entriesById.get(id);
		return entry == null ? null : entry.getOrigin();
	}

	public boolean isOverridden(String id)
	{
		return classify(id) == MaterialOrigin.OVERRIDDEN;
	}

	/**
	 * Whether a user file already backs this material, derived from its load source (a bundled
	 * default is not; a user override or user-only material is) rather than any convention in
	 * the id itself. For a material not currently in the effective library, it is considered
	 * mutable unless its id collides with a bundled default's.
	 *
	 * <p>This does <b>not</b> mean a {@link MaterialOrigin#DEFAULT} entry can't be edited —
	 * editing one is exactly how an override gets created. It answers "does a user file already
	 * exist for this id", which is a different question from "may this be edited"; a caller
	 * gating an edit affordance on this flag would make Base materials uneditable, which is not
	 * this library's contract.
	 */
	public boolean isMutable(RbxMaterial material)
	{
		if (material == null || material.getId() == null)
			return false;

		MaterialEntry entry = entriesById.get(material.getId());
		if (entry != null)
			return entry.isMutable();

		return !defaultsById.containsKey(material.getId());
	}

	/**
	 * Save a material as a user {@code .rbxmaterial} file in the user material directory. If
	 * {@code material}'s id matches a bundled default, this overrides (shadows) that default;
	 * otherwise it is a new user-only material. The id is used verbatim as the filename — this
	 * method never rewrites it.
	 *
	 * @throws IllegalStateException   if this manager was constructed without a user directory
	 * @throws IllegalArgumentException if {@code material}'s id differs only by case from an id
	 *                                   already in the effective library — on a case-insensitive
	 *                                   filesystem (macOS APFS default, Windows) both would resolve
	 *                                   to the same file on disk despite being distinct in-memory ids
	 */
	public void saveUserMaterial(RbxMaterial material) throws IOException
	{
		if (userMaterialDirectory == null)
			throw new IllegalStateException("No user material directory configured");

		verifyIdCaseDistinct(material.getId());
		Path target = resolveUserMaterialPath(material.getId());
		Files.createDirectories(userMaterialDirectory);
		RbxMaterialCodec.write(material, target);
		rebuild();
	}

	/**
	 * Guards against two ids that differ only by case aliasing to the same file on a
	 * case-insensitive filesystem — every in-memory lookup ({@link #entriesById}) is
	 * case-sensitive and would otherwise let a second save silently overwrite an unrelated
	 * material's file. Saving over the same id verbatim (an override or a re-save) is not a
	 * collision.
	 *
	 * @throws IllegalArgumentException if {@code id} collides case-insensitively with a
	 *                                   different id already in the effective library
	 */
	private void verifyIdCaseDistinct(String id)
	{
		for (String existing : entriesById.keySet())
		{
			if (!existing.equals(id) && existing.equalsIgnoreCase(id))
				throw new IllegalArgumentException(
						"Material id '" + id + "' collides case-insensitively with existing id '" + existing + "'");
		}
	}

	/**
	 * Delete the user {@code .rbxmaterial} file for {@code id}, if any. If it was overriding a
	 * bundled default, that default re-surfaces in the effective library; if it was a user-only
	 * material, it is removed entirely.
	 *
	 * @return {@code true} if a file was deleted, {@code false} if none existed
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public boolean deleteUserMaterial(String id) throws IOException
	{
		if (userMaterialDirectory == null)
			throw new IllegalStateException("No user material directory configured");

		Path target = resolveUserMaterialPath(id);
		boolean removed = Files.deleteIfExists(target);
		if (removed)
		{
			rebuild();
			pruneFavouriteIfVanished(id);
		}
		return removed;
	}

	/** Whether {@code id} is currently favourited. */
	public boolean isFavourite(String id)
	{
		return favourites.contains(id);
	}

	/**
	 * Favourite or unfavourite {@code id}.
	 *
	 * <p>Unlike {@code rbxslicer-model}'s equivalent, a material id is global — it needs no
	 * qualifying library id, and it survives a {@code DEFAULT} → {@code OVERRIDDEN} → {@code DEFAULT}
	 * round trip unchanged, so saving an override and later resetting it never disturbs a favourite.
	 *
	 * @return {@code true} if this call changed the favourited state — favouriting a material that
	 *         doesn't resolve via {@link #findById(String)} is refused (returns {@code false})
	 *         rather than storing a dead reference; unfavouriting never validates
	 */
	public boolean setFavourite(String id, boolean favourite)
	{
		Set<String> updated = new LinkedHashSet<>(favourites);
		boolean changed = favourite
				? findById(id).isPresent() && updated.add(id)
				: updated.remove(id);

		if (changed)
		{
			this.favourites = Collections.unmodifiableSet(updated);
			persistFavourites();
		}
		return changed;
	}

	/**
	 * Every current favourite id. Order matches insertion order within this manager's lifetime
	 * (favourite/unfavourite calls preserve it), except immediately after construction: the order
	 * returned by the injected {@link MaterialFavouritesStore#load()} depends on that store's own
	 * enumeration order, which {@code java.util.prefs.Preferences} (see
	 * {@link PreferencesMaterialFavouritesStore}) does not guarantee to match the order favourites
	 * were originally saved in.
	 */
	public List<String> getFavourites()
	{
		return List.copyOf(favourites);
	}

	/**
	 * Every current favourite resolved against the effective library; a favourite whose id no
	 * longer resolves is skipped rather than dropped, so it comes back if the material does (see
	 * {@link #restoreFavourites()}).
	 */
	public List<RbxMaterial> getFavouriteMaterials()
	{
		return favourites.stream()
				.map(this::findById)
				.flatMap(Optional::stream)
				.toList();
	}

	/**
	 * Resolves {@code id} to a path inside {@link #userMaterialDirectory}, rejecting an id that
	 * would escape it (e.g. containing {@code ..} or a path separator). Defence in depth: this
	 * is public API in a shared library with callers beyond the one bridge command that
	 * currently validates ids before they arrive here.
	 *
	 * <p>Case-collision protection ({@code verifyIdCaseDistinct}) is enforced by
	 * {@link #saveUserMaterial}, the one public caller that creates new on-disk ids — this method
	 * only maps an already-accepted id to its path.
	 *
	 * @throws IllegalArgumentException if {@code id} escapes the user material directory
	 */
	private Path resolveUserMaterialPath(String id)
	{
		Path target = userMaterialDirectory.resolve(id + USER_MATERIAL_EXTENSION).normalize();
		if (!target.getParent().equals(userMaterialDirectory))
			throw new IllegalArgumentException("Material id escapes the user material directory: " + id);
		return target;
	}

	/** Re-scan the user material directory and rebuild the effective view, picking up any external changes. */
	public void reload()
	{
		rebuild();
	}

	/**
	 * Duplicate {@code source} into a new user material with a freshly minted, unique id and a
	 * " (Copy)" name suffix, save it, and return it. The new id never matches the source's or
	 * any existing material's, so the copy is a {@link MaterialOrigin#USER} entry and does not
	 * shadow {@code source}.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public RbxMaterial copyMaterial(RbxMaterial source) throws IOException
	{
		if (userMaterialDirectory == null)
			throw new IllegalStateException("No user material directory configured");
		if (source == null)
			throw new IllegalArgumentException("source must not be null");

		RbxMaterial copy = source.copy(generateUniqueUserId(), source.getName() + " (Copy)");
		saveUserMaterial(copy);
		return copy;
	}

	/**
	 * Builds a brand-new material of {@code type} with a freshly minted, unique user id, starting
	 * entirely at a conservative generic default — a blank name, black colour, and every other
	 * field intended to be tuned by the caller afterward, the same way {@link #copyMaterial} hands
	 * back a starting point rather than a finished material. Deliberately does not try to infer
	 * better starting temperatures from {@code type}: only a minority of {@link MaterialType}
	 * values have a bundled material to draw such defaults from, and a per-type template that only
	 * sometimes applies would be a worse contract than one predictable default for every type.
	 *
	 * <p>Unlike {@link #copyMaterial}, this does <b>not</b> persist the result — id generation is
	 * this library's job, but the caller (typically a UI-facing layer with its own validation
	 * rules for user-entered fields) is expected to apply its own field values (e.g. via a merge
	 * like an edit's patch) and validate the result before calling {@link #saveUserMaterial}
	 * itself, mirroring how an edit is validated before its own save.
	 *
	 * @throws IllegalArgumentException if {@code type} is {@code null}
	 */
	public RbxMaterial newMaterial(MaterialType type)
	{
		if (type == null)
			throw new IllegalArgumentException("type must not be null");

		return new RbxMaterial(generateUniqueUserId(), "", type, "", "",
				NEW_MATERIAL_DIAMETER_MM, NEW_MATERIAL_MULTIPLIER, NEW_MATERIAL_MULTIPLIER,
				NEW_MATERIAL_AMBIENT_C, NEW_MATERIAL_FIRST_LAYER_BED_C, NEW_MATERIAL_BED_C,
				NEW_MATERIAL_FIRST_LAYER_NOZZLE_C, NEW_MATERIAL_NOZZLE_C,
				NEW_MATERIAL_COLOUR_HEX, NEW_MATERIAL_COST_GBP_PER_KG, NEW_MATERIAL_LENGTH_M, false);
	}

	private String generateUniqueUserId()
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
		return "U" + hex.substring(0, 15);
	}

	/**
	 * Parse a legacy {@code .roboxfilament} file into an {@link RbxMaterial} without adding it
	 * to this manager's loaded set.
	 */
	public RbxMaterial importLegacy(Path legacyFile) throws IOException
	{
		return LegacyRoboxFilamentReader.read(legacyFile);
	}

	/**
	 * Loads persisted favourites verbatim — deliberately without validating each id against the
	 * effective library. Unlike {@code rbxslicer-model}'s {@code restore()}, which prunes
	 * favourites belonging to a library it is dropping, this manager's effective view depends
	 * entirely on which user directory it was constructed with: a manager built with {@code null}
	 * (bundled defaults only, as several consumers' tests do) or pointed at a different user
	 * directory would otherwise have every user material's favourite silently destroyed. An
	 * unresolvable favourite is inert — {@link #getFavouriteMaterials()} skips it — and the one
	 * place an id can permanently vanish, {@link #deleteUserMaterial(String)}, prunes it explicitly.
	 */
	private void restoreFavourites()
	{
		if (favouritesStore == null)
			return;

		this.favourites = Collections.unmodifiableSet(new LinkedHashSet<>(favouritesStore.load()));
	}

	private void persistFavourites()
	{
		if (favouritesStore == null)
			return;

		favouritesStore.save(List.copyOf(favourites));
	}

	/**
	 * Drops {@code id}'s favourite if deleting its user file made the id disappear entirely — i.e.
	 * it was a {@link MaterialOrigin#USER} material. Deleting an {@link MaterialOrigin#OVERRIDDEN}
	 * material's file only resurfaces the bundled default under the same id, which is still a real
	 * material, so the favourite is left alone. Must be called after {@link #rebuild()}.
	 */
	private void pruneFavouriteIfVanished(String id)
	{
		if (findById(id).isPresent())
			return;

		setFavourite(id, false);
	}

	private void rebuild()
	{
		Map<String, RbxMaterial> userById = loadUserMaterialsById();

		List<MaterialEntry> built = new ArrayList<>();
		Map<String, MaterialEntry> byId = new LinkedHashMap<>();

		for (RbxMaterial def : bundledDefaults)
		{
			RbxMaterial override = userById.get(def.getId());
			MaterialEntry entry = override != null
					? new MaterialEntry(override, MaterialOrigin.OVERRIDDEN, def)
					: new MaterialEntry(def, MaterialOrigin.DEFAULT);
			built.add(entry);
			byId.put(def.getId(), entry);
		}

		userById.entrySet().stream()
				.filter(e -> !defaultsById.containsKey(e.getKey()))
				.sorted(Map.Entry.comparingByKey())
				.forEach(e ->
				{
					MaterialEntry entry = new MaterialEntry(e.getValue(), MaterialOrigin.USER);
					built.add(entry);
					byId.put(e.getKey(), entry);
				});

		this.entries = Collections.unmodifiableList(built);
		this.entriesById = Collections.unmodifiableMap(byId);
	}

	private List<RbxMaterial> loadBundledDefaults()
	{
		List<String> fileNames;
		try (InputStream indexStream = MaterialLibraryManager.class.getResourceAsStream(BUNDLED_INDEX))
		{
			if (indexStream == null)
			{
				LOGGER.warn("Bundled material index not found on classpath: {}", BUNDLED_INDEX);
				return List.of();
			}
			fileNames = INDEX_MAPPER.readValue(indexStream, INDEX_MAPPER.getTypeFactory()
					.constructCollectionType(List.class, String.class));
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read bundled material index: {}", BUNDLED_INDEX, e);
			return List.of();
		}

		List<RbxMaterial> result = new ArrayList<>(fileNames.size());
		for (String fileName : fileNames)
		{
			String resourcePath = BUNDLED_MATERIAL_PATH + fileName;
			try (InputStream in = MaterialLibraryManager.class.getResourceAsStream(resourcePath))
			{
				if (in == null)
				{
					LOGGER.warn("Bundled material resource not found: {}", resourcePath);
					continue;
				}
				result.add(RbxMaterialCodec.read(in));
			}
			catch (IOException e)
			{
				LOGGER.warn("Failed to load bundled material: {}", resourcePath, e);
			}
		}
		return result;
	}

	private Map<String, RbxMaterial> loadUserMaterialsById()
	{
		if (userMaterialDirectory == null || !Files.isDirectory(userMaterialDirectory))
			return Map.of();

		Map<String, RbxMaterial> result = new LinkedHashMap<>();
		try (Stream<Path> files = Files.list(userMaterialDirectory))
		{
			for (Path file : files.filter(p -> p.toString().endsWith(USER_MATERIAL_EXTENSION)).toList())
			{
				try
				{
					RbxMaterial material = RbxMaterialCodec.read(file);
					if (result.putIfAbsent(material.getId(), material) != null)
						LOGGER.warn("Duplicate user material id '{}' in {}; keeping the first one loaded",
								material.getId(), userMaterialDirectory);
				}
				catch (IOException e)
				{
					LOGGER.warn("Failed to load user material: {}", file, e);
				}
			}
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to list user material directory: {}", userMaterialDirectory, e);
		}
		return result;
	}
}
