package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Which CuraEngine build produced a cached slice — mirrors
 * {@code org.rbxslicer.curaengine.CuraEngineManifest}'s {@code version}/{@code commit}, not a
 * dependency on that module (this module does not build/extract CuraEngine, only records what a
 * caller reports after slicing).
 */
public record EngineInfo(String version, String commit)
{
	@JsonCreator
	public EngineInfo(
			@JsonProperty("version") String version,
			@JsonProperty("commit") String commit)
	{
		this.version = version;
		this.commit = commit;
	}
}
