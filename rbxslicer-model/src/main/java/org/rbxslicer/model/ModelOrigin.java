package org.rbxslicer.model;

/**
 * Where a model in the effective library came from, as classified by {@link ModelLibraryManager}.
 * Unlike {@code MaterialOrigin} in the sibling material library, there is no {@code OVERRIDDEN}
 * state — bundled samples are read-only and cannot be shadowed by a user model sharing their id.
 */
public enum ModelOrigin
{
	/** Bundled sample, shipped in {@code src/main/resources/models/models.rbxmlib}. */
	BUNDLED,

	/** User-added model, stored in the user's {@code library.rbxmlib}. */
	USER
}
