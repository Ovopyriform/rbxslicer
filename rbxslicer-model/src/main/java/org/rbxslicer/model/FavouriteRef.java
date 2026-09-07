package org.rbxslicer.model;

import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A user's favourite: a qualified reference to one model, as stored by
 * {@link ModelFavouritesStore}. Model ids are unique only within their own library (see
 * {@link ModelLibraryManager#findById(String, String)}), so a favourite must name both.
 *
 * <p>Unlike the sibling persisted-ref DTOs in this reactor ({@link PersistedLibraryRef},
 * {@code PersistedPrinter}, {@code PersistedServer}), this one implements {@link #equals}/
 * {@link #hashCode} — favourites are set-valued, so de-duplicating by {@code (libraryId, modelId)}
 * is the whole point of the type.
 */
public final class FavouriteRef
{
	private final String libraryId;
	private final String modelId;

	@JsonCreator
	public FavouriteRef(
			@JsonProperty("libraryId") String libraryId,
			@JsonProperty("modelId") String modelId)
	{
		this.libraryId = libraryId;
		this.modelId = modelId;
	}

	public String getLibraryId() { return libraryId; }
	public String getModelId() { return modelId; }

	@Override
	public boolean equals(Object o)
	{
		if (this == o)
			return true;
		if (!(o instanceof FavouriteRef other))
			return false;
		return Objects.equals(libraryId, other.libraryId) && Objects.equals(modelId, other.modelId);
	}

	@Override
	public int hashCode()
	{
		return Objects.hash(libraryId, modelId);
	}

	@Override
	public String toString()
	{
		return "FavouriteRef{libraryId='" + libraryId + "', modelId='" + modelId + "'}";
	}
}
