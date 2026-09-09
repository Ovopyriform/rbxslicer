package org.rbxslicer.printhead;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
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
 * Loads the bundled default print head set (classpath resources under {@code /printheads},
 * migrated from the legacy {@code .roboxhead} catalog) and, optionally, user-saved
 * {@code .rbxprinthead} files from a user directory on disk.
 *
 * <p>A user file whose id matches a bundled default shadows it in the effective library
 * ({@link PrintHeadOrigin#OVERRIDDEN}); a user file with no matching default is appended
 * ({@link PrintHeadOrigin#USER}). Deleting the override file restores the bundled default.
 * The bundled set is loaded once at construction; the effective view is rebuilt whenever the
 * user directory is mutated via this manager, or explicitly via {@link #reload()}.
 *
 * <p>Not thread-safe for concurrent writers — {@link #saveUserPrintHead}, {@link #deleteUserPrintHead}
 * and {@link #reload()} are expected to be called from a single thread (e.g. the JavaFX
 * Application Thread); the effective view is published via a volatile swap so readers on other
 * threads always see a consistent snapshot.
 */
public class PrintHeadLibraryManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String BUNDLED_INDEX = "/printheads/index.json";
	private static final String BUNDLED_PRINTHEAD_PATH = "/printheads/";
	private static final String USER_PRINTHEAD_EXTENSION = ".rbxprinthead";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper();

	private final Path userPrintHeadDirectory;
	private final List<RbxPrintHead> bundledDefaults;
	private final Map<String, RbxPrintHead> defaultsById;

	/** Effective entries and their by-id index as one snapshot, published atomically. */
	private record Snapshot(List<PrintHeadEntry> entries, Map<String, PrintHeadEntry> entriesById)
	{
	}

	private volatile Snapshot snapshot;

	/**
	 * @param userPrintHeadDirectory directory to scan for user-saved {@code .rbxprinthead} files,
	 *                               or {@code null} to load only the bundled default set
	 */
	public PrintHeadLibraryManager(Path userPrintHeadDirectory)
	{
		this.userPrintHeadDirectory = userPrintHeadDirectory;
		this.bundledDefaults = List.copyOf(loadBundledDefaults());

		Map<String, RbxPrintHead> byId = new LinkedHashMap<>();
		for (RbxPrintHead def : bundledDefaults)
			if (byId.put(def.getId(), def) != null)
				LOGGER.warn("Duplicate bundled print head id '{}'; keeping the last one loaded", def.getId());
		this.defaultsById = Collections.unmodifiableMap(byId);

		rebuild();
	}

	/** All effective print heads: bundled defaults (overrides replacing them in place) followed by user-only heads. */
	public List<RbxPrintHead> getPrintHeads()
	{
		return snapshot.entries().stream().map(PrintHeadEntry::getHead).toList();
	}

	/** All effective print heads paired with their {@link PrintHeadOrigin}. */
	public List<PrintHeadEntry> getEntries()
	{
		return snapshot.entries();
	}

	public Optional<RbxPrintHead> findById(String id)
	{
		PrintHeadEntry entry = snapshot.entriesById().get(id);
		return entry == null ? Optional.empty() : Optional.of(entry.getHead());
	}

	/** How {@code id} is currently classified in the effective library, or {@code null} if unknown. */
	public PrintHeadOrigin classify(String id)
	{
		PrintHeadEntry entry = snapshot.entriesById().get(id);
		return entry == null ? null : entry.getOrigin();
	}

	public boolean isOverridden(String id)
	{
		return classify(id) == PrintHeadOrigin.OVERRIDDEN;
	}

	/**
	 * Whether a print head is user-editable, derived from its load source (a bundled default is
	 * not; a user override or user-only head is) rather than any convention in the id itself.
	 * For a head not currently in the effective library, it is considered mutable unless its id
	 * collides with a bundled default's.
	 */
	public boolean isMutable(RbxPrintHead head)
	{
		if (head == null || head.getId() == null)
			return false;

		PrintHeadEntry entry = snapshot.entriesById().get(head.getId());
		if (entry != null)
			return entry.isMutable();

		return !defaultsById.containsKey(head.getId());
	}

	/**
	 * Save a print head as a user {@code .rbxprinthead} file in the user print head directory. If
	 * {@code head}'s id matches a bundled default, this overrides (shadows) that default;
	 * otherwise it is a new user-only head. The id is used verbatim as the filename — this
	 * method never rewrites it.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public void saveUserPrintHead(RbxPrintHead head) throws IOException
	{
		if (userPrintHeadDirectory == null)
			throw new IllegalStateException("No user print head directory configured");

		Files.createDirectories(userPrintHeadDirectory);
		Path target = resolveUserPrintHeadPath(head.getId());
		RbxPrintHeadCodec.write(head, target);
		rebuild();
	}

	/**
	 * Delete the user {@code .rbxprinthead} file for {@code id}, if any. If it was overriding a
	 * bundled default, that default re-surfaces in the effective library; if it was a user-only
	 * head, it is removed entirely.
	 *
	 * @return {@code true} if a file was deleted, {@code false} if none existed
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public boolean deleteUserPrintHead(String id) throws IOException
	{
		if (userPrintHeadDirectory == null)
			throw new IllegalStateException("No user print head directory configured");

		Path target = resolveUserPrintHeadPath(id);
		boolean removed = Files.deleteIfExists(target);
		if (removed)
			rebuild();
		return removed;
	}

	/** Re-scan the user print head directory and rebuild the effective view, picking up any external changes. */
	public void reload()
	{
		rebuild();
	}

	/**
	 * Duplicate {@code source} into a new user print head with a freshly minted, unique id and a
	 * " (Copy)" name suffix, save it, and return it. The new id never matches the source's or
	 * any existing head's, so the copy is a {@link PrintHeadOrigin#USER} entry and does not
	 * shadow {@code source}.
	 *
	 * @throws IllegalStateException if this manager was constructed without a user directory
	 */
	public RbxPrintHead copyPrintHead(RbxPrintHead source) throws IOException
	{
		if (userPrintHeadDirectory == null)
			throw new IllegalStateException("No user print head directory configured");
		if (source == null)
			throw new IllegalArgumentException("source must not be null");

		RbxPrintHead copy = source.copy(generateUniqueUserId(), source.getName() + " (Copy)");
		saveUserPrintHead(copy);
		return copy;
	}

	/**
	 * Resolve {@code id} to its user file path, rejecting any id that would escape
	 * {@link #userPrintHeadDirectory} (e.g. via {@code ..} path segments or a path separator).
	 */
	private Path resolveUserPrintHeadPath(String id)
	{
		Path target = userPrintHeadDirectory.resolve(id + USER_PRINTHEAD_EXTENSION).normalize();
		if (!target.getParent().equals(userPrintHeadDirectory.normalize()))
			throw new IllegalArgumentException("Invalid print head id: " + id);
		return target;
	}

	private String generateUniqueUserId()
	{
		String id;
		do
		{
			id = generateUserId();
		}
		while (snapshot.entriesById().containsKey(id) || defaultsById.containsKey(id));
		return id;
	}

	private static String generateUserId()
	{
		String hex = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
		return "U" + hex.substring(0, 15);
	}

	/**
	 * Parse a legacy {@code .roboxhead} file into an {@link RbxPrintHead} without adding it to
	 * this manager's loaded set.
	 */
	public RbxPrintHead importLegacy(Path legacyFile) throws IOException
	{
		return LegacyRoboxHeadReader.read(legacyFile);
	}

	private void rebuild()
	{
		Map<String, RbxPrintHead> userById = loadUserPrintHeadsById();

		List<PrintHeadEntry> built = new ArrayList<>();
		Map<String, PrintHeadEntry> byId = new LinkedHashMap<>();

		for (RbxPrintHead def : bundledDefaults)
		{
			RbxPrintHead override = userById.get(def.getId());
			PrintHeadEntry entry = override != null
					? new PrintHeadEntry(override, PrintHeadOrigin.OVERRIDDEN)
					: new PrintHeadEntry(def, PrintHeadOrigin.DEFAULT);
			built.add(entry);
			byId.put(def.getId(), entry);
		}

		userById.entrySet().stream()
				.filter(e -> !defaultsById.containsKey(e.getKey()))
				.sorted(Map.Entry.comparingByKey())
				.forEach(e ->
				{
					PrintHeadEntry entry = new PrintHeadEntry(e.getValue(), PrintHeadOrigin.USER);
					built.add(entry);
					byId.put(e.getKey(), entry);
				});

		this.snapshot = new Snapshot(Collections.unmodifiableList(built), Collections.unmodifiableMap(byId));
	}

	private List<RbxPrintHead> loadBundledDefaults()
	{
		List<String> fileNames;
		try (InputStream indexStream = PrintHeadLibraryManager.class.getResourceAsStream(BUNDLED_INDEX))
		{
			if (indexStream == null)
			{
				LOGGER.warn("Bundled print head index not found on classpath: {}", BUNDLED_INDEX);
				return List.of();
			}
			fileNames = INDEX_MAPPER.readValue(indexStream, INDEX_MAPPER.getTypeFactory()
					.constructCollectionType(List.class, String.class));
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read bundled print head index: {}", BUNDLED_INDEX, e);
			return List.of();
		}

		List<RbxPrintHead> result = new ArrayList<>(fileNames.size());
		for (String fileName : fileNames)
		{
			String resourcePath = BUNDLED_PRINTHEAD_PATH + fileName;
			try (InputStream in = PrintHeadLibraryManager.class.getResourceAsStream(resourcePath))
			{
				if (in == null)
				{
					LOGGER.warn("Bundled print head resource not found: {}", resourcePath);
					continue;
				}
				result.add(RbxPrintHeadCodec.read(in));
			}
			catch (IOException e)
			{
				LOGGER.warn("Failed to load bundled print head: {}", resourcePath, e);
			}
		}
		return result;
	}

	private Map<String, RbxPrintHead> loadUserPrintHeadsById()
	{
		if (userPrintHeadDirectory == null || !Files.isDirectory(userPrintHeadDirectory))
			return Map.of();

		Map<String, RbxPrintHead> result = new LinkedHashMap<>();
		try (Stream<Path> files = Files.list(userPrintHeadDirectory))
		{
			for (Path file : files.filter(p -> p.toString().endsWith(USER_PRINTHEAD_EXTENSION)).toList())
			{
				try
				{
					RbxPrintHead head = RbxPrintHeadCodec.read(file);
					if (result.putIfAbsent(head.getId(), head) != null)
						LOGGER.warn("Duplicate user print head id '{}' in {}; keeping the first one loaded",
								head.getId(), userPrintHeadDirectory);
				}
				catch (IOException e)
				{
					LOGGER.warn("Failed to load user print head: {}", file, e);
				}
			}
		}
		catch (IOException | DirectoryIteratorException e)
		{
			LOGGER.warn("Failed to list user print head directory: {}", userPrintHeadDirectory, e);
		}
		return result;
	}
}
