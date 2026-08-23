package org.rbxslicer.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One persisted reference to a user library the user chose to open, as stored by
 * {@link ModelLibraryRegistryStore}. {@code displayName} is a cached label — the authoritative
 * name, once the library is actually opened, is {@link ModelLibrary#getDisplayName()}.
 */
public final class PersistedLibraryRef
{
	private final String path;
	private final String displayName;

	@JsonCreator
	public PersistedLibraryRef(
			@JsonProperty("path") String path,
			@JsonProperty("displayName") String displayName)
	{
		this.path = path;
		this.displayName = displayName;
	}

	public String getPath() { return path; }
	public String getDisplayName() { return displayName; }
}
