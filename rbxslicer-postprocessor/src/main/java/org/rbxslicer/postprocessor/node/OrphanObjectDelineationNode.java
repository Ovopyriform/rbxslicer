package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * An object with no preceding {@code T<n>} line — resolved by orphan-rehoming (§4 of
 * {@code GCODE_POSTPROCESSING.md}: "at start of file, treat as object 0; otherwise inherit the
 * last layer's object"). Ported verbatim from the legacy {@code nodes.OrphanObjectDelineationNode}.
 */
public class OrphanObjectDelineationNode extends GCodeEventNode implements IRenderable
{
	private int potentialObjectNumber = -1;

	public int getPotentialObjectNumber()
	{
		return potentialObjectNumber;
	}

	public void setPotentialObjectNumber(int objectNumber)
	{
		this.potentialObjectNumber = objectNumber;
	}

	@Override
	public String renderForOutput()
	{
		return ";Orphan Object " + potentialObjectNumber;
	}
}
