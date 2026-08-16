package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.NozzleValvePositionNode;
import org.rbxslicer.postprocessor.node.ToolReselectNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.settings.NozzleSettings;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Fresh tests against the M3 port of {@link OpenLogic} - ported from the legacy
 * {@code UtilityMethods.insertOpens}, which has no dedicated legacy test suite of its own to port
 * (it was exercised only transitively through the fully-commented {@code PostProcessorTest}).
 */
class OpenLogicTest
{
	private static PostProcessorSettings settings(int maxClosesBeforeNozzleReselect)
	{
		return new PostProcessorSettings(
				2, 0.4f, 0, 0, 0, 0, 0, false, false, false, 0.2f, maxClosesBeforeNozzleReselect,
				List.of(new NozzleSettings(0.8f, 0.5f), new NozzleSettings(0.8f, 0.5f)),
				java.util.Optional.empty(), java.util.Optional.empty());
	}

	@Test
	void insertOpens_bareExtrusionAfterClose_synthesizesFullOpenCarryingElidedReplenish()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(0);
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		ExtrusionNode closeNode = new ExtrusionNode();
		closeNode.getNozzlePosition().setB(0.3);
		closeNode.setElidedExtrusion(0.8);
		toolSelect.addChildAtEnd(closeNode);

		ExtrusionNode bareExtrusion = new ExtrusionNode();
		bareExtrusion.getExtrusion().setE(1);
		toolSelect.addChildAtEnd(bareExtrusion);

		OpenLogic openLogic = new OpenLogic(new PostProcessorFeatureSet(), settings(5), List.of("E", "D"));

		OpenResult result = openLogic.insertOpens(layer, null);

		assertThat(result.isNozzleOpen()).isTrue();
		assertThat(result.getOutstandingEReplenish()).isZero();
		assertThat(result.getLastToolNumber()).isZero();
		assertThat(result.getOpensInLastTool()).isEqualTo(1);

		// [closeNode, M109, nozzle-open(B1, replenish E0.8), bareExtrusion]
		assertThat(toolSelect.getChildren()).hasSize(4);
		assertThat(toolSelect.getChildren().get(0)).isSameAs(closeNode);
		assertThat(toolSelect.getChildren().get(1)).isInstanceOf(MCodeNode.class);
		GCodeEventNode inserted = toolSelect.getChildren().get(2);
		assertThat(inserted).isInstanceOf(NozzleValvePositionNode.class);
		assertThat(((NozzleValvePositionNode) inserted).renderForOutput()).contains("B1").contains("F150 E0.80000");
		assertThat(toolSelect.getChildren().get(3)).isSameAs(bareExtrusion);
	}

	@Test
	void insertOpens_toolChangeWithRetractAtToolchangeEnabled_addsReliefToLastCloseOfPriorTool()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(0);

		ToolSelectNode tool0 = new ToolSelectNode();
		tool0.setToolNumber(0);
		ExtrusionNode closeNode = new ExtrusionNode();
		closeNode.getNozzlePosition().setB(0.0);
		closeNode.getExtrusion().setE(1);
		tool0.addChildAtEnd(closeNode);

		ToolSelectNode tool1 = new ToolSelectNode();
		tool1.setToolNumber(1);
		ExtrusionNode nextExtrusion = new ExtrusionNode();
		nextExtrusion.getExtrusion().setE(1);
		tool1.addChildAtEnd(nextExtrusion);

		layer.addChildAtEnd(tool0);
		layer.addChildAtEnd(tool1);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.RETRACT_AT_TOOLCHANGE);

		OpenLogic openLogic = new OpenLogic(featureSet, settings(5), List.of("E", "D"));

		// Simulate the tail of tool0's own open-insertion having left a close in force.
		OpenResult carriedIn = new OpenResult(0, 0, false, 0, 1, closeNode);

		openLogic.insertOpens(layer, carriedIn);

		// RETRACT_AT_TOOLCHANGE relief is a *negative* E move added to the outgoing tool's last
		// close node, to relieve pressure on the now-unused nozzle - matches legacy exactly.
		assertThat(closeNode.getExtrusion().getE()).isEqualTo(-5.0);
		assertThat(closeNode.getCommentText()).contains("Adding retract at tool change");
	}

	@Test
	void insertOpens_opensExceedingMaxClosesBeforeReselect_insertsToolReselect()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(0);
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		ExtrusionNode bareExtrusion = new ExtrusionNode();
		bareExtrusion.getExtrusion().setE(1);
		toolSelect.addChildAtEnd(bareExtrusion);

		OpenLogic openLogic = new OpenLogic(new PostProcessorFeatureSet(), settings(0), List.of("E", "D"));

		// opensInLastTool already at 1 going in; maxClosesBeforeNozzleReselect=0, so this open
		// (opensInThisTool becomes 1 after increment) exceeds the threshold and forces a reselect.
		OpenResult carriedIn = new OpenResult(0, 0, false, 0, 1, null);

		OpenResult result = openLogic.insertOpens(layer, carriedIn);

		assertThat(result.getOpensInLastTool()).isZero();
		assertThat(toolSelect.getChildren()).anyMatch(ToolReselectNode.class::isInstance);
	}
}
