package org.rbxslicer.material;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Round-trip test for {@link PreferencesMaterialFavouritesStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the developer's
 * real favourites. Same discipline as
 * {@code org.rbxslicer.model.PreferencesModelFavouritesStoreTest}.
 */
class PreferencesMaterialFavouritesStoreTest
{
	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/materialfavourites").removeNode();
	}

	@Test
	void save_thenLoad_roundTripsEntries()
	{
		PreferencesMaterialFavouritesStore store = new PreferencesMaterialFavouritesStore();

		store.save(List.of("RBX-PLA-NT001", "U1234567890ABCDE"));

		assertThat(store.load()).containsExactlyInAnyOrder("RBX-PLA-NT001", "U1234567890ABCDE");
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesMaterialFavouritesStore store = new PreferencesMaterialFavouritesStore();

		store.save(List.of("RBX-PLA-NT001"));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesMaterialFavouritesStore store = new PreferencesMaterialFavouritesStore();

		assertThat(store.load()).isEmpty();
	}
}
