package org.rbxslicer.postprocessor.nozzle;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.PostProcessingMode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.ObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OrphanSectionNode;
import org.rbxslicer.postprocessor.node.RetractNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.SkirtSectionNode;
import org.rbxslicer.postprocessor.node.SupportInterfaceSectionNode;
import org.rbxslicer.postprocessor.node.SupportSectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Turns the parsed object/section tree into a tool-select tree — §7 of
 * {@code GCODE_POSTPROCESSING.md}. Ported from the legacy {@code nouveau.NozzleAssignmentUtilities}.
 * The {@code headFile} constructor parameter legacy carried here is dropped — it was assigned
 * but never read (confirmed by the M3 planning survey), matching the same finding for
 * {@code NozzleManagementUtilities}.
 */
public class ToolAssignment
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final PostProcessorSettings settings;
	private final PostProcessingMode postProcessingMode;
	private final NozzleTaskAssignment nozzleTaskAssignment;
	private final Map<Integer, Integer> objectToNozzleNumberMap;

	public ToolAssignment(
			List<NozzleProxy> nozzleProxies,
			PostProcessorSettings settings,
			PostProcessingMode postProcessingMode,
			Map<Integer, Integer> objectToNozzleNumberMap)
	{
		this.settings = settings;
		this.postProcessingMode = postProcessingMode;
		this.objectToNozzleNumberMap = objectToNozzleNumberMap;
		this.nozzleTaskAssignment = new NozzleTaskAssignment(nozzleProxies, settings);
	}

	public record ExtrusionAssignmentResult(double eVolume, double dVolume)
	{
	}

	/**
	 * Applies the D/E extruder-letter remap for the leave-alone/forced modes. In the default
	 * {@code TASK_BASED_NOZZLE_SELECTION} mode extrusion is left alone and always uses E — this
	 * method is a no-op for that mode, matching legacy exactly.
	 */
	public ExtrusionAssignmentResult assignExtrusionToCorrectExtruder(LayerNode layerNode)
	{
		double eUsed = 0;
		double dUsed = 0;

		Iterator<GCodeEventNode> layerIterator = layerNode.childIterator();
		while (layerIterator.hasNext())
		{
			GCodeEventNode potentialToolSelectNode = layerIterator.next();
			if (!(potentialToolSelectNode instanceof ToolSelectNode toolSelectNode))
			{
				continue;
			}

			Iterator<GCodeEventNode> toolSelectNodeIterator = toolSelectNode.treeSpanningIterator(null);
			while (toolSelectNodeIterator.hasNext())
			{
				GCodeEventNode potentialExtrusionProvider = toolSelectNodeIterator.next();
				if (!(potentialExtrusionProvider instanceof IExtrusionProvider extrusionNode))
				{
					continue;
				}

				switch (postProcessingMode)
				{
					case LEAVE_TOOL_CHANGES_ALONE_DUAL, SUPPORT_IN_FIRST_MATERIAL, SUPPORT_IN_SECOND_MATERIAL ->
					{
						if (toolSelectNode.getToolNumber() == 1)
						{
							extrusionNode.getExtrusion().extrudeUsingEOnly();
						}
						else if (toolSelectNode.getToolNumber() == 0)
						{
							extrusionNode.getExtrusion().extrudeUsingDOnly();
						}
					}
					case FORCED_USE_OF_E_EXTRUDER -> extrusionNode.getExtrusion().extrudeUsingEOnly();
					case FORCED_USE_OF_D_EXTRUDER -> extrusionNode.getExtrusion().extrudeUsingDOnly();
					default ->
					{
						// TASK_BASED_NOZZLE_SELECTION and the rest: leave alone, always E.
					}
				}

				eUsed += extrusionNode.getExtrusion().isEInUse() ? extrusionNode.getExtrusion().getE() : 0;
				dUsed += extrusionNode.getExtrusion().isDInUse() ? extrusionNode.getExtrusion().getD() : 0;
			}
		}

		return new ExtrusionAssignmentResult(eUsed, dUsed);
	}

	/** @return the last object reference number seen on this layer (matches legacy's return value, of limited use to callers). */
	public int insertNozzleControlSectionsByObject(LayerNode layerNode, LayerPostProcessResult lastLayerResult)
	{
		List<GCodeEventNode> nodesToRemove = new ArrayList<>();

		int lastObjectReferenceNumber = -1;
		if (lastLayerResult != null)
		{
			Optional<Integer> potentialLastObjNum = lastLayerResult.getLastObjectNumber();
			if (potentialLastObjNum.isPresent())
			{
				lastObjectReferenceNumber = potentialLastObjNum.get();
			}
		}

		Iterator<GCodeEventNode> layerChildIterator = layerNode.childIterator();
		List<ObjectDelineationNode> objectNodes = new ArrayList<>();
		while (layerChildIterator.hasNext())
		{
			GCodeEventNode nodeBeingExamined = layerChildIterator.next();
			if (nodeBeingExamined instanceof ObjectDelineationNode objectDelineationNode)
			{
				objectNodes.add(objectDelineationNode);
			}
		}

		int objectReferenceNumber = -1;
		ToolSelectNode toolSelectNode = null;
		SectionNode lastSectionNode = null;

		for (ObjectDelineationNode objectNode : objectNodes)
		{
			objectReferenceNumber = objectNode.getObjectNumber();

			if (lastObjectReferenceNumber != -1
					&& lastObjectReferenceNumber != objectReferenceNumber
					&& lastSectionNode != null
					&& (lastSectionNode.getChildren().isEmpty()
							|| !(lastSectionNode.getChildren().get(lastSectionNode.getChildren().size() - 1) instanceof RetractNode)))
			{
				lastSectionNode.addChildAtEnd(new RetractNode());
			}

			lastObjectReferenceNumber = objectReferenceNumber;

			objectNode.removeFromParent();
			List<GCodeEventNode> objectChildren = new ArrayList<>(objectNode.getChildren());

			for (GCodeEventNode childNode : objectChildren)
			{
				if (childNode instanceof SectionNode sectionUnderConsideration)
				{
					int requiredToolNumber = -1;

					if (sectionUnderConsideration instanceof OrphanSectionNode)
					{
						if (lastSectionNode == null)
						{
							if (lastLayerResult != null && lastLayerResult.getLayerData() != null)
							{
								GCodeEventNode lastEventOnLastLayer = lastLayerResult.getLayerData().getAbsolutelyTheLastEvent();
								if (lastEventOnLastLayer != null)
								{
									Optional<GCodeEventNode> potentialLastSection = lastEventOnLastLayer.getParent();
									if (potentialLastSection.isPresent() && potentialLastSection.get() instanceof SectionNode sn)
									{
										lastSectionNode = sn;
									}
								}
							}

							if (lastSectionNode == null)
							{
								if (postProcessingMode == PostProcessingMode.LEAVE_TOOL_CHANGES_ALONE_DUAL)
								{
									requiredToolNumber = objectReferenceNumber;
								}
								else
								{
									requiredToolNumber = 0;
									LOGGER.warn("The tool number could not be determined on layer {}", layerNode.getLayerNumber());
								}
							}
							else if (lastSectionNode.getParent().isPresent()
									&& lastSectionNode.getParent().get() instanceof ObjectDelineationNode objectDelineationNode)
							{
								objectReferenceNumber = objectDelineationNode.getObjectNumber();
							}
							else if (lastSectionNode.getParent().isPresent()
									&& lastSectionNode.getParent().get() instanceof ToolSelectNode priorToolSelect)
							{
								requiredToolNumber = priorToolSelect.getToolNumber();
							}
							else
							{
								throw new IllegalStateException(
										"Couldn't determine prior object for orphan section on layer "
												+ layerNode.getLayerNumber() + " as last section didn't exist");
							}
						}

						try
						{
							SectionNode replacementSection = lastSectionNode == null
									? new SkirtSectionNode()
									: lastSectionNode.getClass().getDeclaredConstructor().newInstance();

							List<GCodeEventNode> sectionChildren = new ArrayList<>(sectionUnderConsideration.getChildren());
							for (GCodeEventNode sectionChildNode : sectionChildren)
							{
								sectionChildNode.removeFromParent();
								replacementSection.addChildAtEnd(sectionChildNode);
							}

							nodesToRemove.add(sectionUnderConsideration);
							sectionUnderConsideration = replacementSection;
						}
						catch (ReflectiveOperationException ex)
						{
							throw new RuntimeException(
									"Failed to process orphan section on layer " + layerNode.getLayerNumber(), ex);
						}
					}

					if (requiredToolNumber < 0)
					{
						requiredToolNumber = resolveToolNumber(
								layerNode, objectReferenceNumber, sectionUnderConsideration);
					}

					if (toolSelectNode == null || toolSelectNode.getToolNumber() != requiredToolNumber)
					{
						toolSelectNode = new ToolSelectNode();
						toolSelectNode.setToolNumber(requiredToolNumber);
						layerNode.addChildAtEnd(toolSelectNode);
					}

					sectionUnderConsideration.removeFromParent();
					toolSelectNode.addChildAtEnd(sectionUnderConsideration);
					lastSectionNode = sectionUnderConsideration;
				}
				else
				{
					childNode.removeFromParent();
					if (toolSelectNode == null)
					{
						toolSelectNode = new ToolSelectNode();
						toolSelectNode.setToolNumber(requiredNozzleForObject(objectReferenceNumber));
						layerNode.addChildAtEnd(toolSelectNode);
					}
					toolSelectNode.addChildAtEnd(childNode);
				}
			}
		}

		for (GCodeEventNode node : nodesToRemove)
		{
			node.removeFromParent();
		}

		return objectReferenceNumber;
	}

	private int resolveToolNumber(LayerNode layerNode, int objectReferenceNumber, SectionNode sectionUnderConsideration)
	{
		if (postProcessingMode == PostProcessingMode.TASK_BASED_NOZZLE_SELECTION)
		{
			if (layerNode.getLayerNumber() == 0)
			{
				int notionalNozzleNumber = settings.firstLayerNozzle();
				return (notionalNozzleNumber >= 0 && notionalNozzleNumber <= 1) ? notionalNozzleNumber : 0;
			}
			try
			{
				return nozzleTaskAssignment.chooseNozzleProxyByTask(sectionUnderConsideration).getNozzleReferenceNumber();
			}
			catch (UnableToFindSectionNodeException ex)
			{
				throw new RuntimeException("Failed to determine correct nozzle - single material mode", ex);
			}
		}
		else if ((postProcessingMode == PostProcessingMode.SUPPORT_IN_FIRST_MATERIAL
				|| postProcessingMode == PostProcessingMode.SUPPORT_IN_SECOND_MATERIAL)
				&& (sectionUnderConsideration instanceof SupportSectionNode
						|| sectionUnderConsideration instanceof SupportInterfaceSectionNode
						|| sectionUnderConsideration instanceof SkirtSectionNode))
		{
			return postProcessingMode == PostProcessingMode.SUPPORT_IN_FIRST_MATERIAL ? 1 : 0;
		}
		else if (postProcessingMode == PostProcessingMode.LEAVE_TOOL_CHANGES_ALONE_DUAL
				|| postProcessingMode == PostProcessingMode.LEAVE_TOOL_CHANGES_ALONE_SINGLE)
		{
			return objectReferenceNumber;
		}
		else if (postProcessingMode == PostProcessingMode.FORCED_USE_OF_D_EXTRUDER)
		{
			return 0;
		}
		else if (postProcessingMode == PostProcessingMode.FORCED_USE_OF_E_EXTRUDER)
		{
			return 1;
		}
		else
		{
			return requiredNozzleForObject(objectReferenceNumber);
		}
	}

	/**
	 * <b>Ledger B-07, fixed:</b> legacy unboxes {@code objectToNozzleNumberMap.get(...)} without
	 * a presence check, risking an NPE. Fixed with an explicit, loud failure instead.
	 */
	private int requiredNozzleForObject(int objectReferenceNumber)
	{
		Integer nozzle = objectToNozzleNumberMap.get(objectReferenceNumber);
		if (nozzle == null)
		{
			throw new IllegalStateException(
					"No nozzle mapping for object " + objectReferenceNumber + " in objectToNozzleNumberMap");
		}
		return nozzle;
	}
}
