package org.rbxslicer.printhead;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A print head as it appears in the effective library, paired with its {@link PrintHeadOrigin}.
 * {@code head} is the effective value — for a {@link PrintHeadOrigin#OVERRIDDEN} entry this is
 * the user's copy, not the bundled default it shadows.
 */
public final class PrintHeadEntry
{
	private final RbxPrintHead head;
	private final PrintHeadOrigin origin;

	@JsonCreator
	public PrintHeadEntry(
			@JsonProperty("head") RbxPrintHead head,
			@JsonProperty("origin") PrintHeadOrigin origin)
	{
		this.head = head;
		this.origin = origin;
	}

	public RbxPrintHead getHead() { return head; }
	public PrintHeadOrigin getOrigin() { return origin; }

	/** Whether this entry can be edited/saved as a user print head — true for anything not {@code DEFAULT}. */
	@JsonIgnore
	public boolean isMutable() { return origin != PrintHeadOrigin.DEFAULT; }

	/** Whether deleting the user file behind this entry restores a bundled default. */
	@JsonIgnore
	public boolean isResettable() { return origin == PrintHeadOrigin.OVERRIDDEN; }

	/** Whether the user file behind this entry can be deleted at all. */
	@JsonIgnore
	public boolean isDeletable() { return origin != PrintHeadOrigin.DEFAULT; }

	@Override
	public String toString()
	{
		return "PrintHeadEntry{" + "head=" + head + ", origin=" + origin + '}';
	}
}
