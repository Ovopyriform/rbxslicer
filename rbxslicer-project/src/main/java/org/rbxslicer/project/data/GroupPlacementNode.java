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
	/** Only ever {@link GroupOrigin#USER} or {@code null}: a {@code null} reads as {@link GroupOrigin#SPLIT}, so files written before the field existed are unchanged. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public final GroupOrigin origin;
	/** Only ever {@code true} or {@code null}: a {@code null} reads as unlocked, so files written before the field existed are unchanged. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public final Boolean locked;

	@JsonCreator
	public GroupPlacementNode(
			@JsonProperty("name") String name,
			@JsonProperty("transform") ModelTransformData transform,
			@JsonProperty("children") List<PlacementNode> children,
			@JsonProperty("origin") GroupOrigin origin,
			@JsonProperty("locked") Boolean locked) {
		this.name = name;
		this.transform = transform;
		this.children = children != null ? children : new ArrayList<>();
		this.origin = origin == GroupOrigin.SPLIT ? null : origin;
		this.locked = Boolean.TRUE.equals(locked) ? Boolean.TRUE : null;
	}

	/** An unlocked group of the given origin. */
	public GroupPlacementNode(String name, ModelTransformData transform, List<PlacementNode> children, GroupOrigin origin) {
		this(name, transform, children, origin, null);
	}

	/** A named {@link GroupOrigin#SPLIT} group. */
	public GroupPlacementNode(String name, ModelTransformData transform, List<PlacementNode> children) {
		this(name, transform, children, null);
	}

	/** An unnamed {@link GroupOrigin#SPLIT} group. */
	public GroupPlacementNode(ModelTransformData transform, List<PlacementNode> children) {
		this(null, transform, children, null);
	}

	/** How this group came to be; {@link GroupOrigin#SPLIT} unless stored as user-made. */
	public GroupOrigin origin() {
		return origin != null ? origin : GroupOrigin.SPLIT;
	}

	/** Whether the user locked this group; see {@link org.rbxslicer.project.api.IProjectModel#isLocked()}. */
	public boolean isLocked() {
		return Boolean.TRUE.equals(locked);
	}

	@Override
	public ModelTransformData transform() {
		return transform;
	}
}
