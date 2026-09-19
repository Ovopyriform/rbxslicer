package org.rbxslicer.project.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesProjectRegistryStore} against a throwaway
 * {@link Preferences} node under a {@code /org/rbxslicer/test/...} path — never the real
 * {@code /org/rbxslicer/projects} node the production constructor resolves, via the
 * package-private test seam constructor — so this can never touch, let alone wipe, the user's real
 * project preferences. Wiped before and after each test regardless, since the node is still a real
 * OS preferences node that could carry leftover state from a previous crashed run.
 */
class PreferencesProjectRegistryStoreTest {

	private static final String TEST_NODE = "/org/rbxslicer/test/projects";

	@BeforeEach
	void cleanNode() throws BackingStoreException {
		Preferences.userRoot().node(TEST_NODE).removeNode();
	}

	@AfterEach
	void cleanUp() throws BackingStoreException {
		Preferences.userRoot().node(TEST_NODE).removeNode();
	}

	private static PreferencesProjectRegistryStore newStore() {
		return new PreferencesProjectRegistryStore(new ObjectMapper(), Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void save_thenLoad_roundTripsEntries() {
		PreferencesProjectRegistryStore store = newStore();

		store.save(List.of(
				new PersistedProjectRef("printer-a", "/tmp/one.rbxproj", "One", "2026-01-01T00:00:00Z", true),
				new PersistedProjectRef("printer-b", "/tmp/two.rbxproj", "Two", "2026-01-02T00:00:00Z", false)));

		List<PersistedProjectRef> loaded = store.load();

		assertThat(loaded).hasSize(2);
		assertThat(loaded).anySatisfy(ref -> {
			assertThat(ref.getPrinterId()).isEqualTo("printer-a");
			assertThat(ref.getProjectName()).isEqualTo("One");
			assertThat(ref.isActive()).isTrue();
		});
		assertThat(loaded).anySatisfy(ref -> {
			assertThat(ref.getPrinterId()).isEqualTo("printer-b");
			assertThat(ref.getProjectName()).isEqualTo("Two");
			assertThat(ref.isActive()).isFalse();
		});
	}

	@Test
	void save_replacesPreviousEntries() {
		PreferencesProjectRegistryStore store = newStore();

		store.save(List.of(new PersistedProjectRef("printer-a", "/tmp/one.rbxproj", "One", "2026-01-01T00:00:00Z", false)));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty() {
		PreferencesProjectRegistryStore store = newStore();
		assertThat(store.load()).isEmpty();
	}
}
