package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * Marks the start of an object (a {@code T<n>} line preceded by at least one section). Ported
 * verbatim from the legacy {@code nodes.ObjectDelineationNode}.
 */
public class ObjectDelineationNode extends GCodeEventNode implements IRenderable
{
	private int objectNumber = -1;

	public int getObjectNumber()
	{
		return objectNumber;
	}

	public void setObjectNumber(int objectNumber)
	{
		this.objectNumber = objectNumber;
	}

	@Override
	public String renderForOutput()
	{
		return ";Object " + objectNumber;
	}
}
