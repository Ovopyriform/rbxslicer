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
 * Round-trip test for {@link PreferencesModelFavouritesStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the user's real
 * favourites. Same discipline as {@link PreferencesModelLibraryRegistryStoreTest}, including the
 * before-each wipe: this is the same real, per-user OS preferences node the production app reads
 * and writes, so a "fresh node" test must not assume it starts empty on its own.
 */
class PreferencesModelFavouritesStoreTest
{
	@BeforeEach
	void cleanNode() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/modelfavourites").removeNode();
	}

	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/modelfavourites").removeNode();
	}

	@Test
	void save_thenLoad_roundTripsEntries()
	{
		PreferencesModelFavouritesStore store = new PreferencesModelFavouritesStore(new ObjectMapper());

		store.save(List.of(
				new FavouriteRef("lib-1", "M000000000000001"),
				new FavouriteRef("lib-2", "M000000000000002")));

		List<FavouriteRef> loaded = store.load();

		assertThat(loaded).hasSize(2);
		assertThat(loaded).anySatisfy(ref ->
		{
			assertThat(ref.getLibraryId()).isEqualTo("lib-1");
			assertThat(ref.getModelId()).isEqualTo("M000000000000001");
		});
		assertThat(loaded).anySatisfy(ref ->
		{
			assertThat(ref.getLibraryId()).isEqualTo("lib-2");
			assertThat(ref.getModelId()).isEqualTo("M000000000000002");
		});
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesModelFavouritesStore store = new PreferencesModelFavouritesStore(new ObjectMapper());

		store.save(List.of(new FavouriteRef("lib-1", "M000000000000001")));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesModelFavouritesStore store = new PreferencesModelFavouritesStore(new ObjectMapper());

		assertThat(store.load()).isEmpty();
	}
}
