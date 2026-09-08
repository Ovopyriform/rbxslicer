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
 * Round-trip test for {@link PreferencesModelFavouritesStore} against a throwaway
 * {@link Preferences} node under a {@code /org/rbxslicer/test/...} path — never the real
 * {@code /org/rbxslicer/modelfavourites} node the production constructor resolves, via the
 * package-private test seam constructor — so this can never touch, let alone wipe, the user's real
 * favourites. Same discipline as {@link PreferencesModelLibraryRegistryStoreTest}, including the
 * before-each wipe: this is still a real OS preferences node (just not the production one), so a
 * "fresh node" test must not assume it starts empty on its own (e.g. leftover state from a
 * previous crashed run).
 */
class PreferencesModelFavouritesStoreTest
{
	private static final String TEST_NODE = "/org/rbxslicer/test/modelfavourites";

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

	private static PreferencesModelFavouritesStore newStore()
	{
		return new PreferencesModelFavouritesStore(new ObjectMapper(), Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void save_thenLoad_roundTripsEntries()
	{
		PreferencesModelFavouritesStore store = newStore();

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
		PreferencesModelFavouritesStore store = newStore();

		store.save(List.of(new FavouriteRef("lib-1", "M000000000000001")));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesModelFavouritesStore store = newStore();

		assertThat(store.load()).isEmpty();
	}
}
