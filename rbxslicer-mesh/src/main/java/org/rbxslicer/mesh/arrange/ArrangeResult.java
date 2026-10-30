package org.rbxslicer.mesh.arrange;

import java.util.List;

/**
 * What {@link BedArranger#arrange} decided, one {@link Placement} per input item, in input order.
 *
 * @param placements the outcome for each item
 */
public record ArrangeResult(List<Placement> placements)
{
	/**
	 * Where one item goes.
	 *
	 * @param id               the item's {@link ArrangeItem#id()}
	 * @param placed           {@code false} if the item fits nowhere in any allowed turn; the other
	 *                         fields are then meaningless and the item should be left where it is
	 * @param rotationDeltaDeg flat turn to add to the item's current turn, counter-clockwise from above
	 *                         (the {@code rotationTurn} sense), in {@code [0, 360)}
	 * @param centreX          where the centre of the turned item's bounding box lands, bed mm
	 * @param centreY          likewise, bed mm (Y = 0 is the front)
	 */
	public record Placement(String id, boolean placed, double rotationDeltaDeg, double centreX, double centreY)
	{
	}

	public long placedCount()
	{
		return placements.stream().filter(Placement::placed).count();
	}
}
