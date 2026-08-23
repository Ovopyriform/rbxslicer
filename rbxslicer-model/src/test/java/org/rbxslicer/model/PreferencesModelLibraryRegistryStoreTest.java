package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesModelLibraryRegistryStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the user's real
 * model library preferences. Same discipline as
 * {@code org.rbxslicer.project.manager.PreferencesProjectRegistryStoreTest} and
 * {@code org.rbxslicer.printer.manager.PreferencesRegisteredPrinterStoreTest}.
 */
class PreferencesModelLibraryRegistryStoreTest
{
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
				new PersistedLibraryRef("/tmp/one.rbxmlib", "One"),
				new PersistedLibraryRef("/tmp/two.rbxmlib", "Two")));

		List<PersistedLibraryRef> loaded = store.load();

		assertThat(loaded).hasSize(2);
		assertThat(loaded).anySatisfy(ref ->
		{
			assertThat(ref.getPath()).isEqualTo("/tmp/one.rbxmlib");
			assertThat(ref.getDisplayName()).isEqualTo("One");
		});
		assertThat(loaded).anySatisfy(ref ->
		{
			assertThat(ref.getPath()).isEqualTo("/tmp/two.rbxmlib");
			assertThat(ref.getDisplayName()).isEqualTo("Two");
		});
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		store.save(List.of(new PersistedLibraryRef("/tmp/one.rbxmlib", "One")));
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
	void activeLibraryPath_roundTrips()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		store.saveActiveLibraryPath("/tmp/one.rbxmlib");

		assertThat(store.loadActiveLibraryPath()).isEqualTo("/tmp/one.rbxmlib");
	}

	@Test
	void activeLibraryPath_nullClears()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());
		store.saveActiveLibraryPath("/tmp/one.rbxmlib");

		store.saveActiveLibraryPath(null);

		assertThat(store.loadActiveLibraryPath()).isNull();
	}

	@Test
	void loadActiveLibraryPath_onFreshNode_returnsNull()
	{
		PreferencesModelLibraryRegistryStore store = new PreferencesModelLibraryRegistryStore(new ObjectMapper());

		assertThat(store.loadActiveLibraryPath()).isNull();
	}
}
