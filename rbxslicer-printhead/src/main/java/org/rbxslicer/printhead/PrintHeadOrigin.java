package org.rbxslicer.printhead;

/**
 * Where a print head in the effective library came from, as classified by
 * {@link PrintHeadLibraryManager}.
 */
public enum PrintHeadOrigin
{
	/** Bundled default, no user override present. */
	DEFAULT,

	/** A bundled default shadowed by a user file sharing its id. */
	OVERRIDDEN,

	/** User-only print head with no matching bundled default. */
	USER
}
