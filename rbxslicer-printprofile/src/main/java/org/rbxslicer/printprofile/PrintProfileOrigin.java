package org.rbxslicer.printprofile;

/**
 * How a print profile was resolved into the effective library — mirrors
 * {@code org.rbxslicer.printhead.PrintHeadOrigin} / {@code org.rbxslicer.material.MaterialOrigin}.
 */
public enum PrintProfileOrigin
{
	/** Loaded from the bundled classpath resources, no user file shadows it. */
	DEFAULT,

	/** A bundled default whose id is shadowed by a user file of the same (headType, id). */
	OVERRIDDEN,

	/** A user file with no matching bundled default. */
	USER,

	/** Carried inside an open project's own archive; never present in a {@link PrintProfileLibraryManager}. */
	PROJECT
}
