package org.rbxslicer.postprocessor.node.iterator;

import org.rbxslicer.postprocessor.node.provider.IMovementProvider;

/**
 * Thrown when {@link ISupportsPrintTimeCalculation#timeToReach} cannot compute a duration between
 * two movements. Ported verbatim from the legacy {@code nodeFunctions.DurationCalculationException}.
 */
public class DurationCalculationException extends Exception
{
	private final IMovementProvider fromNode;
	private final IMovementProvider toNode;

	public DurationCalculationException(IMovementProvider fromNode, IMovementProvider toNode)
	{
		this.fromNode = fromNode;
		this.toNode = toNode;
	}

	public DurationCalculationException(String msg, IMovementProvider fromNode, IMovementProvider toNode)
	{
		super(msg);
		this.fromNode = fromNode;
		this.toNode = toNode;
	}

	public IMovementProvider getFromNode()
	{
		return fromNode;
	}

	public IMovementProvider getToNode()
	{
		return toNode;
	}
}
