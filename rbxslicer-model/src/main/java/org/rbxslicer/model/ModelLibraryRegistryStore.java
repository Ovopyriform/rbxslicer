package org.rbxslicer.model;

import java.util.List;

/**
 * Persists the set of user libraries {@link ModelLibraryManager} has open, and which one is
 * active. Deliberately without an {@code I} prefix — matches the sibling persistence-store
 * interfaces this pattern is cloned from ({@code ProjectRegistryStore}, {@code RegisteredPrinterStore}),
 * which don't use one either.
 */
public interface ModelLibraryRegistryStore
{
	/** The persisted set of open user libraries, in no particular order. */
	List<PersistedLibraryRef> load();

	/** Replace the persisted set of open user libraries with {@code refs}. */
	void save(List<PersistedLibraryRef> refs);

	/** @return the active library's persisted path, or {@code null} if none was persisted */
	String loadActiveLibraryPath();

	/** Persist the active library's path; {@code null} clears it. */
	void saveActiveLibraryPath(String path);
}
