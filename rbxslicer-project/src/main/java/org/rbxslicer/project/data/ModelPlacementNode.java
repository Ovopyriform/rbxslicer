package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/** A leaf placement: one model on the bed (or inside a group), with mesh data in {@code models/}. */
public final class ModelPlacementNode implements PlacementNode {

	/** Path within the ZIP archive, e.g. {@code "models/abc123-part.stl"} */
	public final String modelFile;
	public final String modelName;
	public final int extruder;
	public final ModelTransformData transform;

	@JsonCreator
	public ModelPlacementNode(
			@JsonProperty("modelFile") String modelFile,
			@JsonProperty("modelName") String modelName,
			@JsonProperty("extruder") int extruder,
			@JsonProperty("transform") ModelTransformData transform) {
		this.modelFile = modelFile;
		this.modelName = modelName;
		this.extruder = extruder;
		this.transform = transform;
	}

	@Override
	public ModelTransformData transform() {
		return transform;
	}
}
