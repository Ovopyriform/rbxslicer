package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.Extrusion;
import org.rbxslicer.postprocessor.node.provider.Feedrate;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A positive-E/D unretract move — rehabilitated (deleted, or filled with the ejection volume for
 * valve-less heads) rather than converted to a nozzle open, since opens are synthesised fresh by
 * {@code OpenLogic}. Ported verbatim from the legacy {@code nodes.UnretractNode}.
 */
public class UnretractNode extends GCodeEventNode implements IExtrusionProvider, IFeedrateProvider, IRenderable
{
	private final Feedrate feedrate = new Feedrate();
	private final Extrusion extrusion = new Extrusion();

	@Override
	public Extrusion getExtrusion()
	{
		return extrusion;
	}

	@Override
	public Feedrate getFeedrate()
	{
		return feedrate;
	}

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();

		stringToOutput.append("G1 ");
		stringToOutput.append(feedrate.renderForOutput());
		stringToOutput.append(' ');
		stringToOutput.append(extrusion.renderForOutput());
		stringToOutput.append(' ');
		stringToOutput.append(getCommentText());
		return stringToOutput.toString().trim();
	}
}
