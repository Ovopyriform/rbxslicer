package org.rbxslicer.postprocessor.nozzle;

import org.rbxslicer.postprocessor.node.provider.IMovementProvider;

/** Ported verbatim from the legacy {@code nouveau.SearchSegment}. */
public class SearchSegment
{
	private final IMovementProvider startNode;
	private final IMovementProvider endNode;

	public SearchSegment(IMovementProvider startNode, IMovementProvider endNode)
	{
		this.startNode = startNode;
		this.endNode = endNode;
	}

	public IMovementProvider getStartNode()
	{
		return startNode;
	}

	public IMovementProvider getEndNode()
	{
		return endNode;
	}
}
