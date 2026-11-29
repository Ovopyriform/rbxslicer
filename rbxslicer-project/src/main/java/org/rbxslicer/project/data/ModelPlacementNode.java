package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** A leaf placement: one model on the bed (or inside a group), with mesh data in {@code models/}. */
public final class ModelPlacementNode implements PlacementNode {

	/** Path within the ZIP archive, e.g. {@code "models/abc123-part.stl"} */
	public final String modelFile;
	public final String modelName;
	public final int extruder;
	public final ModelTransformData transform;

	/** Path of the file {@code modelFile} was derived from (e.g. a STEP file), or {@code null}. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public final String originalFile;
	/** Which part of {@code originalFile} this model is; {@code null} exactly when {@code originalFile} is. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public final Integer originalPart;

	@JsonCreator
	public ModelPlacementNode(
			@JsonProperty("modelFile") String modelFile,
			@JsonProperty("modelName") String modelName,
			@JsonProperty("extruder") int extruder,
			@JsonProperty("transform") ModelTransformData transform,
			@JsonProperty("originalFile") String originalFile,
			@JsonProperty("originalPart") Integer originalPart) {
		this.modelFile = modelFile;
		this.modelName = modelName;
		this.extruder = extruder;
		this.transform = transform;
		this.originalFile = originalFile;
		this.originalPart = originalPart;
	}

	/** A model whose stored file is its own source. */
	public ModelPlacementNode(String modelFile, String modelName, int extruder, ModelTransformData transform) {
		this(modelFile, modelName, extruder, transform, null, null);
	}

	@Override
	public ModelTransformData transform() {
		return transform;
	}
}
