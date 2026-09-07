package org.rbxslicer.model;

import java.util.List;

/**
 * Persists the set of models {@link ModelLibraryManager} tracks as favourited. Deliberately
 * without an {@code I} prefix — matches {@link ModelLibraryRegistryStore} and the sibling
 * persistence-store interfaces this pattern is cloned from ({@code ProjectRegistryStore},
 * {@code RegisteredPrinterStore}), which don't use one either.
 */
public interface ModelFavouritesStore
{
	/** The persisted set of favourites, in no particular order. */
	List<FavouriteRef> load();

	/** Replace the persisted set of favourites with {@code refs}. */
	void save(List<FavouriteRef> refs);
}
