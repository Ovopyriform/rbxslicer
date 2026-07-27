package org.rbxslicer.postprocessor.heater;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithOrigin;

/**
 * Inserts {@code M103}/{@code M104} nodes to avoid cooking idle filament in an unused nozzle —
 * §10 of {@code GCODE_POSTPROCESSING.md}. Ported from the legacy {@code filamentSaver.FilamentSaver}
 * and renamed: despite its legacy name, this manages nozzle <b>heaters</b>, not filament — the
 * old name is actively misleading (spec §10 verdict). Runs only for {@code DUAL_MATERIAL_HEAD} in
 * a non-forced mode (a caller concern, not enforced here), and only after §9's time estimator has
 * stamped {@code startTimeFromStartOfPrint_secs}/{@code finishTimeFromStartOfPrint_secs} on every
 * {@code ToolSelectNode} — an ordering constraint the constructor doesn't enforce, matching legacy.
 *
 * <p>Heater 0 ↔ tool 0 ↔ extruder D ↔ {@code S} argument; heater 1 ↔ tool 1 ↔ extruder E ↔
 * {@code T} argument. {@code FilamentSaverResult} is dropped — legacy's {@code saveHeaters}
 * already returns {@code void}, making the result type dead (spec §10 verdict).
 */
public class NozzleHeaterScheduler
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int LAYER_0_M_VALUE = 103;
	private static final int OTHER_LAYER_M_VALUE = 104;

	private final double heatUpTime_secs;
	private final double switchOffTime_secs;

	public NozzleHeaterScheduler(double heatUpTime_secs, double switchOffTime_secs)
	{
		this.heatUpTime_secs = heatUpTime_secs;
		this.switchOffTime_secs = switchOffTime_secs;
	}

	private enum HeaterState
	{
		OFF, ON_FIRST_LAYER, ON
	}

	public void scheduleHeaters(
			List<LayerPostProcessResult> allLayerPostProcessResults,
			boolean nozzleHeaterOnAtStart_0,
			boolean nozzleHeaterOnAtStart_1)
	{
		ToolSelectNode[] lastToolSelects = {null, null};

		HeaterState[] nozzleHeaterState = {
				nozzleHeaterOnAtStart_0 ? HeaterState.ON_FIRST_LAYER : HeaterState.OFF,
				nozzleHeaterOnAtStart_1 ? HeaterState.ON_FIRST_LAYER : HeaterState.OFF
		};

		for (int layerCounter = 0; layerCounter < allLayerPostProcessResults.size(); layerCounter++)
		{
			LayerPostProcessResult layerPostProcessResult = allLayerPostProcessResults.get(layerCounter);

			List<NodeAddStore> nodesToAdd = new ArrayList<>();
			boolean[] needToSwitchToSubsequentLayerTemps = {false, false};

			if (layerCounter == 1)
			{
				for (int i = 0; i < needToSwitchToSubsequentLayerTemps.length; i++)
				{
					if (nozzleHeaterState[i] == HeaterState.ON_FIRST_LAYER)
					{
						needToSwitchToSubsequentLayerTemps[i] = true;
						nozzleHeaterState[i] = HeaterState.ON;
					}
				}
			}

			Iterator<GCodeEventNode> layerIterator = layerPostProcessResult.getLayerData().childIterator();

			while (layerIterator.hasNext())
			{
				GCodeEventNode node = layerIterator.next();

				if (!(node instanceof ToolSelectNode toolSelect))
				{
					continue;
				}

				int thisToolNumber = toolSelect.getToolNumber();
				int otherToolNumber = thisToolNumber == 0 ? 1 : 0;

				if (nozzleHeaterState[thisToolNumber] == HeaterState.OFF)
				{
					double targetTimeAfterStart = Math.max(
							0, toolSelect.getStartTimeFromStartOfPrint_secs().get() - heatUpTime_secs);

					Optional<FoundHeatUpNode> optionalFoundNodeToHeatAfter = findNodeToHeatAfter(
							allLayerPostProcessResults, layerCounter, toolSelect, targetTimeAfterStart);

					if (layerCounter == 1 && optionalFoundNodeToHeatAfter.isPresent()
							&& optionalFoundNodeToHeatAfter.get().foundInLayer() == 0)
					{
						needToSwitchToSubsequentLayerTemps[thisToolNumber] = true;
					}

					if (optionalFoundNodeToHeatAfter.isPresent())
					{
						FoundHeatUpNode foundNodeToHeatAfter = optionalFoundNodeToHeatAfter.get();
						int mValue = foundNodeToHeatAfter.foundInLayer() == 0 ? LAYER_0_M_VALUE : OTHER_LAYER_M_VALUE;
						MCodeNode heaterOnNode = generateHeaterOnNode(thisToolNumber, mValue);
						heaterOnNode.appendCommentText("Switch on in " + heatUpTime_secs + " seconds");
						nodesToAdd.add(new NodeAddStore(foundNodeToHeatAfter.foundNode(), heaterOnNode, true));
						nozzleHeaterState[thisToolNumber] =
								foundNodeToHeatAfter.foundInLayer() == 0 ? HeaterState.ON_FIRST_LAYER : HeaterState.ON;
					}
					else
					{
						LOGGER.error("Failed to find place to heat nozzle");
					}
				}

				double finishTimeForOtherTool = lastToolSelects[otherToolNumber] != null
						? lastToolSelects[otherToolNumber].getFinishTimeFromStartOfPrint_secs().get()
						: 0;
				if (toolSelect.getFinishTimeFromStartOfPrint_secs().get() - finishTimeForOtherTool > switchOffTime_secs
						&& nozzleHeaterState[otherToolNumber] != HeaterState.OFF)
				{
					if (lastToolSelects[otherToolNumber] == null)
					{
						MCodeNode heaterOffNode = generateHeaterOffNode(0, otherToolNumber);
						nodesToAdd.add(new NodeAddStore(
								allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0), heaterOffNode, false));
						needToSwitchToSubsequentLayerTemps[otherToolNumber] = false;
					}
					else
					{
						MCodeNode heaterOffNode = generateHeaterOffNode(
								((LayerNode) lastToolSelects[otherToolNumber].getParent().get()).getLayerNumber(), otherToolNumber);
						nodesToAdd.add(new NodeAddStore(lastToolSelects[otherToolNumber], heaterOffNode, true));
					}
					nozzleHeaterState[otherToolNumber] = HeaterState.OFF;
				}

				lastToolSelects[thisToolNumber] = toolSelect;
			}

			if (needToSwitchToSubsequentLayerTemps[0] || needToSwitchToSubsequentLayerTemps[1])
			{
				MCodeNode heaterOnNode = new MCodeNode();
				heaterOnNode.setMNumber(104);
				heaterOnNode.appendCommentText("Switch heater(s) to subsequent layer temperature");

				if (needToSwitchToSubsequentLayerTemps[0])
				{
					heaterOnNode.setSOnly(true);
				}
				if (needToSwitchToSubsequentLayerTemps[1])
				{
					heaterOnNode.setTOnly(true);
				}
				nodesToAdd.add(new NodeAddStore(
						allLayerPostProcessResults.get(layerCounter).getLayerData().getChildren().get(0), heaterOnNode, false));
			}

			for (NodeAddStore addStore : nodesToAdd)
			{
				if (addStore.addAfter())
				{
					addStore.siblingForAddedNode().addSiblingAfter(addStore.nodeToAdd());
				}
				else
				{
					addStore.siblingForAddedNode().addSiblingBefore(addStore.nodeToAdd());
				}
			}
		}
	}

	private MCodeNode generateHeaterOffNode(int layerNumber, int heaterNumber)
	{
		MCodeNode heaterOffNode = new MCodeNode();
		heaterOffNode.setMNumber(layerNumber == 0 ? LAYER_0_M_VALUE : OTHER_LAYER_M_VALUE);
		switch (heaterNumber)
		{
			case 0 ->
			{
				heaterOffNode.setSNumber(0);
				heaterOffNode.appendCommentText("Switch heater 0 off");
			}
			case 1 ->
			{
				heaterOffNode.setTNumber(0);
				heaterOffNode.appendCommentText("Switch heater 1 off");
			}
			default ->
			{
			}
		}
		return heaterOffNode;
	}

	private MCodeNode generateHeaterOnNode(int heaterNumber, int mValue)
	{
		MCodeNode heaterOnNode = new MCodeNode();
		heaterOnNode.setMNumber(mValue);
		switch (heaterNumber)
		{
			case 0 ->
			{
				heaterOnNode.setSOnly(true);
				heaterOnNode.appendCommentText("Switch heater 0 on");
			}
			case 1 ->
			{
				heaterOnNode.setTOnly(true);
				heaterOnNode.appendCommentText("Switch heater 1 on");
			}
			default ->
			{
			}
		}
		return heaterOnNode;
	}

	private Optional<FoundHeatUpNode> findNodeToHeatAfter(
			List<LayerPostProcessResult> allLayerPostProcessResults,
			int startingLayer,
			ToolSelectNode toolSelect,
			double targetTimeAfterStart)
	{
		Optional<FoundHeatUpNode> foundNode = Optional.empty();
		int layerCounter = startingLayer;

		while (foundNode.isEmpty() && layerCounter >= 0)
		{
			GCodeEventNode startingNode = layerCounter == startingLayer
					? toolSelect
					: allLayerPostProcessResults.get(layerCounter).getLayerData().getAbsolutelyTheLastEvent();

			IIteratorWithOrigin<GCodeEventNode> openFinder = startingNode.treeSpanningBackwardsIterator();

			while (openFinder.hasNext())
			{
				GCodeEventNode nodeUnderConsideration = openFinder.next();

				if ((nodeUnderConsideration instanceof ExtrusionNode || nodeUnderConsideration instanceof TravelNode)
						&& nodeUnderConsideration.getFinishTimeFromStartOfPrint_secs().isPresent()
						&& nodeUnderConsideration.getFinishTimeFromStartOfPrint_secs().get() < targetTimeAfterStart)
				{
					foundNode = Optional.of(new FoundHeatUpNode(layerCounter, nodeUnderConsideration));
					break;
				}
			}

			layerCounter--;
		}

		return foundNode;
	}

	private record NodeAddStore(GCodeEventNode siblingForAddedNode, GCodeEventNode nodeToAdd, boolean addAfter)
	{
	}

	private record FoundHeatUpNode(int foundInLayer, GCodeEventNode foundNode)
	{
	}
}
