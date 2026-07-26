package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.node.iterator.DurationCalculationException;
import org.rbxslicer.postprocessor.node.iterator.ISupportsPrintTimeCalculation;
import org.rbxslicer.postprocessor.node.provider.Feedrate;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;
import org.rbxslicer.postprocessor.node.provider.Movement;

/**
 * A non-extruding {@code G1} move. The only {@link IMergeableWithToolchange} implementer besides
 * {@link LayerChangeDirectiveNode} — a tool change onto the outgoing tool-select's last child, if
 * that child is a travel, fuses onto this move rather than emitting a separate {@code T<n>} line
 * (§7 of {@code GCODE_POSTPROCESSING.md}). Ported verbatim from the legacy {@code nodes.TravelNode}.
 */
public class TravelNode extends GCodeEventNode
		implements IMovementProvider, IFeedrateProvider, ISupportsPrintTimeCalculation, IRenderable,
		IMergeableWithToolchange
{
	private Movement movement = new Movement();
	private Feedrate feedrate = new Feedrate();

	private boolean isToolChangeRequired = false;
	private int toolNumber;

	// Travel events should always use G1.
	@Override
	public String renderForOutput()
	{
		StringBuilder stringToReturn = new StringBuilder();

		if (isToolChangeRequired)
		{
			stringToReturn.append('T');
			stringToReturn.append(toolNumber);
			stringToReturn.append(' ');
		}
		else
		{
			stringToReturn.append("G1 ");
		}

		stringToReturn.append(feedrate.renderForOutput());
		stringToReturn.append(' ');
		stringToReturn.append(movement.renderForOutput());
		stringToReturn.append(' ');
		stringToReturn.append(getCommentText());

		return stringToReturn.toString();
	}

	@Override
	public Movement getMovement()
	{
		return movement;
	}

	@Override
	public Feedrate getFeedrate()
	{
		return feedrate;
	}

	@Override
	public void changeToolDuringMovement(int toolNumber)
	{
		isToolChangeRequired = true;
		this.toolNumber = toolNumber;
	}

	@Override
	public double timeToReach(IMovementProvider destinationNode) throws DurationCalculationException
	{
		Vec2 source = movement.toVec2();
		Vec2 destination = new Vec2(destinationNode.getMovement().getX(), destinationNode.getMovement().getY());

		double distance = source.distance(destination);

		double time = distance / feedrate.getFeedRate_mmPerSec();

		if (time < 0)
		{
			throw new DurationCalculationException(this, destinationNode);
		}

		return time;
	}

	public TravelNode copy()
	{
		TravelNode returnedNode = new TravelNode();
		returnedNode.movement = movement.copy();
		returnedNode.feedrate = feedrate.copy();
		returnedNode.setCommentText(getCommentText());

		return returnedNode;
	}
}
