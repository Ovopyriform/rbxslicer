package org.rbxslicer.printprofile;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/** A print profile paired with how it was resolved into the effective library. */
public final class PrintProfileEntry
{
	private final RbxPrintProfile profile;
	private final PrintProfileOrigin origin;

	@JsonCreator
	public PrintProfileEntry(
			@JsonProperty("profile") RbxPrintProfile profile,
			@JsonProperty("origin") PrintProfileOrigin origin)
	{
		this.profile = profile;
		this.origin = origin;
	}

	public RbxPrintProfile getProfile() { return profile; }
	public PrintProfileOrigin getOrigin() { return origin; }

	@JsonIgnore
	public boolean isMutable() { return origin != PrintProfileOrigin.DEFAULT; }

	@JsonIgnore
	public boolean isResettable() { return origin == PrintProfileOrigin.OVERRIDDEN; }

	@JsonIgnore
	public boolean isDeletable() { return origin != PrintProfileOrigin.DEFAULT; }
}
