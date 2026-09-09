package org.rbxslicer.material;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * {@link MaterialFavouritesStore} backed by {@link Preferences}, following the same
 * schema-versioned pattern as {@code org.rbxslicer.model.PreferencesModelFavouritesStore} and the
 * equivalent stores in {@code rbxslicer-printer}/{@code rbxslicer-project}: macOS
 * {@code ~/Library/Preferences/*.plist}, Windows registry {@code HKCU\Software\JavaSoft\Prefs},
 * Linux {@code ~/.java/.userPrefs}.
 *
 * <p>One entry per favourite under a child {@code entries} node, keyed by index — not a single
 * value — to stay well under {@link Preferences#MAX_VALUE_LENGTH} (8192 chars) as the tracked set
 * grows. Unlike the model module's equivalent store, each entry is the bare id string, not a
 * JSON-serialized object — a material favourite has no second field to qualify it with (see
 * {@link MaterialFavouritesStore}'s javadoc), so there is nothing here for Jackson to do.
 */
public class PreferencesMaterialFavouritesStore implements MaterialFavouritesStore
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/materialfavourites";
	private static final String KEY_SCHEMA = "schema";
	private static final String ENTRIES_NODE = "entries";

	private final Preferences prefs;
	private final Preferences entries;

	public PreferencesMaterialFavouritesStore()
	{
		this(Preferences.userRoot().node(PREF_NODE));
	}

	/**
	 * Test-only seam: lets a test point this store at a throwaway {@link Preferences} node instead
	 * of the real per-user node the no-arg constructor above resolves, so tests never touch this
	 * machine's real favourites.
	 */
	PreferencesMaterialFavouritesStore(Preferences prefsNode)
	{
		this.prefs = prefsNode;
		this.entries = prefs.node(ENTRIES_NODE);
		migrate();
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>Returned in whatever order {@link Preferences#keys()} enumerates the {@code entries}
	 * node — a JDK-implementation detail with no ordering guarantee, so this need not match the
	 * order {@link #save} originally wrote the ids in (e.g. once past index 9, key {@code "10"}
	 * can sort before {@code "2"}).
	 */
	@Override
	public List<String> load()
	{
		List<String> result = new ArrayList<>();
		try
		{
			for (String key : entries.keys())
			{
				String id = entries.get(key, null);
				if (id != null && !id.isBlank())
					result.add(id);
			}
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to read persisted material favourites", ex);
		}
		return result;
	}

	@Override
	public void save(List<String> ids)
	{
		try
		{
			entries.clear();
			int i = 0;
			for (String id : ids)
				entries.put(String.valueOf(i++), id);
			entries.flush();
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to persist material favourites", ex);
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
			LOGGER.warn("Failed to flush material favourites store schema", ex);
		}
	}
}
