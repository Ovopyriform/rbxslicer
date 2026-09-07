package org.rbxslicer.material;

import java.util.List;

/**
 * Persists the set of material ids {@link MaterialLibraryManager} tracks as favourited.
 * Deliberately without an {@code I} prefix — matches the sibling persistence-store interfaces this
 * pattern is cloned from ({@code ModelFavouritesStore}, {@code ProjectRegistryStore},
 * {@code RegisteredPrinterStore}), which don't use one either.
 *
 * <p>A favourite here is a bare id, not a qualified reference — unlike {@code rbxslicer-model}'s
 * {@code FavouriteRef} (a {@code (libraryId, modelId)} pair, needed because model ids are only
 * unique within their own library). A material id is global across {@link MaterialOrigin#DEFAULT}/
 * {@link MaterialOrigin#OVERRIDDEN}/{@link MaterialOrigin#USER} — an override reuses the shadowed
 * default's id verbatim — so there is nothing to qualify it with.
 */
public interface MaterialFavouritesStore
{
	/** The persisted set of favourited material ids, in no particular order. */
	List<String> load();

	/** Replace the persisted set of favourites with {@code ids}. */
	void save(List<String> ids);
}
