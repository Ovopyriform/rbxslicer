package org.rbxslicer.postprocessor.helpers;

import java.util.ArrayList;
import java.util.List;

import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;

/**
 * Fakes what {@code TimeAndVolumeCalc} would have stamped onto a layer tree, so heater-scheduler,
 * verifier, and time/volume-estimator tests can run without a full parse. Ported verbatim from
 * the legacy {@code helpers.TestDataGenerator} — the fixture engine behind
 * {@code FilamentSaverTest}/{@code OutputVerifierTest}/{@code TimeAndVolumeCalcTest} (M4). Ported
 * here in M1 because it constructs {@link LayerPostProcessResult} via its 7-argument constructor
 * (five arguments {@code null}/zero) and depends only on node types that already exist.
 */
public class TestDataGenerator
{
	public static List<LayerPostProcessResult> generateLayerResults_NoDuration(List<LayerDefinition> layerDefinitions)
	{
		return generateLayerResults(layerDefinitions, false);
	}

	public static List<LayerPostProcessResult> generateLayerResults(List<LayerDefinition> layerDefinitions)
	{
		return generateLayerResults(layerDefinitions, true);
	}

	public static List<LayerPostProcessResult> generateLayerResults(
			List<LayerDefinition> layerDefinitions, boolean updateDuration)
	{
		List<LayerPostProcessResult> results = new ArrayList<>();
		double startingTimeForLayer = 0;

		for (LayerDefinition layerDefinition : layerDefinitions)
		{
			LayerNode layerNode = generateLayer(startingTimeForLayer, layerDefinition, updateDuration);

			LayerPostProcessResult result = new LayerPostProcessResult(
					layerNode, 0, null, null, null, 0, 0);
			results.add(result);

			if (layerNode.getFinishTimeFromStartOfPrint_secs().isPresent())
			{
				startingTimeForLayer += layerNode.getFinishTimeFromStartOfPrint_secs().get();
			}
		}

		return results;
	}

	private static LayerNode generateLayer(
			double startingTimeForLayer, LayerDefinition layerDefinition, boolean updateDuration)
	{
		LayerNode layerNode = new LayerNode(layerDefinition.getLayerNumber());

		double currentLayerTime = startingTimeForLayer;

		for (ToolDefinition tool : layerDefinition.getTools())
		{
			ToolSelectNode tsNode = new ToolSelectNode();
			tsNode.setToolNumber(tool.getToolNumber());

			if (updateDuration)
			{
				tsNode.setStartTimeFromStartOfPrint_secs(currentLayerTime);
				tsNode.setEstimatedDuration(tool.getDuration());
				tsNode.setFinishTimeFromStartOfPrint_secs(currentLayerTime + tool.getDuration());
			}

			double decrementValue = 15.0;

			int numberOfIntervals = (int) (tool.getDuration() / decrementValue);
			float extrusionPerInterval = (numberOfIntervals > 1)
					? tool.getExtrusion() / numberOfIntervals
					: tool.getExtrusion();

			double durationCountdown = tool.getDuration();

			do
			{
				ExtrusionNode exNode = new ExtrusionNode();
				exNode.getExtrusion().setE(extrusionPerInterval);
				if (updateDuration)
				{
					double durationToUse = (durationCountdown > 0)
							? durationCountdown
							: durationCountdown + decrementValue;
					exNode.setFinishTimeFromStartOfPrint_secs(durationToUse + currentLayerTime);
				}
				tsNode.addChildAtStart(exNode);
				durationCountdown -= decrementValue;
			}
			while (durationCountdown > 0);

			layerNode.addChildAtEnd(tsNode);

			currentLayerTime += tool.getDuration();
		}

		if (updateDuration)
		{
			layerNode.setFinishTimeFromStartOfPrint_secs(currentLayerTime);
		}
		return layerNode;
	}
}
