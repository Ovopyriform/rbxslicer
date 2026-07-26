package org.rbxslicer.postprocessor.nozzle;

import org.rbxslicer.postprocessor.node.RetractNode;

/** Pairs a retract with the nozzle in force when it was seen. Ported verbatim from {@code nouveau.RetractHolder}. */
public class RetractHolder
{
	private final RetractNode node;
	private final NozzleProxy nozzle;

	public RetractHolder(RetractNode node, NozzleProxy nozzle)
	{
		this.node = node;
		this.nozzle = nozzle;
	}

	public RetractNode getNode()
	{
		return node;
	}

	public NozzleProxy getNozzle()
	{
		return nozzle;
	}
}
