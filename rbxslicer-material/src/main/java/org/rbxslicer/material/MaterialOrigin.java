package org.rbxslicer.material;

/**
 * Where a material in the effective library came from, as classified by
 * {@link MaterialLibraryManager}.
 */
public enum MaterialOrigin
{
	/** Bundled default, no user override present. */
	DEFAULT,

	/** A bundled default shadowed by a user file sharing its id. */
	OVERRIDDEN,

	/** User-only material with no matching bundled default. */
	USER
}
