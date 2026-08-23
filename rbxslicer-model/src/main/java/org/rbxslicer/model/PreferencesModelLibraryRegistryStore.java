package org.rbxslicer.model;

import java.util.ArrayList;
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
 * grows. The active library's path is a separate scalar key on the parent node rather than a flag
 * on an entry, so a corrupt registry can't claim two (or zero) active libraries independently of
 * the open set.
 */
public class PreferencesModelLibraryRegistryStore implements ModelLibraryRegistryStore
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/modellibraries";
	private static final String KEY_SCHEMA = "schema";
	private static final String KEY_ACTIVE_LIBRARY_PATH = "activeLibraryPath";
	private static final String ENTRIES_NODE = "entries";

	private final Preferences prefs;
	private final Preferences entries;
	private final ObjectMapper objectMapper;

	public PreferencesModelLibraryRegistryStore(ObjectMapper objectMapper)
	{
		this.objectMapper = objectMapper;
		this.prefs = Preferences.userRoot().node(PREF_NODE);
		this.entries = prefs.node(ENTRIES_NODE);
		migrate();
	}

	@Override
	public List<PersistedLibraryRef> load()
	{
		List<PersistedLibraryRef> result = new ArrayList<>();
		try
		{
			for (String key : entries.keys())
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
	public String loadActiveLibraryPath()
	{
		return prefs.get(KEY_ACTIVE_LIBRARY_PATH, null);
	}

	@Override
	public void saveActiveLibraryPath(String path)
	{
		try
		{
			if (path == null)
				prefs.remove(KEY_ACTIVE_LIBRARY_PATH);
			else
				prefs.put(KEY_ACTIVE_LIBRARY_PATH, path);
			prefs.flush();
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to persist active model library", ex);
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
			LOGGER.warn("Failed to flush model library store schema", ex);
		}
	}
}
