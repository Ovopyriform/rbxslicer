package org.rbxslicer.postprocessor.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.helpers.LayerDefinition;
import org.rbxslicer.postprocessor.helpers.TestDataGenerator;
import org.rbxslicer.postprocessor.helpers.ToolDefinition;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.settings.HeadType;

/**
 * Ported verbatim from the legacy {@code TimeAndVolumeCalcTest}'s 4 live tests — all pin the
 * ported {@code calculateVolumeAndTime}'s node-stamping behaviour against the already-ported
 * {@code TestDataGenerator} fixture engine.
 */
class TimeAndVolumeCalcTest
{
	@Test
	void calculateVolumeAndTime_stampsFinishTimeOnToolSelectItself()
	{
		List<LayerPostProcessResult> allLayerPostProcessResults = new ArrayList<>();
		LayerNode ln0 = new LayerNode(0);
		ToolSelectNode ts0 = new ToolSelectNode();
		ts0.setToolNumber(0);
		ExtrusionNode en0 = new ExtrusionNode();
		en0.getMovement().setX(100);
		en0.getMovement().setY(100);
		en0.getFeedrate().setFeedRate_mmPerMin(200);
		ExtrusionNode en1 = new ExtrusionNode();
		en1.getMovement().setX(0);
		en1.getMovement().setY(0);
		en1.getFeedrate().setFeedRate_mmPerMin(200);
		ts0.addChildAtEnd(en0);
		ts0.addChildAtEnd(en1);
		ln0.getChildren().add(ts0);

		allLayerPostProcessResults.add(new LayerPostProcessResult(ln0, 0, null, null, null, 200, 0));

		new TimeAndVolumeCalc(HeadType.DUAL_MATERIAL_HEAD).calculateVolumeAndTime(allLayerPostProcessResults);

		// The ToolSelectNode itself is stamped with just its own fixed 1s tool-select cost.
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0)
				.getFinishTimeFromStartOfPrint_secs()).contains(1.0);
	}

	@Test
	void calculateVolumeAndTime_leadingMCodeIsNotStamped()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 50, 100),
				new ToolDefinition(1, 500, 5000)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults_NoDuration(layers);
		allLayerPostProcessResults.get(0).getLayerData().addChildAtStart(new MCodeNode(999));

		new TimeAndVolumeCalc(HeadType.DUAL_MATERIAL_HEAD).calculateVolumeAndTime(allLayerPostProcessResults);

		// An M999 has no time cost of its own and is never reached with timeFromStart > 0 yet.
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0)
				.getFinishTimeFromStartOfPrint_secs()).isEmpty();
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(0)
				.getFinishTimeFromStartOfPrint_secs()).contains(1.0);
	}

	@Test
	void calculateVolumeAndTime_firstMovementIsStamped()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 50, 100),
				new ToolDefinition(1, 500, 5000)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults_NoDuration(layers);
		allLayerPostProcessResults.get(0).getLayerData().addChildAtStart(new MCodeNode(999));

		new TimeAndVolumeCalc(HeadType.DUAL_MATERIAL_HEAD).calculateVolumeAndTime(allLayerPostProcessResults);

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(0)
				.getFinishTimeFromStartOfPrint_secs()).isPresent();
	}

	@Test
	void calculateVolumeAndTime_toolSelectFinishTimeIsStamped()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 50, 100),
				new ToolDefinition(1, 500, 5000)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults_NoDuration(layers);
		allLayerPostProcessResults.get(0).getLayerData().addChildAtStart(new MCodeNode(999));

		new TimeAndVolumeCalc(HeadType.DUAL_MATERIAL_HEAD).calculateVolumeAndTime(allLayerPostProcessResults);

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)
				.getFinishTimeFromStartOfPrint_secs()).isPresent();
	}
}
