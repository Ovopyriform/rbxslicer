package org.rbxslicer.postprocessor.pass;

import java.util.ArrayList;
import java.util.List;

import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.TravelNode;

/**
 * Fixes visible blobbing ("shagging") on spiral/vase-mode prints: Cura's spiralise mode keeps Z
 * rising continuously through extrusion but still emits per-layer travel moves. Once the first
 * extrusion node with Z set is seen, every subsequent travel node in the <em>whole print</em> is
 * deleted (collected then deleted, to avoid mutating a live tree iterator). Ported verbatim from
 * the legacy {@code spiralPrint.CuraSpiralPrintFixer}; gated on
 * {@link org.rbxslicer.postprocessor.settings.PostProcessorSettings#spiralPrint()} by the caller.
 */
public class SpiralPrintFixer
{
	public void fixSpiralPrint(List<LayerPostProcessResult> allLayerPostProcessResults)
	{
		boolean beginRemovingTravels = false;
		List<GCodeEventNode> travelNodesToDelete = new ArrayList<>();

		for (LayerPostProcessResult layerPostProcessResult : allLayerPostProcessResults)
		{
			var layerIterator = layerPostProcessResult.getLayerData().treeSpanningIterator(null);

			while (layerIterator.hasNext())
			{
				GCodeEventNode node = layerIterator.next();

				if (beginRemovingTravels && node instanceof TravelNode)
				{
					travelNodesToDelete.add(node);
				}

				if (!beginRemovingTravels && node instanceof ExtrusionNode extrusionNode
						&& extrusionNode.getMovement().isZSet())
				{
					beginRemovingTravels = true;
				}
			}
		}

		for (GCodeEventNode nodeToDelete : travelNodesToDelete)
		{
			nodeToDelete.removeFromParent();
		}
	}
}
