package org.rbxslicer.model;

/**
 * Where a {@link ModelLibrary} came from. Unlike {@code MaterialOrigin} in the sibling material
 * library, there is no {@code OVERRIDDEN} state — the bundled library is read-only and cannot be
 * shadowed by a user library sharing an id.
 */
public enum ModelOrigin
{
	/** The single bundled sample library, shipped in {@code src/main/resources/models/models.rbxmlib}. */
	BUNDLED,

	/** A library the user opened, stored at a path of their choosing. */
	USER
}
