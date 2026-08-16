package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A reference to one {@code org.rbxslicer.printprofile.RbxPrintProfile}, keyed the same way the
 * library itself keys profiles: {@code (headType, id)}. {@code id} may name a bundled quality
 * ({@code "draft"}/{@code "normal"}/{@code "fine"}), a user library profile ({@code "U..."}), or a
 * profile carried inside this project's own {@code profiles/} directory ({@code "P..."}) — this
 * record does not distinguish which; resolving it against the right source is the caller's job.
 */
public record ProfileRef(String headType, String id)
{
	@JsonCreator
	public ProfileRef(
			@JsonProperty("headType") String headType,
			@JsonProperty("id") String id)
	{
		this.headType = headType;
		this.id = id;
	}
}
