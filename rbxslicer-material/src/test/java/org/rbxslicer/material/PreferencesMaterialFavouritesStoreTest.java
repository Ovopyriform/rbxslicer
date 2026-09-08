package org.rbxslicer.material;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Round-trip test for {@link PreferencesMaterialFavouritesStore} against a throwaway
 * {@link Preferences} node under a {@code /org/rbxslicer/test/...} path — never the real
 * {@code /org/rbxslicer/materialfavourites} node the production constructor resolves, via the
 * package-private test seam constructor — so this can never touch, let alone wipe, this machine's
 * real favourites. Wiped before and after each test regardless, since the node is still a real OS
 * preferences node that could carry leftover state from a previous crashed run.
 */
class PreferencesMaterialFavouritesStoreTest
{
	private static final String TEST_NODE = "/org/rbxslicer/test/materialfavourites";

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

	private static PreferencesMaterialFavouritesStore newStore()
	{
		return new PreferencesMaterialFavouritesStore(Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void save_thenLoad_roundTripsEntries()
	{
		PreferencesMaterialFavouritesStore store = newStore();

		store.save(List.of("RBX-PLA-NT001", "U1234567890ABCDE"));

		assertThat(store.load()).containsExactlyInAnyOrder("RBX-PLA-NT001", "U1234567890ABCDE");
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesMaterialFavouritesStore store = newStore();

		store.save(List.of("RBX-PLA-NT001"));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesMaterialFavouritesStore store = newStore();

		assertThat(store.load()).isEmpty();
	}
}
