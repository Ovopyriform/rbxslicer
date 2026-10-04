package org.rbxslicer.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The {@code manifest.json} entry of a {@code .rbxmlib} archive: a format version, the library's
 * own {@code libraryId}/{@code name}/{@code description} metadata, and the catalog metadata for
 * every model stored in the archive. See {@link RbxmlibArchive}.
 *
 * <p>{@code libraryId} is a minted identifier (a random UUID string) distinct from the archive's
 * file path — see {@link ModelLibrary#getId()}. Introduced in format version 2; {@code null} on a
 * version-1 manifest that hasn't been backfilled yet (see {@link RbxmlibArchive#ensureLibraryId}).
 *
 * <p>{@code name}/{@code description} are nullable — an archive created before this metadata
 * existed, or whose caller declined to set it, has neither; {@link ModelLibrary#getDisplayName()}
 * falls back to the archive's file name in that case. Edited via
 * {@link RbxmlibArchive#updateLibraryMetadata}.
 *
 * <p>{@code colour} is the library's own accent colour, an RGB hex string (written bare, e.g.
 * {@code "639922"}; the legacy {@code "#639922"} spelling is still read) matching the {@code rbxslicer Design system}'s library-list "dot" — nullable, {@code null} for
 * an archive that never had one set (every user library, until an editing path for it exists).
 */
public final class RbxmlibManifest
{
	private final int version;
	private final String libraryId;
	private final String name;
	private final String description;
	private final String colour;
	private final List<RbxModel> models;

	@JsonCreator
	public RbxmlibManifest(
			@JsonProperty("version") int version,
			@JsonProperty("libraryId") String libraryId,
			@JsonProperty("name") String name,
			@JsonProperty("description") String description,
			@JsonProperty("colour") String colour,
			@JsonProperty("models") List<RbxModel> models)
	{
		this.version = version;
		this.libraryId = libraryId;
		this.name = name;
		this.description = description;
		this.colour = colour;
		this.models = models == null ? List.of() : List.copyOf(models);
	}

	public int getVersion() { return version; }

	/** The library's own minted identifier, or {@code null} on an unbackfilled version-1 manifest. */
	public String getLibraryId() { return libraryId; }

	/** Library-level display name, or {@code null} if never set. */
	public String getName() { return name; }

	/** Library-level description, or {@code null} if never set. */
	public String getDescription() { return description; }

	/** Library-level accent colour, an RGB hex string (e.g. {@code "#639922"}), or {@code null} if never set. */
	public String getColour() { return colour; }

	public List<RbxModel> getModels() { return models; }

	/** This manifest with {@code models} replacing its model list; every other field carried over. */
	public RbxmlibManifest withModels(List<RbxModel> models)
	{
		return new RbxmlibManifest(version, libraryId, name, description, colour, models);
	}
}
