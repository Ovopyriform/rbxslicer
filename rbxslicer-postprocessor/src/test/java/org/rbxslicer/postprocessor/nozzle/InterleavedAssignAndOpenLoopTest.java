package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.PostProcessingMode;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.NozzleValvePositionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.settings.NozzleSettings;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Pins the approved plan's "Hazard 1": {@code ToolAssignment.assignExtrusionToCorrectExtruder}
 * and {@code OpenLogic.insertOpens} must run as ONE interleaved per-layer loop, threading
 * {@code lastOpenResult} forward layer-by-layer - confirmed verbatim against legacy
 * {@code PostProcessor.java:343-364}. Splitting this into two separate whole-file passes (assign
 * every layer, then open every layer) breaks replenish-volume continuity across the layer
 * boundary and would produce a wrong-but-plausible result that a per-class unit-test suite alone
 * would not catch - only an interleaved-loop test like this one does.
 */
class InterleavedAssignAndOpenLoopTest
{
	@Test
	void replenishCarriesForwardAcrossLayerBoundaryOnlyWhenLoopIsInterleaved()
	{
		PostProcessorSettings settings = new PostProcessorSettings(
				2, 0.4f, 0, 0, 0, 0, 0, false, false, false, 0.2f, 5,
				List.of(new NozzleSettings(0.8f, 0.5f)), Optional.empty(), Optional.empty());
		List<NozzleProxy> nozzleProxies = List.of(new NozzleProxy(new NozzleSettings(0.8f, 0.5f)));
		ToolAssignment toolAssignment = new ToolAssignment(
				nozzleProxies, settings, PostProcessingMode.TASK_BASED_NOZZLE_SELECTION, Map.of());
		OpenLogic openLogic = new OpenLogic(new PostProcessorFeatureSet(), settings, List.of("E"));

		// Layer 0: a close leaves elided extrusion in force at the end of the layer.
		LayerNode layer0 = new LayerNode();
		layer0.setLayerNumber(0);
		ToolSelectNode tool0Layer0 = new ToolSelectNode();
		tool0Layer0.setToolNumber(0);
		layer0.addChildAtEnd(tool0Layer0);
		FillSectionNode fill0 = new FillSectionNode();
		tool0Layer0.addChildAtEnd(fill0);
		ExtrusionNode closeNode = new ExtrusionNode();
		closeNode.getNozzlePosition().setB(0.4);
		closeNode.setElidedExtrusion(0.6);
		fill0.addChildAtEnd(closeNode);

		// Layer 1: a bare extrusion that must be opened, carrying layer 0's elided replenish.
		LayerNode layer1 = new LayerNode();
		layer1.setLayerNumber(1);
		ToolSelectNode tool0Layer1 = new ToolSelectNode();
		tool0Layer1.setToolNumber(0);
		layer1.addChildAtEnd(tool0Layer1);
		FillSectionNode fill1 = new FillSectionNode();
		tool0Layer1.addChildAtEnd(fill1);
		ExtrusionNode bareExtrusion = new ExtrusionNode();
		bareExtrusion.getExtrusion().setE(1);
		fill1.addChildAtEnd(bareExtrusion);

		List<LayerNode> layers = List.of(layer0, layer1);

		// The interleaved loop the plan mandates: assign then open, per layer, in one pass.
		OpenResult lastOpenResult = null;
		for (LayerNode layer : layers)
		{
			toolAssignment.assignExtrusionToCorrectExtruder(layer);
			lastOpenResult = openLogic.insertOpens(layer, lastOpenResult);
		}

		NozzleValvePositionNode insertedOpen = (NozzleValvePositionNode) fill1.getChildren().stream()
				.filter(NozzleValvePositionNode.class::isInstance)
				.findFirst()
				.orElseThrow();

		// Only reachable if layer 1's open saw layer 0's close via a carried-forward OpenResult -
		// two independent whole-file passes (assign-all, then open-all with no per-layer threading)
		// would lose this because insertOpens would never be told about layer 0's elided extrusion.
		assertThat(insertedOpen.renderForOutput()).contains("F150 E0.60000");
	}
}
