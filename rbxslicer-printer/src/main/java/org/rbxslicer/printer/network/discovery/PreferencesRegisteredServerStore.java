package org.rbxslicer.printer.network.discovery;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link RegisteredServerStore} backed by {@link Preferences}, following the same
 * schema-versioned, OS-appropriate-location pattern as {@code org.rbxslicer.settings.SettingsStore}
 * (rbxslicer-ui) and {@link org.rbxslicer.printer.manager.PreferencesRegisteredPrinterStore}.
 *
 * <p><b>Security:</b> each entry's PIN (see {@link PersistedServer}) is written in plain text to
 * this store's OS-appropriate location (macOS {@code ~/Library/Preferences/*.plist}, Windows
 * registry {@code HKCU\Software\JavaSoft\Prefs}, Linux {@code ~/.java/.userPrefs}) — an accepted
 * trade-off for auto-reconnecting Roots without re-prompting; see {@link PersistedServer}.
 *
 * <p>One entry per Root under a child {@code entries} node, keyed by index — not a single JSON
 * blob — to stay well under {@link Preferences#MAX_VALUE_LENGTH} (8192 chars) as the tracked set
 * grows.
 */
public class PreferencesRegisteredServerStore implements RegisteredServerStore
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/servers";
	private static final String KEY_SCHEMA = "schema";
	private static final String ENTRIES_NODE = "entries";

	private final Preferences prefs;
	private final Preferences entries;
	private final ObjectMapper objectMapper;

	public PreferencesRegisteredServerStore(ObjectMapper objectMapper)
	{
		this(objectMapper, Preferences.userRoot().node(PREF_NODE));
	}

	/**
	 * Test-only seam: lets a test point this store at a throwaway {@link Preferences} node instead
	 * of the real per-user node the two-arg constructor above resolves, so tests never touch this
	 * machine's real registered servers (including PINs).
	 */
	PreferencesRegisteredServerStore(ObjectMapper objectMapper, Preferences prefsNode)
	{
		this.objectMapper = objectMapper;
		this.prefs = prefsNode;
		this.entries = prefs.node(ENTRIES_NODE);
		migrate();
	}

	@Override
	public List<PersistedServer> load()
	{
		List<PersistedServer> result = new ArrayList<>();
		try
		{
			for (String key : entries.keys())
			{
				String json = entries.get(key, null);
				if (json == null)
					continue;

				try
				{
					result.add(objectMapper.readValue(json, PersistedServer.class));
				}
				catch (JsonProcessingException ex)
				{
					LOGGER.warn("Skipping unreadable persisted server entry {}: {}", key, ex.getMessage());
				}
			}
		}
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to read persisted servers", ex);
		}
		return result;
	}

	@Override
	public void save(List<PersistedServer> servers)
	{
		try
		{
			entries.clear();
			int i = 0;
			for (PersistedServer s : servers)
				entries.put(String.valueOf(i++), objectMapper.writeValueAsString(s));
			entries.flush();
		}
		catch (BackingStoreException | JsonProcessingException ex)
		{
			LOGGER.warn("Failed to persist servers", ex);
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
			LOGGER.warn("Failed to flush server store schema", ex);
		}
	}
}
