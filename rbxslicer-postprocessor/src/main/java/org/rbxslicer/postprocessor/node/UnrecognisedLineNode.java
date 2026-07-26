package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A line the parser could not classify, preserved verbatim as a comment rather than dropped.
 * Ported verbatim from the legacy {@code nodes.UnrecognisedLineNode}.
 */
public class UnrecognisedLineNode extends GCodeEventNode implements IRenderable
{
	private final String discardedLine;

	public UnrecognisedLineNode(String discardedLine)
	{
		this.discardedLine = discardedLine;
	}

	public String getDiscardedLine()
	{
		return discardedLine;
	}

	@Override
	public String renderForOutput()
	{
		return "; " + discardedLine;
	}

	@Override
	public String toString()
	{
		return "Unrecognised: " + discardedLine;
	}
}
