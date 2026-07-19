package org.rbxslicer.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A model as it appears in the effective library, paired with its {@link ModelOrigin}.
 */
public final class ModelEntry
{
	private final RbxModel model;
	private final ModelOrigin origin;

	@JsonCreator
	public ModelEntry(
			@JsonProperty("model") RbxModel model,
			@JsonProperty("origin") ModelOrigin origin)
	{
		this.model = model;
		this.origin = origin;
	}

	public RbxModel getModel() { return model; }
	public ModelOrigin getOrigin() { return origin; }

	/** Whether this entry's catalog metadata can be edited — true for {@code USER}, false for {@code BUNDLED}. */
	@JsonIgnore
	public boolean isMutable() { return origin == ModelOrigin.USER; }

	/** Whether this entry can be removed from the library — true for {@code USER}, false for {@code BUNDLED}. */
	@JsonIgnore
	public boolean isDeletable() { return origin == ModelOrigin.USER; }

	@Override
	public String toString()
	{
		return "ModelEntry{" + "model=" + model + ", origin=" + origin + '}';
	}
}
