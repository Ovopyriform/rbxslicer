package org.rbxslicer.project.data;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/** A group placement: a transform applied to a set of children, which may themselves be groups. */
public final class GroupPlacementNode implements PlacementNode {

	public final ModelTransformData transform;
	public final List<PlacementNode> children;

	@JsonCreator
	public GroupPlacementNode(
			@JsonProperty("transform") ModelTransformData transform,
			@JsonProperty("children") List<PlacementNode> children) {
		this.transform = transform;
		this.children = children != null ? children : new ArrayList<>();
	}

	@Override
	public ModelTransformData transform() {
		return transform;
	}
}
