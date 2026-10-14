package org.rbxslicer.project.data;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** A group placement: a transform applied to a set of children, which may themselves be groups. */
public final class GroupPlacementNode implements PlacementNode {

	/** The group's display name; {@code null} when none was stored (a file written before groups were named). */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public final String name;
	public final ModelTransformData transform;
	public final List<PlacementNode> children;

	@JsonCreator
	public GroupPlacementNode(
			@JsonProperty("name") String name,
			@JsonProperty("transform") ModelTransformData transform,
			@JsonProperty("children") List<PlacementNode> children) {
		this.name = name;
		this.transform = transform;
		this.children = children != null ? children : new ArrayList<>();
	}

	/** An unnamed group. */
	public GroupPlacementNode(ModelTransformData transform, List<PlacementNode> children) {
		this(null, transform, children);
	}

	@Override
	public ModelTransformData transform() {
		return transform;
	}
}
