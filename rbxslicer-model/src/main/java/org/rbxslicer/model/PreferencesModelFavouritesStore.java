package org.rbxslicer.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link ModelFavouritesStore} backed by {@link Preferences}, following the same
 * schema-versioned pattern as {@link PreferencesModelLibraryRegistryStore} and the equivalent
 * stores in {@code rbxslicer-printer}/{@code rbxslicer-project}: macOS
 * {@code ~/Library/Preferences/*.plist}, Windows registry {@code HKCU\Software\JavaSoft\Prefs},
 * Linux {@code ~/.java/.userPrefs}.
 *
 * <p>One entry per favourite under a child {@code entries} node, keyed by index — not a single
 * JSON blob — to stay well under {@link Preferences#MAX_VALUE_LENGTH} (8192 chars) as the tracked
 * set grows.
 */
public class PreferencesModelFavouritesStore implements ModelFavouritesStore
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/modelfavourites";
	private static final String KEY_SCHEMA = "schema";
	private static final String ENTRIES_NODE = "entries";

	private final Preferences prefs;
	private final Preferences entries;
	private final ObjectMapper objectMapper;

	public PreferencesModelFavouritesStore(ObjectMapper objectMapper)
	{
		this(objectMapper, Preferences.userRoot().node(PREF_NODE));
	}

	/**
	 * Test-only seam: lets a test point this store at a throwaway {@link Preferences} node instead
	 * of the real per-user node the two-arg constructor above resolves, so tests never touch this
	 * machine's real favourites.
	 */
	PreferencesModelFavouritesStore(ObjectMapper objectMapper, Preferences prefsNode)
	{
		this.objectMapper = objectMapper;
		this.prefs = prefsNode;
		this.entries = prefs.node(ENTRIES_NODE);
		migrate();
	}

	@Override
	public List<FavouriteRef> load()
	{
		List<FavouriteRef> result = new ArrayList<>();
		try
		{
			String[] keys = entries.keys();
			Arrays.sort(keys, Comparator.comparingInt(PreferencesModelFavouritesStore::indexOf));
			for (String key : keys)
			{
				String json = entries.get(key, null);
				if (json == null)
					continue;

				try
				{
					result.add(objectMapper.readValue(json, FavouriteRef.class));
				}
				catch (JsonProcessingException ex)
				{
					LOGGER.warn("Skipping unreadable persisted favourite entry {}: {}", key, ex.getMessage());
				}
			}
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to read persisted model favourites", ex);
		}
		return result;
	}

	/**
	 * Parse {@code key} (an index written by {@link #save}) back to an {@code int} for sorting —
	 * {@link Preferences#keys()} gives no ordering guarantee of its own, and
	 * {@link ModelLibraryManager#getFavourites()} documents insertion order. An unparseable key
	 * (shouldn't happen — every key this store writes is a plain integer) sorts last rather than
	 * throwing.
	 */
	private static int indexOf(String key)
	{
		try
		{
			return Integer.parseInt(key);
		}
		catch (NumberFormatException ex)
		{
			return Integer.MAX_VALUE;
		}
	}

	@Override
	public void save(List<FavouriteRef> refs)
	{
		try
		{
			entries.clear();
			int i = 0;
			for (FavouriteRef ref : refs)
				entries.put(String.valueOf(i++), objectMapper.writeValueAsString(ref));
			entries.flush();
		}
		catch (BackingStoreException | JsonProcessingException ex)
		{
			LOGGER.warn("Failed to persist model favourites", ex);
		}
	}

	private void migrate()
	{
		int stored = prefs.getInt(KEY_SCHEMA, 0);
		if (stored == SCHEMA_VERSION)
			return;

		prefs.putInt(KEY_SCHEMA, SCHEMA_VERSION);
		try
		{
			prefs.flush();
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to flush model favourites store schema", ex);
		}
	}
}
