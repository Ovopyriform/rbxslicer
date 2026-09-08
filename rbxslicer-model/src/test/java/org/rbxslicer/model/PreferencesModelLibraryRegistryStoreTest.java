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
 * Round-trip test for {@link PreferencesModelLibraryRegistryStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the user's real
 * model library preferences. Same discipline as
 * {@code org.rbxslicer.project.manager.PreferencesProjectRegistryStoreTest} and
 * {@code org.rbxslicer.printer.manager.PreferencesRegisteredPrinterStoreTest}.
 *
 * <p>The node is also removed in {@link #cleanNode()} <em>before</em> each test, not just after —
 * this node is a real, per-user OS preferences node (backed by
 * {@code ~/Library/Preferences/org.rbxslicer.modellibraries.plist} on macOS), the very same one
 * {@code ModelInjectFactory}'s bean and the {@code ModelLibraryTestApp} debug harness read/write
 * against on this machine. Without a before-each wipe, a "fresh node" test can observe leftover
 * state from an unrelated real run (the app, the debug harness, or a manual verification) rather
 * than starting empty, exactly as {@code loadActiveLibraryId_onFreshNode_returnsNull} did here.
 */
class PreferencesModelLibraryRegistryStoreTest
{
	@BeforeEach
	void cleanNode() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/modellibraries").removeNode();
	}

	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/modellibraries").removeNode();
	}

	@Test
	void save_thenLoad_roundTripsEntries()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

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
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		store.save(List.of(new PersistedLibraryRef("/tmp/one.rbxmlib", "One", "lib-1")));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		assertThat(store.load()).isEmpty();
	}

	@Test
	void activeLibraryId_roundTrips()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		store.saveActiveLibraryId("lib-1");

		assertThat(store.loadActiveLibraryId()).isEqualTo("lib-1");
	}

	@Test
	void activeLibraryId_nullClears()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());
		store.saveActiveLibraryId("lib-1");

		store.saveActiveLibraryId(null);

		assertThat(store.loadActiveLibraryId()).isNull();
	}

	@Test
	void loadActiveLibraryId_onFreshNode_returnsNull()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		assertThat(store.loadActiveLibraryId()).isNull();
	}

	@Test
	void isBundledLibraryEnabled_onFreshNode_defaultsToTrue()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		assertThat(store.isBundledLibraryEnabled("bundled")).isTrue();
	}

	@Test
	void setBundledLibraryEnabled_roundTrips()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		store.setBundledLibraryEnabled("bundled", false);

		assertThat(store.isBundledLibraryEnabled("bundled")).isFalse();
		assertThat(store.isBundledLibraryEnabled("bundled-sunglasses")).isTrue(); // untouched id stays default
	}

	@Test
	void setBundledLibraryEnabled_backToTrue_clearsThePreference()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());
		store.setBundledLibraryEnabled("bundled", false);

		store.setBundledLibraryEnabled("bundled", true);

		assertThat(store.isBundledLibraryEnabled("bundled")).isTrue();
	}
}
