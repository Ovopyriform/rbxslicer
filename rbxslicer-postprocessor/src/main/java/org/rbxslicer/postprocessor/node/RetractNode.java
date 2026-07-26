package org.rbxslicer.postprocessor.node;

import java.util.ArrayList;
import java.util.List;

import org.rbxslicer.postprocessor.node.provider.Extrusion;
import org.rbxslicer.postprocessor.node.provider.Feedrate;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A negative-E/D retract move — rewritten into a nozzle close by {@code CloseLogic} and then
 * unconditionally deleted, whether or not the close succeeded. Ported verbatim from the legacy
 * {@code nodes.RetractNode}.
 */
public class RetractNode extends GCodeEventNode implements IExtrusionProvider, IFeedrateProvider, IRenderable
{
	private final Feedrate feedrate = new Feedrate();
	private final Extrusion extrusion = new Extrusion();
	private double extrusionSinceLastRetract = 0;
	private ExtrusionNode priorExtrusion = null;
	private List<SectionNode> sectionsToConsider = new ArrayList<>();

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

	public void setExtrusionSinceLastRetract(double value)
	{
		extrusionSinceLastRetract = value;
	}

	public double getExtrusionSinceLastRetract()
	{
		return extrusionSinceLastRetract;
	}

	public void setPriorExtrusionNode(ExtrusionNode node)
	{
		priorExtrusion = node;
	}

	public ExtrusionNode getPriorExtrusionNode()
	{
		return priorExtrusion;
	}

	public void setSectionsToConsider(List<SectionNode> sectionNodes)
	{
		sectionsToConsider = sectionNodes;
	}

	public List<SectionNode> getSectionsToConsider()
	{
		return sectionsToConsider;
	}

	@Override
	public String toString()
	{
		return "Retract " + feedrate.renderForOutput() + extrusion.renderForOutput();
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
