package org.rbxslicer.postprocessor.pass;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.TravelNode;

class SpiralPrintFixerTest
{
	@Test
	void deletesTravelsOnlyAfterFirstZSetExtrusion_evenAcrossLayers()
	{
		LayerNode layer0 = new LayerNode(0);
		TravelNode travelBeforeZ = new TravelNode();
		layer0.addChildAtEnd(travelBeforeZ);
		ExtrusionNode firstZExtrusion = new ExtrusionNode();
		firstZExtrusion.getMovement().setZ(0.2);
		layer0.addChildAtEnd(firstZExtrusion);
		TravelNode travelAfterZSameLayer = new TravelNode();
		layer0.addChildAtEnd(travelAfterZSameLayer);

		LayerNode layer1 = new LayerNode(1);
		TravelNode travelInLaterLayer = new TravelNode();
		layer1.addChildAtEnd(travelInLaterLayer);

		List<LayerPostProcessResult> results = List.of(
				new LayerPostProcessResult(layer0, 0, null, null, null, 0, 0),
				new LayerPostProcessResult(layer1, 0, null, null, null, 0, 0));

		new SpiralPrintFixer().fixSpiralPrint(results);

		assertThat(layer0.getChildren()).containsExactly(travelBeforeZ, firstZExtrusion);
		assertThat(layer1.getChildren()).isEmpty();
	}

	@Test
	void doesNothingIfNoExtrusionEverSetsZ()
	{
		LayerNode layer = new LayerNode(0);
		TravelNode travel = new TravelNode();
		layer.addChildAtEnd(travel);
		ExtrusionNode extrusionNoZ = new ExtrusionNode();
		layer.addChildAtEnd(extrusionNoZ);

		new SpiralPrintFixer().fixSpiralPrint(
				List.of(new LayerPostProcessResult(layer, 0, null, null, null, 0, 0)));

		assertThat(layer.getChildren()).containsExactly(travel, extrusionNoZ);
	}
}
