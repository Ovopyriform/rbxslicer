package org.rbxslicer.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The {@code manifest.json} entry of a {@code .rbxmlib} archive: a format version plus the
 * catalog metadata for every model stored in the archive. See {@link RbxmlibArchive}.
 */
public final class RbxmlibManifest
{
	private final int version;
	private final List<RbxModel> models;

	@JsonCreator
	public RbxmlibManifest(
			@JsonProperty("version") int version,
			@JsonProperty("models") List<RbxModel> models)
	{
		this.version = version;
		this.models = models == null ? List.of() : List.copyOf(models);
	}

	public int getVersion() { return version; }

	public List<RbxModel> getModels() { return models; }
}
