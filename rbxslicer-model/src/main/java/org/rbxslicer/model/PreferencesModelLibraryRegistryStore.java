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
 * {@link ModelLibraryRegistryStore} backed by {@link Preferences}, following the same
 * schema-versioned pattern as {@code org.rbxslicer.project.manager.PreferencesProjectRegistryStore}
 * and {@code org.rbxslicer.printer.manager.PreferencesRegisteredPrinterStore}: macOS
 * {@code ~/Library/Preferences/*.plist}, Windows registry {@code HKCU\Software\JavaSoft\Prefs},
 * Linux {@code ~/.java/.userPrefs}.
 *
 * <p>One entry per library under a child {@code entries} node, keyed by index — not a single JSON
 * blob — to stay well under {@link Preferences#MAX_VALUE_LENGTH} (8192 chars) as the tracked set
 * grows. The active library's id is a separate scalar key on the parent node rather than a flag
 * on an entry, so a corrupt registry can't claim two (or zero) active libraries independently of
 * the open set.
 *
 * <p>Bundled-library enabled state lives under its own child {@code bundledLibraries} node, one
 * boolean per bundled id — only ever written for a bundled library the user has ejected
 * ({@code false}); a re-enabled or never-touched id has no key at all, defaulting to {@code true}.
 */
public class PreferencesModelLibraryRegistryStore implements ModelLibraryRegistryStore
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Schema 2: {@code activeLibraryPath} (a path) was replaced by {@code activeLibraryId} (a
	 *  library id — see {@link ModelLibrary#getId()}); {@link #migrate()} drops the stale key. */
	private static final int SCHEMA_VERSION = 2;
	private static final String PREF_NODE = "/org/rbxslicer/modellibraries";
	private static final String KEY_SCHEMA = "schema";
	private static final String KEY_ACTIVE_LIBRARY_PATH = "activeLibraryPath";
	private static final String KEY_ACTIVE_LIBRARY_ID = "activeLibraryId";
	private static final String ENTRIES_NODE = "entries";
	private static final String BUNDLED_NODE = "bundledLibraries";

	private final Preferences prefs;
	private final Preferences entries;
	private final Preferences bundled;
	private final ObjectMapper objectMapper;

	public PreferencesModelLibraryRegistryStore(ObjectMapper objectMapper)
	{
		this(objectMapper, Preferences.userRoot().node(PREF_NODE));
	}

	/**
	 * Test-only seam: lets a test point this store at a throwaway {@link Preferences} node instead
	 * of the real per-user node the two-arg constructor above resolves, so tests never touch this
	 * machine's real model library registry.
	 */
	PreferencesModelLibraryRegistryStore(ObjectMapper objectMapper, Preferences prefsNode)
	{
		this.objectMapper = objectMapper;
		this.prefs = prefsNode;
		this.entries = prefs.node(ENTRIES_NODE);
		this.bundled = prefs.node(BUNDLED_NODE);
		migrate();
	}

	@Override
	public List<PersistedLibraryRef> load()
	{
		List<PersistedLibraryRef> result = new ArrayList<>();
		try
		{
			String[] keys = entries.keys();
			Arrays.sort(keys, Comparator.comparingInt(PreferencesModelLibraryRegistryStore::indexOf));
			for (String key : keys)
			{
				String json = entries.get(key, null);
				if (json == null)
					continue;

				try
				{
					result.add(objectMapper.readValue(json, PersistedLibraryRef.class));
				}
				catch (JsonProcessingException ex)
				{
					LOGGER.warn("Skipping unreadable persisted library entry {}: {}", key, ex.getMessage());
				}
			}
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to read persisted model libraries", ex);
		}
		return result;
	}

	/**
	 * Parse {@code key} (an index written by {@link #save}) back to an {@code int} for sorting —
	 * {@link Preferences#keys()} gives no ordering guarantee of its own, and {@link ModelLibraryManager}
	 * documents {@link ModelLibraryManager#getLibraries()} as returning user libraries in the order
	 * they were opened. An unparseable key (shouldn't happen — every key this store writes is a
	 * plain integer) sorts last rather than throwing.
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
	public void save(List<PersistedLibraryRef> refs)
	{
		try
		{
			entries.clear();
			int i = 0;
			for (PersistedLibraryRef ref : refs)
				entries.put(String.valueOf(i++), objectMapper.writeValueAsString(ref));
			entries.flush();
		}
		catch (BackingStoreException | JsonProcessingException ex)
		{
			LOGGER.warn("Failed to persist model libraries", ex);
		}
	}

	@Override
	public String loadActiveLibraryId()
	{
		return prefs.get(KEY_ACTIVE_LIBRARY_ID, null);
	}

	@Override
	public void saveActiveLibraryId(String libraryId)
	{
		try
		{
			if (libraryId == null)
				prefs.remove(KEY_ACTIVE_LIBRARY_ID);
			else
				prefs.put(KEY_ACTIVE_LIBRARY_ID, libraryId);
			prefs.flush();
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to persist active model library", ex);
		}
	}

	@Override
	public boolean isBundledLibraryEnabled(String bundledId)
	{
		return bundled.getBoolean(bundledId, true);
	}

	@Override
	public void setBundledLibraryEnabled(String bundledId, boolean enabled)
	{
		try
		{
			if (enabled)
				bundled.remove(bundledId); // default is already true — no key needed
			else
				bundled.putBoolean(bundledId, false);
			bundled.flush();
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to persist bundled model library enabled state for {}", bundledId, ex);
		}
	}

	/**
	 * Schema 1 -> 2 drops the stale {@code activeLibraryPath} key — {@link ModelLibraryManager}
	 * recomputes the active selection from the fresh {@code entries}/{@code activeLibraryId} state
	 * on the next {@code restore()} regardless, so there is nothing to carry the old value forward
	 * into.
	 */
	private void migrate()
	{
		int stored = prefs.getInt(KEY_SCHEMA, 0);
		if (stored == SCHEMA_VERSION)
			return;

		if (stored < 2)
			prefs.remove(KEY_ACTIVE_LIBRARY_PATH);

		prefs.putInt(KEY_SCHEMA, SCHEMA_VERSION);
		try
		{
			prefs.flush();
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to flush model library store schema", ex);
		}
	}
}
