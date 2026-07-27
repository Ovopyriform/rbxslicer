package org.rbxslicer.postprocessor.verify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithStartPoint;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.node.provider.NozzlePosition;
import org.rbxslicer.postprocessor.settings.HeadType;
import org.rbxslicer.postprocessor.verify.VerifierResult.ResultType;

/**
 * Checks two invariants over the whole node tree — §11 of {@code GCODE_POSTPROCESSING.md}. Ported
 * verbatim from the legacy {@code verifier.OutputVerifier}: {@code EXTRUDE_NO_HEAT} (an extrusion
 * happens while the relevant heater is recorded off — heater state starts "on" and is tracked via
 * {@code M104}/{@code M103} S/T argument patterns) and {@code EXTRUDE_NOT_FULLY_OPEN} (gated on
 * {@code OPEN_AND_CLOSE_NOZZLES}; fires when B {@code < 1} during a positive E or D extrusion).
 *
 * <p><b>Kept as-is, not resolved either way (spec §11):</b> the result set is cleared on every
 * {@code ToolSelectNode}, so at most one result of each type surfaces per tool-select block, not
 * per actual violation. The spec explicitly flags this as worth deciding "one result per distinct
 * violation" vs. "one result per tool-select" rather than mandating a fix — kept bug-compatible
 * pending that product decision, not silently glossed over.
 */
public class OutputVerifier
{
	private final PostProcessorFeatureSet featureSet;

	public OutputVerifier(PostProcessorFeatureSet featureSet)
	{
		this.featureSet = featureSet;
	}

	public List<VerifierResult> verifyAllLayers(List<LayerPostProcessResult> allLayerPostProcessResults, HeadType headType)
	{
		List<VerifierResult> output = new ArrayList<>();

		double nozzlePosition = 0;
		boolean heater0On = true;
		boolean heater1On = true;
		int currentToolNumber = -1;
		Set<ResultType> resultTypes = new HashSet<>();

		for (int layerCounter = 0; layerCounter < allLayerPostProcessResults.size(); layerCounter++)
		{
			LayerPostProcessResult layerPostProcessResult = allLayerPostProcessResults.get(layerCounter);
			IIteratorWithStartPoint<GCodeEventNode> layerIterator = layerPostProcessResult.getLayerData().treeSpanningIterator(null);

			while (layerIterator.hasNext())
			{
				GCodeEventNode node = layerIterator.next();

				if (node instanceof ToolSelectNode toolSelectNode)
				{
					currentToolNumber = toolSelectNode.getToolNumber();
					resultTypes.clear();
				}
				else if (node instanceof INozzlePositionProvider nozzlePositionProvider)
				{
					NozzlePosition nozzlePositionNode = nozzlePositionProvider.getNozzlePosition();
					if (nozzlePositionNode.isBSet())
					{
						nozzlePosition = nozzlePositionNode.getB();
					}
				}
				else if (node instanceof MCodeNode mcodeNode)
				{
					if (mcodeNode.getMNumber() == 104 || mcodeNode.getMNumber() == 103)
					{
						if (mcodeNode.isSAndNumber() && mcodeNode.getSNumber() == 0)
						{
							heater0On = false;
						}
						else if (mcodeNode.isTAndNumber() && mcodeNode.getTNumber() == 0)
						{
							heater1On = false;
						}
						else if (mcodeNode.isSOnly())
						{
							heater0On = true;
						}
						else if (mcodeNode.isTOnly())
						{
							heater1On = true;
						}
					}
				}

				if (node instanceof ExtrusionNode extrusionNode)
				{
					boolean heaterError = switch (currentToolNumber)
					{
						case 0 -> !heater0On;
						case 1 -> headType == HeadType.DUAL_MATERIAL_HEAD ? !heater1On : !heater0On;
						default -> false;
					};

					if (heaterError && resultTypes.add(ResultType.EXTRUDE_NO_HEAT))
					{
						output.add(new VerifierResult(ResultType.EXTRUDE_NO_HEAT, node, layerCounter, currentToolNumber));
					}

					if (featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES)
							&& nozzlePosition < 1
							&& ((extrusionNode.getExtrusion().isDInUse() && extrusionNode.getExtrusion().getD() > 0)
									|| (extrusionNode.getExtrusion().isEInUse() && extrusionNode.getExtrusion().getE() > 0))
							&& resultTypes.add(ResultType.EXTRUDE_NOT_FULLY_OPEN))
					{
						output.add(new VerifierResult(ResultType.EXTRUDE_NOT_FULLY_OPEN, node, layerCounter, currentToolNumber));
					}
				}
			}
		}

		return output;
	}
}
