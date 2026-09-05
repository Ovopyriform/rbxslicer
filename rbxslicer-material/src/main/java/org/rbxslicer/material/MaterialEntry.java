package org.rbxslicer.material;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A material as it appears in the effective library, paired with its {@link MaterialOrigin}.
 * {@code material} is the effective value — for an {@link MaterialOrigin#OVERRIDDEN} entry this
 * is the user's copy, not the bundled default it shadows; that shadowed default is retained
 * separately as {@link #getOriginalMaterial()}.
 */
public final class MaterialEntry
{
	private final RbxMaterial material;
	private final MaterialOrigin origin;
	private final RbxMaterial originalMaterial;

	/** Constructs a {@code DEFAULT} or {@code USER} entry, which have no shadowed original. */
	public MaterialEntry(RbxMaterial material, MaterialOrigin origin)
	{
		this(material, origin, null);
	}

	@JsonCreator
	public MaterialEntry(
			@JsonProperty("material") RbxMaterial material,
			@JsonProperty("origin") MaterialOrigin origin,
			@JsonProperty("originalMaterial") RbxMaterial originalMaterial)
	{
		this.material = material;
		this.origin = origin;
		this.originalMaterial = originalMaterial;
	}

	public RbxMaterial getMaterial() { return material; }
	public MaterialOrigin getOrigin() { return origin; }

	/**
	 * The bundled default this entry shadows, if {@link #getOrigin()} is
	 * {@link MaterialOrigin#OVERRIDDEN} — {@code null} otherwise.
	 */
	public RbxMaterial getOriginalMaterial() { return originalMaterial; }

	/**
	 * Whether a user file already backs this entry — true for anything not {@code DEFAULT}.
	 * Editing a {@code DEFAULT} entry is still permitted: doing so writes a user override and
	 * promotes it to {@code OVERRIDDEN}. This flag answers "is there a user file already",
	 * not "may this be edited" — a consumer gating an edit affordance on it would make bundled
	 * materials uneditable, which is not the intent.
	 */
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
