package org.rbxslicer.project.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesProjectRegistryStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the user's real
 * project preferences.
 */
class PreferencesProjectRegistryStoreTest {

	@AfterEach
	void cleanUp() throws BackingStoreException {
		Preferences.userRoot().node("/org/rbxslicer/projects").removeNode();
	}

	@Test
	void save_thenLoad_roundTripsEntries() {
		PreferencesProjectRegistryStore store = new PreferencesProjectRegistryStore(new ObjectMapper());

		store.save(List.of(
				new PersistedProjectRef("printer-a", "/tmp/one.rbxproj", "One", "2026-01-01T00:00:00Z"),
				new PersistedProjectRef("printer-b", "/tmp/two.rbxproj", "Two", "2026-01-02T00:00:00Z")));

		List<PersistedProjectRef> loaded = store.load();

		assertThat(loaded).hasSize(2);
		assertThat(loaded).anySatisfy(ref -> {
			assertThat(ref.getPrinterId()).isEqualTo("printer-a");
			assertThat(ref.getProjectName()).isEqualTo("One");
		});
		assertThat(loaded).anySatisfy(ref -> {
			assertThat(ref.getPrinterId()).isEqualTo("printer-b");
			assertThat(ref.getProjectName()).isEqualTo("Two");
		});
	}

	@Test
	void save_replacesPreviousEntries() {
		PreferencesProjectRegistryStore store = new PreferencesProjectRegistryStore(new ObjectMapper());

		store.save(List.of(new PersistedProjectRef("printer-a", "/tmp/one.rbxproj", "One", "2026-01-01T00:00:00Z")));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty() {
		PreferencesProjectRegistryStore store = new PreferencesProjectRegistryStore(new ObjectMapper());
		assertThat(store.load()).isEmpty();
	}
}
