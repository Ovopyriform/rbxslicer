package org.rbxslicer.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One persisted reference to a user library the user chose to open, as stored by
 * {@link ModelLibraryRegistryStore}. {@code displayName} is a cached label — the authoritative
 * name, once the library is actually opened, is {@link ModelLibrary#getDisplayName()}.
 *
 * <p>{@code libraryId} is a cached copy of {@link ModelLibrary#getId()} at persist time —
 * nullable, since an entry saved before this field existed has none. It exists so
 * {@link ModelLibraryManager#restore()} can prune favourites for a library it is dropping because
 * the archive file is gone: at that point the archive can't be reopened to read its id back off
 * disk, so the id has to have been cached here already.
 */
public final class PersistedLibraryRef
{
	private final String path;
	private final String displayName;
	private final String libraryId;

	@JsonCreator
	public PersistedLibraryRef(
			@JsonProperty("path") String path,
			@JsonProperty("displayName") String displayName,
			@JsonProperty("libraryId") String libraryId)
	{
		this.path = path;
		this.displayName = displayName;
		this.libraryId = libraryId;
	}

	public String getPath() { return path; }
	public String getDisplayName() { return displayName; }

	/** Cached library id at persist time, or {@code null} for an entry saved before this field existed. */
	public String getLibraryId() { return libraryId; }
}
