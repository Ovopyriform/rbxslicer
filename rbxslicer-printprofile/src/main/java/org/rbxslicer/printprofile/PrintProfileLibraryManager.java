package org.rbxslicer.printprofile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Loads the bundled default print profile set (classpath resources under {@code
 * /printprofiles}, migrated from the legacy {@code .roboxprofile} catalog) and, optionally,
 * user-saved {@code .rbxprintprofile} files from a user directory on disk.
 *
 * <p>Unlike {@code MaterialLibraryManager} / {@code PrintHeadLibraryManager}, a profile's key is
 * the pair {@code (headType, id)}, not a single id — a {@code "Draft"} profile exists once per
 * head type. On disk this is one directory per head type,
 * {@code <root>/<headType>/<id>.rbxprintprofile}; the bundled index lists {@code
 * "<headType>/<id>.rbxprintprofile"} entries rather than bare filenames for the same reason.
 *
 * <p>A user file whose (headType, id) matches a bundled default shadows it in the effective
 * library ({@link PrintProfileOrigin#OVERRIDDEN}); a user file with no matching default is
 * appended ({@link PrintProfileOrigin#USER}). Deleting the override file restores the bundled
 * default. The bundled set is loaded once at construction; the effective view is rebuilt whenever
 * the user directory is mutated via this manager, or explicitly via {@link #reload()}.
 *
 * <p>Not thread-safe for concurrent writers — {@link #saveUserProfile}, {@link #deleteUserProfile}
 * and {@link #reload()} are expected to be called from a single thread (e.g. the JavaFX
 * Application Thread); the effective view is published via a volatile swap so readers on other
 * threads always see a consistent snapshot.
 */
public class PrintProfileLibraryManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String BUNDLED_INDEX = "/printprofiles/index.json";
	private static final String BUNDLED_PROFILE_PATH = "/printprofiles/";
	private static final String USER_PROFILE_EXTENSION = ".rbxprintprofile";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper();

	private final Path userProfileDirectory;
	private final List<RbxPrintProfile> bundledDefaults;
	private final Map<String, RbxPrintProfile> defaultsByKey;

	private volatile List<PrintProfileEntry> entries;
	private volatile Map<String, PrintProfileEntry> entriesByKey;

	/**
	 * @param userProfileDirectory directory to scan for user-saved {@code .rbxprintprofile}
	 *                             files, or {@code null} to load only the bundled default set
	 */
	public PrintProfileLibraryManager(Path userProfileDirectory)
	{
		this.userProfileDirectory = userProfileDirectory;
		this.bundledDefaults = List.copyOf(loadBundledDefaults());

		Map<String, RbxPrintProfile> byKey = new LinkedHashMap<>();
		for (RbxPrintProfile def : bundledDefaults)
			byKey.put(key(def.getHeadType(), def.getId()), def);
		this.defaultsByKey = Collections.unmodifiableMap(byKey);

		rebuild();
	}

	private static String key(String headType, String id)
	{
		return headType + "/" + id;
	}

	/** All effective profiles: bundled defaults (overrides replacing them in place) followed by user-only profiles. */
	@SuppressWarnings("null")
	public List<RbxPrintProfile> getProfiles()
	{
		return entries.stream().map(PrintProfileEntry::getProfile).toList();
	}

	/** All effective profiles paired with their {@link PrintProfileOrigin}. */
	public List<PrintProfileEntry> getEntries()
	{
		return entries;
	}

	/** All effective profiles for one head type, base profile first. */
	@SuppressWarnings("null")
	public List<RbxPrintProfile> getProfilesForHead(String headType)
	{
		return entries.stream()
				.map(PrintProfileEntry::getProfile)
				.filter(p -> p.getHeadType().equals(headType))
				.toList();
	}

	public List<PrintProfileEntry> getEntriesForHead(String headType)
	{
		return entries.stream()
				.filter(e -> e.getProfile().getHeadType().equals(headType))
				.toList();
	}

	public Optional<RbxPrintProfile> findById(String headType, String id)
	{
		PrintProfileEntry entry = entriesByKey.get(key(headType, id));
		return entry == null ? Optional.empty() : Optional.of(entry.getProfile());
	}

	public Optional<PrintProfileEntry> findEntryById(String headType, String id)
	{
		return Optional.ofNullable(entriesByKey.get(key(headType, id)));
	}

	/**
	 * The head's base profile merged with its {@code id} delta (see {@link ProfileResolver}),
	 * honouring bundled/user overrides on both. Empty if either profile is missing for
	 * {@code headType}. {@code id} names any delta in this library — a bundled quality
	 * (`draft`/`normal`/`fine`) or a user profile — not only a quality id; a caller-supplied
	 * delta that is not itself in this library (e.g. a project-local profile) is resolved
	 * directly via {@link ProfileResolver#resolve(RbxPrintProfile, RbxPrintProfile)} instead.
	 */
	public Optional<RbxPrintProfile> resolveEffective(String headType, String id)
	{
		Optional<RbxPrintProfile> base = findById(headType, RbxPrintProfile.BASE_PROFILE_ID);
		if (base.isEmpty())
			return Optional.empty();
		if (RbxPrintProfile.BASE_PROFILE_ID.equals(id))
			return base;

		Optional<RbxPrintProfile> delta = findById(headType, id);
		if (delta.isEmpty())
			return Optional.empty();

		return Optional.of(ProfileResolver.resolve(base.get(), delta.get()));
	}

	/** How {@code (headType, id)} is currently classified in the effective library, or {@code null} if unknown. */
	public PrintProfileOrigin classify(String headType, String id)
	{
		PrintProfileEntry entry = entriesByKey.get(key(headType, id));
		return entry == null ? null : entry.getOrigin();
	}

	public boolean isOverridden(String headType, String id)
	{
		return classify(headType, id) == PrintProfileOrigin.OVERRIDDEN;
	}

	/**
	 * Whether a profile is user-editable, derived from its load source (a bundled default is not;
	 * a user override or user-only profile is) rather than any convention in the id itself. For a
	 * profile not currently in the effective library, it is considered mutable unless its
	 * (headType, id) collides with a bundled default's.
	 */
	public boolean isMutable(RbxPrintProfile profile)
	{
		if (profile == null || profile.getHeadType() == null || profile.getId() == null)
			return false;

		String key = key(profile.getHeadType(), profile.getId());
		PrintProfileEntry entry = entriesByKey.get(key);
		if (entry != null)
			return entry.isMutable();

		return !defaultsByKey.containsKey(key);
	}

	/**
	 * Save a profile as a user {@code .rbxprintprofile} file in the user profile directory. If
	 * {@code profile}'s (headType, id) matches a bundled default, this overrides (shadows) that
	 * default; otherwise it is a new user-only profile. The id is used verbatim as the filename —
	 * this method never rewrites it.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public void saveUserProfile(RbxPrintProfile profile) throws IOException
	{
		if (userProfileDirectory == null)
			throw new IllegalStateException("No user print profile directory configured");

		Path headDir = userProfileDirectory.resolve(profile.getHeadType());
		Files.createDirectories(headDir);
		Path target = headDir.resolve(profile.getId() + USER_PROFILE_EXTENSION);
		RbxPrintProfileCodec.write(profile, target);
		rebuild();
	}

	/**
	 * Delete the user {@code .rbxprintprofile} file for {@code (headType, id)}, if any. If it was
	 * overriding a bundled default, that default re-surfaces in the effective library; if it was
	 * a user-only profile, it is removed entirely.
	 *
	 * @return {@code true} if a file was deleted, {@code false} if none existed
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public boolean deleteUserProfile(String headType, String id) throws IOException
	{
		if (userProfileDirectory == null)
			throw new IllegalStateException("No user print profile directory configured");

		Path target = userProfileDirectory.resolve(headType).resolve(id + USER_PROFILE_EXTENSION);
		boolean removed = Files.deleteIfExists(target);
		if (removed)
			rebuild();
		return removed;
	}

	/** Re-scan the user profile directory and rebuild the effective view, picking up any external changes. */
	public void reload()
	{
		rebuild();
	}

	/**
	 * Duplicate {@code source} into a new user profile with a freshly minted, unique id (within
	 * {@code source}'s head type) and a " (Copy)" name suffix, save it, and return it. The new id
	 * never matches the source's or any existing profile's for that head type, so the copy is a
	 * {@link PrintProfileOrigin#USER} entry and does not shadow {@code source}.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public RbxPrintProfile copyProfile(RbxPrintProfile source) throws IOException
	{
		if (userProfileDirectory == null)
			throw new IllegalStateException("No user print profile directory configured");
		if (source == null)
			throw new IllegalArgumentException("source must not be null");

		RbxPrintProfile copy = source.copy(generateUniqueUserId(source.getHeadType()), source.getName() + " (Copy)");
		saveUserProfile(copy);
		return copy;
	}

	private String generateUniqueUserId(String headType)
	{
		String id;
		do
		{
			id = generateUserId();
		}
		while (entriesByKey.containsKey(key(headType, id)) || defaultsByKey.containsKey(key(headType, id)));
		return id;
	}

	private static String generateUserId()
	{
		String hex = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
		return "U" + hex.substring(0, 15);
	}

	private void rebuild()
	{
		Map<String, RbxPrintProfile> userByKey = loadUserProfilesByKey();

		List<PrintProfileEntry> built = new ArrayList<>();
		Map<String, PrintProfileEntry> byKey = new LinkedHashMap<>();

		for (RbxPrintProfile def : bundledDefaults)
		{
			String defKey = key(def.getHeadType(), def.getId());
			RbxPrintProfile override = userByKey.get(defKey);
			PrintProfileEntry entry = override != null
					? new PrintProfileEntry(override, PrintProfileOrigin.OVERRIDDEN)
					: new PrintProfileEntry(def, PrintProfileOrigin.DEFAULT);
			built.add(entry);
			byKey.put(defKey, entry);
		}

		userByKey.entrySet().stream()
				.filter(e -> !defaultsByKey.containsKey(e.getKey()))
				.sorted(Map.Entry.comparingByKey())
				.forEach(e ->
				{
					PrintProfileEntry entry = new PrintProfileEntry(e.getValue(), PrintProfileOrigin.USER);
					built.add(entry);
					byKey.put(e.getKey(), entry);
				});

		this.entries = Collections.unmodifiableList(built);
		this.entriesByKey = Collections.unmodifiableMap(byKey);
	}

	private List<RbxPrintProfile> loadBundledDefaults()
	{
		List<String> relativePaths;
		try (InputStream indexStream = PrintProfileLibraryManager.class.getResourceAsStream(BUNDLED_INDEX))
		{
			if (indexStream == null)
			{
				LOGGER.warn("Bundled print profile index not found on classpath: {}", BUNDLED_INDEX);
				return List.of();
			}
			relativePaths = INDEX_MAPPER.readValue(indexStream, INDEX_MAPPER.getTypeFactory()
					.constructCollectionType(List.class, String.class));
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read bundled print profile index: {}", BUNDLED_INDEX, e);
			return List.of();
		}

		List<RbxPrintProfile> result = new ArrayList<>(relativePaths.size());
		for (String relativePath : relativePaths)
		{
			String resourcePath = BUNDLED_PROFILE_PATH + relativePath;
			try (InputStream in = PrintProfileLibraryManager.class.getResourceAsStream(resourcePath))
			{
				if (in == null)
				{
					LOGGER.warn("Bundled print profile resource not found: {}", resourcePath);
					continue;
				}
				result.add(RbxPrintProfileCodec.read(in));
			}
			catch (IOException e)
			{
				LOGGER.warn("Failed to load bundled print profile: {}", resourcePath, e);
			}
		}
		return result;
	}

	private Map<String, RbxPrintProfile> loadUserProfilesByKey()
	{
		if (userProfileDirectory == null || !Files.isDirectory(userProfileDirectory))
			return Map.of();

		Map<String, RbxPrintProfile> result = new LinkedHashMap<>();
		try (Stream<Path> headDirs = Files.list(userProfileDirectory))
		{
			for (Path headDir : headDirs.filter(Files::isDirectory).toList())
			{
				try (Stream<Path> files = Files.list(headDir))
				{
					for (Path file : files.filter(p -> p.toString().endsWith(USER_PROFILE_EXTENSION)).toList())
					{
						try
						{
							RbxPrintProfile profile = RbxPrintProfileCodec.read(file);
							String profileKey = key(profile.getHeadType(), profile.getId());
							if (result.putIfAbsent(profileKey, profile) != null)
								LOGGER.warn("Duplicate user print profile '{}' in {}; keeping the first one loaded",
										profileKey, userProfileDirectory);
						}
						catch (IOException e)
						{
							LOGGER.warn("Failed to load user print profile: {}", file, e);
						}
					}
				}
			}
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to list user print profile directory: {}", userProfileDirectory, e);
		}
		return result;
	}
}
