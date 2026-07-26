package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.node.iterator.DurationCalculationException;
import org.rbxslicer.postprocessor.node.iterator.ISupportsPrintTimeCalculation;
import org.rbxslicer.postprocessor.node.provider.Extrusion;
import org.rbxslicer.postprocessor.node.provider.Feedrate;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;
import org.rbxslicer.postprocessor.node.provider.Movement;
import org.rbxslicer.postprocessor.node.provider.NozzlePosition;

/**
 * A {@code G1} extrusion move — the workhorse node the nozzle-close/open logic and the
 * time/volume estimator both operate on. Ported verbatim from the legacy {@code nodes.ExtrusionNode}.
 */
public class ExtrusionNode extends GCodeEventNode
		implements IExtrusionProvider, IMovementProvider, IFeedrateProvider, INozzlePositionProvider,
		ISupportsPrintTimeCalculation, IRenderable
{
	private Extrusion extrusion = new Extrusion();
	private Movement movement = new Movement();
	private Feedrate feedrate = new Feedrate();
	private NozzlePosition nozzlePosition = new NozzlePosition();

	/** Populated when a close is inserted just before this node — see {@code GCODE_POSTPROCESSING.md} §8. */
	private double elidedExtrusion = 0;

	@Override
	public Extrusion getExtrusion()
	{
		return extrusion;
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
	public NozzlePosition getNozzlePosition()
	{
		return nozzlePosition;
	}

	public double getElidedExtrusion()
	{
		return elidedExtrusion;
	}

	public void setElidedExtrusion(double elidedExtrusion)
	{
		this.elidedExtrusion = elidedExtrusion;
	}

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();

		stringToOutput.append("G1 ");

		String feedrateString = feedrate.renderForOutput();
		stringToOutput.append(feedrateString);
		if (feedrateString.length() > 0)
		{
			stringToOutput.append(' ');
		}

		String movementString = movement.renderForOutput();
		stringToOutput.append(movementString);
		if (movementString.length() > 0)
		{
			stringToOutput.append(' ');
		}

		String extrusionString = extrusion.renderForOutput();
		stringToOutput.append(extrusionString);
		if (extrusionString.length() > 0)
		{
			stringToOutput.append(' ');
		}

		String nozzlePositionString = nozzlePosition.renderForOutput();
		stringToOutput.append(nozzlePositionString);
		if (nozzlePositionString.length() > 0)
		{
			stringToOutput.append(' ');
		}

		stringToOutput.append(getCommentText());

		return stringToOutput.toString().trim();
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

	/**
	 * <b>Q-f:</b> {@code setCommentText(getCommentText())} round-trips the already-rendered
	 * comment form (which already carries a leading {@code ;}), so repeated copying accumulates
	 * {@code ;;}. Kept deliberately — see {@code PORTING_LEDGER.md} Q-f.
	 */
	public ExtrusionNode copy()
	{
		ExtrusionNode returnedNode = new ExtrusionNode();
		returnedNode.extrusion = extrusion.copy();
		returnedNode.movement = movement.copy();
		returnedNode.feedrate = feedrate.copy();
		returnedNode.nozzlePosition = nozzlePosition.copy();
		returnedNode.setCommentText(getCommentText());

		return returnedNode;
	}
}
