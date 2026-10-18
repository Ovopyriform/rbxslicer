package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;

/**
 * Ported from the legacy {@code NodeManagementUtilitiesTestIgnore}'s live
 * {@code testFindPriorMovement} — its sole test still exercising a method with a real production
 * caller. That suite's other 4 non-commented tests are handled elsewhere: {@code
 * testRemoveUnretractNodes}/{@code testRehomeOrphanObjects_*}/{@code
 * testCalculatePerRetractExtrusionAndNode} are already covered by
 * {@code org.rbxslicer.postprocessor.pass.NodeRehabilitationTest} (that legacy behaviour landed
 * in M2's {@code NodeRehabilitation}). {@code testNextExtrusion}, {@code testFindPriorExtrusion},
 * and {@code testFindPriorMovementInPreviousSection} are dropped, not ported: the methods they
 * exercise ({@code findNextExtrusion}, {@code findPriorExtrusion}, {@code
 * findPriorMovementInPreviousSection}) have zero callers anywhere in the legacy {@code nouveau}
 * package outside this ignored suite (confirmed by search; {@code findNextExtrusion}'s only other
 * reference is a commented-out line in {@code CloseLogic}) and so were never ported — see
 * {@code PORTING_LEDGER.md}.
 */
class NozzleTreeSearchTest
{
	@Test
	void findPriorMovement_returnsImmediatelyPrecedingMovementAcrossSections()
	{
		FillSectionNode fill1 = new FillSectionNode();
		ExtrusionNode e1 = new ExtrusionNode();
		e1.getExtrusion().setE(1);
		fill1.addChildAtEnd(e1);

		FillSectionNode fill2 = new FillSectionNode();
		ExtrusionNode e7 = new ExtrusionNode();
		e7.getExtrusion().setE(1);
		ExtrusionNode e8 = new ExtrusionNode();
		e8.getExtrusion().setE(2);
		fill2.addChildAtEnd(e7);
		fill2.addChildAtEnd(e8);

		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.addChildAtEnd(fill1);
		toolSelect.addChildAtEnd(fill2);

		Optional<IMovementProvider> result = NozzleTreeSearch.findPriorMovement(e8);

		assertThat(result).containsSame(e7);
	}

	@Test
	void findPriorMovement_firstMovementInLayer_fallsBackToMovementBeforeLayer()
	{
		// Cura emits the travel to a layer's first line before the ;LAYER marker, so the layer
		// tree itself starts with an extrusion and the point it starts from is in the layer before.
		TravelNode lastTravelOfPreviousLayer = new TravelNode();
		LayerNode layer = new LayerNode(3);
		layer.setMovementBeforeLayer(lastTravelOfPreviousLayer);
		FillSectionNode fill = new FillSectionNode();
		ExtrusionNode first = new ExtrusionNode();
		fill.addChildAtEnd(first);
		layer.addChildAtEnd(fill);

		assertThat(NozzleTreeSearch.findPriorMovement(first)).containsSame(lastTravelOfPreviousLayer);
	}

	@Test
	void findPriorMovement_firstMovementInFirstLayer_isEmpty()
	{
		LayerNode layer = new LayerNode(0);
		FillSectionNode fill = new FillSectionNode();
		ExtrusionNode first = new ExtrusionNode();
		fill.addChildAtEnd(first);
		layer.addChildAtEnd(fill);

		assertThat(NozzleTreeSearch.findPriorMovement(first)).isEmpty();
	}

	@Test
	void findPriorMovement_prefersMovementInsideTheLayerOverMovementBeforeLayer()
	{
		LayerNode layer = new LayerNode(3);
		layer.setMovementBeforeLayer(new TravelNode());
		FillSectionNode fill = new FillSectionNode();
		ExtrusionNode earlier = new ExtrusionNode();
		ExtrusionNode later = new ExtrusionNode();
		fill.addChildAtEnd(earlier);
		fill.addChildAtEnd(later);
		layer.addChildAtEnd(fill);

		assertThat(NozzleTreeSearch.findPriorMovement(later)).containsSame(earlier);
	}
}
