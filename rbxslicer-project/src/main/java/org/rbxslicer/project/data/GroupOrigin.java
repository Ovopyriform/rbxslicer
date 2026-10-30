package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How a group node came to be, which decides how it may be rearranged: a {@link #SPLIT} group is
 * one imported model that was cut into its connected pieces, so its parts must never move relative
 * to one another; a {@link #USER} group was made by gathering several models, so its members are
 * free to be packed separately if the user's arrange preferences say so.
 *
 * <p>Stored as the lowercase name on a {@link GroupPlacementNode}, and only for {@link #USER} — a
 * group without it reads as {@link #SPLIT}, which is what every group written before the field
 * existed was.
 */
public enum GroupOrigin {
	SPLIT("split"),
	USER("user");

	private final String wire;

	GroupOrigin(String wire) {
		this.wire = wire;
	}

	@JsonValue
	public String wire() {
		return wire;
	}

	@JsonCreator
	public static GroupOrigin fromWire(String wire) {
		for (GroupOrigin origin : values())
			if (origin.wire.equals(wire))
				return origin;
		throw new IllegalArgumentException("Unknown group origin: " + wire);
	}
}
