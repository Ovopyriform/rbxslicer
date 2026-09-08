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

	/** @return the active library's persisted id, or {@code null} if none was persisted */
	String loadActiveLibraryId();

	/** Persist the active library's id; {@code null} clears it. */
	void saveActiveLibraryId(String libraryId);

	/**
	 * Whether the bundled library {@code bundledId} (one of {@link ModelLibrary#BUNDLED_ID} and its
	 * curated siblings) should be opened by {@link ModelLibrary#openAllBundled(java.util.function.Predicate)}.
	 * No persisted preference for {@code bundledId} defaults to {@code true} — a bundled library
	 * loads unless the user has explicitly ejected it (see {@link ModelLibraryManager#closeLibrary}).
	 */
	boolean isBundledLibraryEnabled(String bundledId);

	/** Persist whether the bundled library {@code bundledId} should be opened at startup. */
	void setBundledLibraryEnabled(String bundledId, boolean enabled);
}
