package org.rbxslicer.material;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A material as it appears in the effective library, paired with its {@link MaterialOrigin}.
 * {@code material} is the effective value — for an {@link MaterialOrigin#OVERRIDDEN} entry this
 * is the user's copy, not the bundled default it shadows.
 */
public final class MaterialEntry
{
	private final RbxMaterial material;
	private final MaterialOrigin origin;

	@JsonCreator
	public MaterialEntry(
			@JsonProperty("material") RbxMaterial material,
			@JsonProperty("origin") MaterialOrigin origin)
	{
		this.material = material;
		this.origin = origin;
	}

	public RbxMaterial getMaterial() { return material; }
	public MaterialOrigin getOrigin() { return origin; }

	/** Whether this entry can be edited/saved as a user material — true for anything not {@code DEFAULT}. */
	@JsonIgnore
	public boolean isMutable() { return origin != MaterialOrigin.DEFAULT; }

	/** Whether deleting the user file behind this entry restores a bundled default. */
	@JsonIgnore
	public boolean isResettable() { return origin == MaterialOrigin.OVERRIDDEN; }

	/** Whether the user file behind this entry can be deleted at all. */
	@JsonIgnore
	public boolean isDeletable() { return origin != MaterialOrigin.DEFAULT; }

	@Override
	public String toString()
	{
		return "MaterialEntry{" + "material=" + material + ", origin=" + origin + '}';
	}
}
