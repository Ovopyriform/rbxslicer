package org.rbxslicer.postprocessor.nozzle;

import java.util.List;

import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.InnerPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.SkinSectionNode;
import org.rbxslicer.postprocessor.node.SupportInterfaceSectionNode;
import org.rbxslicer.postprocessor.node.SupportSectionNode;
import org.rbxslicer.postprocessor.node.provider.IRenderable;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Chooses which nozzle a section's task (fill, perimeter, support, ...) should use. Ported from
 * the legacy {@code nouveau.NozzleManagementUtilities} — dropping
 * {@code chooseNozzleProxyForDifferentialSupportMaterial} and
 * {@code determineNozzleStateAtEndOfLayer}, both dead (zero callers, spec §14).
 */
public class NozzleTaskAssignment
{
	private final List<NozzleProxy> nozzleProxies;
	private final PostProcessorSettings settings;

	public NozzleTaskAssignment(List<NozzleProxy> nozzleProxies, PostProcessorSettings settings)
	{
		this.nozzleProxies = nozzleProxies;
		this.settings = settings;
	}

	/**
	 * @param node any node within the section whose task-nozzle is being looked up.
	 * @throws UnableToFindSectionNodeException if {@code node} has no {@link SectionNode} ancestor.
	 */
	public NozzleProxy chooseNozzleProxyByTask(GCodeEventNode node) throws UnableToFindSectionNodeException
	{
		GCodeEventNode foundNode = null;
		GCodeEventNode searchNode = node;

		do
		{
			if (searchNode instanceof SectionNode)
			{
				foundNode = searchNode;
				break;
			}
			else if (searchNode.hasParent())
			{
				searchNode = searchNode.getParent().get();
			}
		}
		while (searchNode.hasParent());

		if (foundNode == null)
		{
			String outputMessage = node instanceof IRenderable renderable
					? "Unable to find section parent of " + renderable.renderForOutput()
					: "Unable to find section parent of " + node;
			throw new UnableToFindSectionNodeException(outputMessage);
		}

		int nozzleIndex;
		if (foundNode instanceof FillSectionNode || foundNode instanceof SkinSectionNode)
		{
			nozzleIndex = settings.fillNozzle();
		}
		else if (foundNode instanceof OuterPerimeterSectionNode || foundNode instanceof InnerPerimeterSectionNode)
		{
			nozzleIndex = settings.perimeterNozzle();
		}
		else if (foundNode instanceof SupportSectionNode)
		{
			nozzleIndex = settings.supportNozzle();
		}
		else if (foundNode instanceof SupportInterfaceSectionNode)
		{
			nozzleIndex = settings.supportInterfaceNozzle();
		}
		else
		{
			nozzleIndex = settings.fillNozzle();
		}

		return nozzleProxies.get(nozzleIndex);
	}
}
