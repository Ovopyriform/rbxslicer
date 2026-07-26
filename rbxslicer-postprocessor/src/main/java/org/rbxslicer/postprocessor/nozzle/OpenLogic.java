package org.rbxslicer.postprocessor.nozzle;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.NozzleValvePositionNode;
import org.rbxslicer.postprocessor.node.ToolReselectNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.node.provider.Movement;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Synthesises nozzle-open lines (with fused replenish) fresh, deferred to a whole-file pass after
 * every layer's per-layer processing (§8 of {@code GCODE_POSTPROCESSING.md}) — opens are never
 * parser-emitted or produced by {@link CloseLogic}. Ported from the legacy
 * {@code UtilityMethods.insertOpens}.
 *
 * <p>The legacy method resolves the in-force nozzle's extruder letter via
 * {@code headContainer.getHeadByID(headTypeCode).nozzles.get(toolNumber).associatedExtruder} on
 * every event — since the head is fixed for the whole print, this is simplified to a
 * caller-resolved {@code associatedExtruders} list (index = tool number), avoiding a dependency
 * on {@code rbxslicer-printhead} for a single field (§19 decision 6).
 */
public class OpenLogic
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final float OUT_OF_USE_NOZZLE_RELIEF = 5;

	private final PostProcessorFeatureSet featureSet;
	private final PostProcessorSettings settings;
	private final List<String> associatedExtruders;

	/**
	 * @param associatedExtruders extruder letter ({@code "E"} or {@code "D"}) per tool number,
	 * index-aligned with the nozzle/tool numbering used throughout this module.
	 */
	public OpenLogic(PostProcessorFeatureSet featureSet, PostProcessorSettings settings, List<String> associatedExtruders)
	{
		this.featureSet = featureSet;
		this.settings = settings;
		this.associatedExtruders = associatedExtruders;
	}

	public OpenResult insertOpens(LayerNode layerNode, OpenResult lastOpenResult)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);
		Movement lastMovement = null;
		boolean nozzleOpen = false;
		double lastNozzleValue = 0;
		int lastToolNumber = -1;
		double replenishExtrusionE = 0;
		double replenishExtrusionD = 0;
		int opensInThisTool = 0;
		ExtrusionNode lastNozzleClose = null;

		Map<ExtrusionNode, NozzleValvePositionNode> nozzleOpensToAdd = new HashMap<>();
		Map<ExtrusionNode, Integer> toolReselectsToAdd = new HashMap<>();

		if (lastOpenResult != null)
		{
			nozzleOpen = lastOpenResult.isNozzleOpen();
			replenishExtrusionE = lastOpenResult.getOutstandingEReplenish();
			replenishExtrusionD = lastOpenResult.getOutstandingDReplenish();
			lastToolNumber = lastOpenResult.getLastToolNumber();
			opensInThisTool = lastOpenResult.getOpensInLastTool();
			lastNozzleClose = lastOpenResult.getLastNozzleClose();
		}

		while (layerIterator.hasNext())
		{
			GCodeEventNode layerEvent = layerIterator.next();

			if (layerEvent instanceof ToolSelectNode toolSelectNode)
			{
				if (lastToolNumber != toolSelectNode.getToolNumber())
				{
					if (lastNozzleClose != null)
					{
						if (featureSet.isEnabled(PostProcessorFeature.RETRACT_AT_TOOLCHANGE))
						{
							lastNozzleClose.appendCommentText("Adding retract at tool change");
							if ("E".equals(associatedExtruders.get(lastToolNumber)))
							{
								lastNozzleClose.getExtrusion().setE(-OUT_OF_USE_NOZZLE_RELIEF);
							}
							else if ("D".equals(associatedExtruders.get(lastToolNumber)))
							{
								lastNozzleClose.getExtrusion().setD(-OUT_OF_USE_NOZZLE_RELIEF);
							}
						}
						lastNozzleClose = null;
					}

					lastToolNumber = toolSelectNode.getToolNumber();
					opensInThisTool = 0;
				}
			}
			else if (layerEvent instanceof INozzlePositionProvider provider && provider.getNozzlePosition().isPartialOpen())
			{
				nozzleOpen = true;
				lastNozzleValue = provider.getNozzlePosition().getB();

				double replenishEToUse = 0;
				double replenishDToUse = 0;
				if ("E".equals(associatedExtruders.get(lastToolNumber)))
				{
					replenishEToUse = replenishExtrusionE;
					replenishExtrusionE = 0;
				}
				else if ("D".equals(associatedExtruders.get(lastToolNumber)))
				{
					replenishDToUse = replenishExtrusionD;
					replenishExtrusionD = 0;
				}

				if (replenishDToUse == 0 && replenishEToUse == 0)
				{
					LOGGER.warn("No replenish on open in layer {} before partial open {}{}",
							layerNode.getLayerNumber(), ((NozzleValvePositionNode) layerEvent).renderForOutput(),
							layerEvent.getGCodeLineNumber().map(n -> " on line " + n).orElse(""));
				}

				((NozzleValvePositionNode) layerEvent).setReplenishExtrusionE(replenishEToUse);
				((NozzleValvePositionNode) layerEvent).setReplenishExtrusionD(replenishDToUse);
			}
			else if (layerEvent instanceof INozzlePositionProvider provider
					&& provider.getNozzlePosition().isBSet() && provider.getNozzlePosition().getB() == 1.0)
			{
				lastNozzleClose = null;
				nozzleOpen = true;
				lastNozzleValue = provider.getNozzlePosition().getB();

				if ("E".equals(associatedExtruders.get(lastToolNumber)))
				{
					replenishExtrusionE = 0;
				}
				else if ("D".equals(associatedExtruders.get(lastToolNumber)))
				{
					replenishExtrusionD = 0;
				}

				if (layerEvent instanceof ExtrusionNode extrusionNode && lastMovement == null)
				{
					lastMovement = extrusionNode.getMovement();
				}
			}
			else if (layerEvent instanceof INozzlePositionProvider provider
					&& provider.getNozzlePosition().isBSet() && provider.getNozzlePosition().getB() < 1.0)
			{
				if (layerEvent instanceof ExtrusionNode closeNode)
				{
					lastNozzleClose = closeNode;
				}

				nozzleOpen = false;
				lastNozzleValue = provider.getNozzlePosition().getB();

				if (layerEvent instanceof ExtrusionNode extrusionNode)
				{
					if ("E".equals(associatedExtruders.get(lastToolNumber)))
					{
						replenishExtrusionE = extrusionNode.getElidedExtrusion();
					}
					else if ("D".equals(associatedExtruders.get(lastToolNumber)))
					{
						replenishExtrusionD = extrusionNode.getElidedExtrusion();
					}

					if (lastMovement == null)
					{
						lastMovement = extrusionNode.getMovement();
					}
				}
			}
			else if (layerEvent instanceof ExtrusionNode extrusionNode && !nozzleOpen)
			{
				if (lastNozzleValue > 0)
				{
					LOGGER.warn("Nozzle was not closed properly on layer {} before extrusion {}{}",
							layerNode.getLayerNumber(), extrusionNode.renderForOutput(),
							layerNode.getGCodeLineNumber().map(n -> " on line " + n).orElse(""));
				}

				NozzleValvePositionNode newNozzleValvePositionNode = new NozzleValvePositionNode();
				if (featureSet.isEnabled(PostProcessorFeature.RETRACT_AT_TOOLCHANGE) && opensInThisTool == 0)
				{
					newNozzleValvePositionNode.appendCommentText("Extra replenish - first use after toolchange");
				}
				newNozzleValvePositionNode.getNozzlePosition().setB(1);

				double replenishEToUse = 0;
				double replenishDToUse = 0;

				if ("E".equals(associatedExtruders.get(lastToolNumber)))
				{
					if (featureSet.isEnabled(PostProcessorFeature.RETRACT_AT_TOOLCHANGE) && opensInThisTool == 0)
					{
						replenishExtrusionE += OUT_OF_USE_NOZZLE_RELIEF;
					}
					replenishEToUse = replenishExtrusionE;
					replenishExtrusionE = 0;
				}
				else if ("D".equals(associatedExtruders.get(lastToolNumber)))
				{
					if (featureSet.isEnabled(PostProcessorFeature.RETRACT_AT_TOOLCHANGE) && opensInThisTool == 0)
					{
						replenishExtrusionD += OUT_OF_USE_NOZZLE_RELIEF;
					}
					replenishDToUse = replenishExtrusionD;
					replenishExtrusionD = 0;
				}

				if (replenishDToUse == 0 && replenishEToUse == 0)
				{
					LOGGER.warn("No replenish on open in layer {} before extrusion {}{}",
							layerNode.getLayerNumber(), extrusionNode.renderForOutput(),
							layerEvent.getGCodeLineNumber().map(n -> " on line " + n).orElse(""));
				}

				newNozzleValvePositionNode.setReplenishExtrusionE(replenishEToUse);
				newNozzleValvePositionNode.setReplenishExtrusionD(replenishDToUse);
				nozzleOpensToAdd.put(extrusionNode, newNozzleValvePositionNode);
				nozzleOpen = true;

				opensInThisTool++;
				if (opensInThisTool > settings.maxClosesBeforeNozzleReselect())
				{
					toolReselectsToAdd.put(extrusionNode, lastToolNumber);
					opensInThisTool = 0;
				}

				if (lastMovement == null)
				{
					lastMovement = extrusionNode.getMovement();
				}
			}
		}

		for (Map.Entry<ExtrusionNode, NozzleValvePositionNode> entryToUpdate : nozzleOpensToAdd.entrySet())
		{
			if (toolReselectsToAdd.containsKey(entryToUpdate.getKey()))
			{
				int toolToReselect = toolReselectsToAdd.get(entryToUpdate.getKey());
				ToolReselectNode reselect = new ToolReselectNode();
				reselect.setToolNumber(toolToReselect);
				reselect.appendCommentText("Reselect nozzle");
				entryToUpdate.getKey().addSiblingBefore(reselect);
			}

			MCodeNode tempSustain = new MCodeNode(109);
			entryToUpdate.getKey().addSiblingBefore(tempSustain);
			entryToUpdate.getKey().addSiblingBefore(entryToUpdate.getValue());
		}

		return new OpenResult(replenishExtrusionE, replenishExtrusionD, nozzleOpen, lastToolNumber, opensInThisTool, lastNozzleClose);
	}
}
