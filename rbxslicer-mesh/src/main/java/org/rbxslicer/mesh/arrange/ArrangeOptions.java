package org.rbxslicer.mesh.arrange;

import java.util.Objects;

/**
 * What {@link BedArranger} may do and how tightly it packs.
 *
 * @param spacingMm minimum gap between any two arranged items, in mm; 0 lets them touch
 * @param rotation  which flat turns about the build plate's vertical axis may be tried
 * @param anchor    where the packed cluster ends up on the bed
 * @param cellMm    side of the occupancy grid's square cells; the packing is exact to about one cell,
 *                  so a gap is {@code spacingMm} plus up to one cell
 */
public record ArrangeOptions(double spacingMm, RotationMode rotation, Anchor anchor, double cellMm)
{
	/** The cell size the three-argument constructor uses. */
	public static final double DEFAULT_CELL_MM = 1.0;

	/** The flat turns {@link BedArranger} tries for an item, each added to the turn it already has. */
	public enum RotationMode
	{
		/** Keep every item's turn. */
		NONE,
		/** The item's own turn, and a further quarter turn (90 degrees). */
		QUARTER,
		/** Every 15 degrees. */
		FINE_15
	}

	/** Where the packed cluster's bounding box sits on the bed. Y = 0 is the front. */
	public enum Anchor
	{
		CENTRE,
		FRONT_LEFT,
		FRONT_RIGHT,
		BACK_LEFT,
		BACK_RIGHT
	}

	public ArrangeOptions
	{
		Objects.requireNonNull(rotation, "rotation");
		Objects.requireNonNull(anchor, "anchor");
		if (!Double.isFinite(spacingMm) || spacingMm < 0)
			throw new IllegalArgumentException("spacingMm must be finite and not negative: " + spacingMm);
		if (!Double.isFinite(cellMm) || cellMm <= 0)
			throw new IllegalArgumentException("cellMm must be finite and positive: " + cellMm);
	}

	public ArrangeOptions(double spacingMm, RotationMode rotation, Anchor anchor)
	{
		this(spacingMm, rotation, anchor, DEFAULT_CELL_MM);
	}
}
