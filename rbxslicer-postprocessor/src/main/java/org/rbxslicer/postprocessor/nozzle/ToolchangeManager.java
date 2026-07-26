package org.rbxslicer.postprocessor.nozzle;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.IMergeableWithToolchange;
import org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.NodeProcessingException;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithStartPoint;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.pass.CameraTriggerInserter;
import org.rbxslicer.postprocessor.settings.CameraTriggerInfo;

/**
 * Tool-change suppression/fusion, toolchange-boundary closes, and camera-trigger coordination —
 * §7/§14 of {@code GCODE_POSTPROCESSING.md}. Ported from the legacy {@code UtilityMethods}'
 * {@code suppressUnnecessaryToolChangesAndInsertToolchangeCloses}, {@code closeAtEndOfToolSelectIfNecessary},
 * and {@code insertCameraTriggersAndCloses}. {@code UtilityMethods} itself was dissolved — its
 * open-insertion half landed in {@link OpenLogic}, its camera-inserter half in M2's
 * {@link CameraTriggerInserter}; this class is what still needs {@link CloseLogic} alongside
 * either of those.
 */
public class ToolchangeManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final PostProcessorFeatureSet featureSet;
	private final CloseLogic closeLogic;
	private final CameraTriggerInserter cameraTriggerInserter;
	private final CameraTriggerInfo cameraTriggerInfo;

	public ToolchangeManager(
			PostProcessorFeatureSet featureSet,
			CloseLogic closeLogic,
			CameraTriggerInserter cameraTriggerInserter,
			CameraTriggerInfo cameraTriggerInfo)
	{
		this.featureSet = featureSet;
		this.closeLogic = closeLogic;
		this.cameraTriggerInserter = cameraTriggerInserter;
		this.cameraTriggerInfo = cameraTriggerInfo;
	}

	public void insertCameraTriggersAndCloses(LayerNode layerNode, List<NozzleProxy> nozzleProxies)
	{
		if (!featureSet.isEnabled(PostProcessorFeature.INSERT_CAMERA_CONTROL_POINTS))
		{
			return;
		}

		IIteratorWithStartPoint<GCodeEventNode> layerForwards = layerNode.treeSpanningIterator(null);
		while (layerForwards.hasNext())
		{
			GCodeEventNode layerForwardsEvent = layerForwards.next();
			if (layerForwardsEvent instanceof LayerChangeDirectiveNode layerChangeNode)
			{
				cameraTriggerInserter.appendLayerEndTriggerCode(layerChangeNode, cameraTriggerInfo);
				break;
			}
		}

		if (featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES))
		{
			Iterator<GCodeEventNode> layerBackwards = layerNode.childBackwardsIterator();
			while (layerBackwards.hasNext())
			{
				GCodeEventNode layerChild = layerBackwards.next();
				if (layerChild instanceof ToolSelectNode toolSelectNode)
				{
					closeAtEndOfToolSelectIfNecessary(toolSelectNode, nozzleProxies);
					break;
				}
			}
		}
	}

	public void suppressUnnecessaryToolChangesAndInsertToolchangeCloses(
			LayerNode layerNode, LayerPostProcessResultView lastLayerPostProcessResult, List<NozzleProxy> nozzleProxies)
	{
		ToolSelectNode lastToolSelectNode = lastLayerPostProcessResult.getLastToolSelectInForce();

		Iterator<GCodeEventNode> layerIterator = layerNode.childIterator();
		List<ToolSelectNode> toolSelectNodes = new ArrayList<>();
		while (layerIterator.hasNext())
		{
			GCodeEventNode potentialToolSelectNode = layerIterator.next();
			if (potentialToolSelectNode instanceof ToolSelectNode toolSelectNode)
			{
				toolSelectNodes.add(toolSelectNode);
			}
		}

		for (ToolSelectNode toolSelectNode : toolSelectNodes)
		{
			if (lastToolSelectNode == null)
			{
				// Our first ever tool select node.
			}
			else if (lastToolSelectNode.getToolNumber() == toolSelectNode.getToolNumber())
			{
				toolSelectNode.suppressNodeOutput(true);
			}
			else
			{
				if (featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES))
				{
					closeAtEndOfToolSelectIfNecessary(lastToolSelectNode, nozzleProxies);
				}

				if (!lastToolSelectNode.getChildren().isEmpty()
						&& lastToolSelectNode.getChildren().get(lastToolSelectNode.getChildren().size() - 1)
								instanceof IMergeableWithToolchange mergeable)
				{
					mergeable.changeToolDuringMovement(toolSelectNode.getToolNumber());
					toolSelectNode.suppressNodeOutput(true);
				}
			}

			lastToolSelectNode = toolSelectNode;
		}
	}

	void closeAtEndOfToolSelectIfNecessary(ToolSelectNode toolSelectNode, List<NozzleProxy> nozzleProxies)
	{
		Iterator<GCodeEventNode> nodeIterator = toolSelectNode.childBackwardsIterator();
		boolean keepLooking = true;
		boolean needToClose = false;
		GCodeEventNode eventToCloseFrom = null;

		List<SectionNode> sectionsToConsiderForClose = new ArrayList<>();

		while (nodeIterator.hasNext() && keepLooking)
		{
			GCodeEventNode node = nodeIterator.next();

			if (node instanceof SectionNode)
			{
				Iterator<GCodeEventNode> sectionIterator = node.childBackwardsIterator();
				while (sectionIterator.hasNext() && keepLooking)
				{
					GCodeEventNode sectionChild = sectionIterator.next();
					if (sectionChild instanceof INozzlePositionProvider provider && provider.getNozzlePosition().isBSet())
					{
						keepLooking = false;
					}
					else if (sectionChild instanceof ExtrusionNode)
					{
						if (!sectionsToConsiderForClose.contains(node))
						{
							sectionsToConsiderForClose.add(0, (SectionNode) node);
						}
						if (eventToCloseFrom == null)
						{
							eventToCloseFrom = sectionChild;
							needToClose = true;
						}
					}
				}
			}
			else if (node instanceof INozzlePositionProvider provider && provider.getNozzlePosition().isBSet())
			{
				keepLooking = false;
			}
			else if (node instanceof ExtrusionNode)
			{
				if (eventToCloseFrom == null)
				{
					eventToCloseFrom = node;
					needToClose = true;
				}
			}
		}

		if (needToClose)
		{
			try
			{
				var closeResult = closeLogic.insertProgressiveNozzleClose(
						eventToCloseFrom, sectionsToConsiderForClose, nozzleProxies.get(toolSelectNode.getToolNumber()));
				if (closeResult.isEmpty())
				{
					LOGGER.warn("Close failed - unable to record replenish");
				}
			}
			catch (NodeProcessingException | NotEnoughAvailableExtrusionException ex)
			{
				throw new RuntimeException("Error locating available extrusion during tool select normalisation", ex);
			}
		}
	}

	/** Narrow view of {@code LayerPostProcessResult} this class needs — avoids a hard dependency shape mismatch in tests. */
	public interface LayerPostProcessResultView
	{
		ToolSelectNode getLastToolSelectInForce();
	}
}
