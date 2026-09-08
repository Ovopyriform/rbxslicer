package org.rbxslicer.project.manager;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link ProjectRegistryStore} backed by {@link Preferences}, following the same
 * schema-versioned pattern as
 * {@code org.rbxslicer.printer.manager.PreferencesRegisteredPrinterStore}: macOS
 * {@code ~/Library/Preferences/*.plist}, Windows registry {@code HKCU\Software\JavaSoft\Prefs},
 * Linux {@code ~/.java/.userPrefs}.
 *
 * <p>One entry per project under a child {@code entries} node, keyed by index — not a single JSON
 * blob — to stay well under {@link Preferences#MAX_VALUE_LENGTH} (8192 chars) as the tracked set
 * grows.
 */
public class PreferencesProjectRegistryStore implements ProjectRegistryStore {

	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/projects";
	private static final String KEY_SCHEMA = "schema";
	private static final String ENTRIES_NODE = "entries";

	private final Preferences prefs;
	private final Preferences entries;
	private final ObjectMapper objectMapper;

	public PreferencesProjectRegistryStore(ObjectMapper objectMapper) {
		this(objectMapper, Preferences.userRoot().node(PREF_NODE));
	}

	/**
	 * Test-only seam: lets a test point this store at a throwaway {@link Preferences} node instead
	 * of the real per-user node the two-arg constructor above resolves, so tests never touch this
	 * machine's real project registry.
	 */
	PreferencesProjectRegistryStore(ObjectMapper objectMapper, Preferences prefsNode) {
		this.objectMapper = objectMapper;
		this.prefs = prefsNode;
		this.entries = prefs.node(ENTRIES_NODE);
		migrate();
	}

	@Override
	public List<PersistedProjectRef> load() {
		List<PersistedProjectRef> result = new ArrayList<>();
		try {
			for (String key : entries.keys()) {
				String json = entries.get(key, null);
				if (json == null)
					continue;

				try {
					result.add(objectMapper.readValue(json, PersistedProjectRef.class));
				}
				catch (JsonProcessingException ex) {
					LOGGER.warn("Skipping unreadable persisted project entry {}: {}", key, ex.getMessage());
				}
			}
		}
		catch (BackingStoreException ex) {
			LOGGER.warn("Failed to read persisted projects", ex);
		}
		return result;
	}

	@Override
	public void save(List<PersistedProjectRef> refs) {
		try {
			entries.clear();
			int i = 0;
			for (PersistedProjectRef ref : refs)
				entries.put(String.valueOf(i++), objectMapper.writeValueAsString(ref));
			entries.flush();
		}
		catch (BackingStoreException | JsonProcessingException ex) {
			LOGGER.warn("Failed to persist projects", ex);
		}
	}

	private void migrate() {
		int stored = prefs.getInt(KEY_SCHEMA, 0);
		if (stored == SCHEMA_VERSION)
			return;

		prefs.putInt(KEY_SCHEMA, SCHEMA_VERSION);
		try {
			prefs.flush();
		}
		catch (BackingStoreException ex) {
			LOGGER.warn("Failed to flush project store schema", ex);
		}
	}
}
