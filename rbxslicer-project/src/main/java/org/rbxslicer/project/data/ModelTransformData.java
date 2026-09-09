package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A bed placement: translation, per-axis scale, and the lean/twist/turn rotation triple. See
 * {@code rbxslicer-parent/COORDINATES.md} for the single authoritative statement of this
 * reactor's coordinate system (right-handed, {@code Z}-up) and each rotation's sign convention.
 */
public class ModelTransformData {

	/** Position on the {@code X} axis (bed width), mm. */
	public final double x;
	/** Position on the {@code Y} axis (bed depth), mm. */
	public final double y;
	/** Position on the {@code Z} axis (height), mm. */
	public final double z;
	/** Scale on {@code X}, ratio (1.0 = original size). */
	public final double xScale;
	/** Scale on {@code Y}, ratio (1.0 = original size). */
	public final double yScale;
	/** Scale on {@code Z}, ratio (1.0 = original size). */
	public final double zScale;
	/** Turn (yaw): rotation about {@code Z}, degrees, {@code +X} toward {@code +Y}. Outermost — always a flat spin about the world vertical. */
	public final double rotationTurn;
	/** Lean (pitch): rotation about {@code X}, degrees, {@code +Y} toward {@code +Z}. Innermost. */
	public final double rotationLean;
	/** Twist (roll): rotation about {@code Y}, degrees, {@code +Z} toward {@code +X}. Applied after lean, before turn. */
	public final double rotationTwist;

	@JsonCreator
	public ModelTransformData(
			@JsonProperty("x") double x,
			@JsonProperty("y") double y,
			@JsonProperty("z") double z,
			@JsonProperty("xScale") double xScale,
			@JsonProperty("yScale") double yScale,
			@JsonProperty("zScale") double zScale,
			@JsonProperty("rotationTurn") double rotationTurn,
			@JsonProperty("rotationLean") double rotationLean,
			@JsonProperty("rotationTwist") double rotationTwist) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.xScale = xScale;
		this.yScale = yScale;
		this.zScale = zScale;
		this.rotationTurn = rotationTurn;
		this.rotationLean = rotationLean;
		this.rotationTwist = rotationTwist;
	}
}
