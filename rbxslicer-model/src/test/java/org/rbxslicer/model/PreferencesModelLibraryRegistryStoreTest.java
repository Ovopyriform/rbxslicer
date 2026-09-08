package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesModelLibraryRegistryStore} against a throwaway
 * {@link Preferences} node under a {@code /org/rbxslicer/test/...} path — never the real
 * {@code /org/rbxslicer/modellibraries} node the production constructor resolves, via the
 * package-private test seam constructor — so this can never touch, let alone wipe, the user's real
 * model library preferences ({@code ModelInjectFactory}'s bean and the {@code ModelLibraryTestApp}
 * debug harness read/write that node on this machine).
 *
 * <p>The node is also removed in {@link #cleanNode()} <em>before</em> each test, not just after —
 * it's still a real OS preferences node, just not the production one, so a "fresh node" test must
 * not assume it starts empty on its own (e.g. leftover state from a previous crashed run).
 */
class PreferencesModelLibraryRegistryStoreTest
{
	private static final String TEST_NODE = "/org/rbxslicer/test/modellibraries";

	@BeforeEach
	void cleanNode() throws BackingStoreException
	{
		Preferences.userRoot().node(TEST_NODE).removeNode();
	}

	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node(TEST_NODE).removeNode();
	}

	private static PreferencesModelLibraryRegistryStore newStore()
	{
		return new PreferencesModelLibraryRegistryStore(new ObjectMapper(), Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void save_thenLoad_roundTripsEntries()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		store.save(List.of(
				new PersistedLibraryRef("/tmp/one.rbxmlib", "One", "lib-1"),
				new PersistedLibraryRef("/tmp/two.rbxmlib", "Two", "lib-2")));

		List<PersistedLibraryRef> loaded = store.load();

		assertThat(loaded).hasSize(2);
		assertThat(loaded).anySatisfy(ref ->
		{
			assertThat(ref.getPath()).isEqualTo("/tmp/one.rbxmlib");
			assertThat(ref.getDisplayName()).isEqualTo("One");
			assertThat(ref.getLibraryId()).isEqualTo("lib-1");
		});
		assertThat(loaded).anySatisfy(ref ->
		{
			assertThat(ref.getPath()).isEqualTo("/tmp/two.rbxmlib");
			assertThat(ref.getDisplayName()).isEqualTo("Two");
			assertThat(ref.getLibraryId()).isEqualTo("lib-2");
		});
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		store.save(List.of(new PersistedLibraryRef("/tmp/one.rbxmlib", "One", "lib-1")));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		assertThat(store.load()).isEmpty();
	}

	@Test
	void activeLibraryId_roundTrips()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		store.saveActiveLibraryId("lib-1");

		assertThat(store.loadActiveLibraryId()).isEqualTo("lib-1");
	}

	@Test
	void activeLibraryId_nullClears()
	{
		PreferencesModelLibraryRegistryStore store = newStore();
		store.saveActiveLibraryId("lib-1");

		store.saveActiveLibraryId(null);

		assertThat(store.loadActiveLibraryId()).isNull();
	}

	@Test
	void loadActiveLibraryId_onFreshNode_returnsNull()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		assertThat(store.loadActiveLibraryId()).isNull();
	}

	@Test
	void isBundledLibraryEnabled_onFreshNode_defaultsToTrue()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		assertThat(store.isBundledLibraryEnabled("bundled")).isTrue();
	}

	@Test
	void setBundledLibraryEnabled_roundTrips()
	{
		PreferencesModelLibraryRegistryStore store = newStore();

		store.setBundledLibraryEnabled("bundled", false);

		assertThat(store.isBundledLibraryEnabled("bundled")).isFalse();
		assertThat(store.isBundledLibraryEnabled("bundled-sunglasses")).isTrue(); // untouched id stays default
	}

	@Test
	void setBundledLibraryEnabled_backToTrue_clearsThePreference()
	{
		PreferencesModelLibraryRegistryStore store = newStore();
		store.setBundledLibraryEnabled("bundled", false);

		store.setBundledLibraryEnabled("bundled", true);

		assertThat(store.isBundledLibraryEnabled("bundled")).isTrue();
	}
}
