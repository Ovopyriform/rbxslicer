package org.rbxslicer.postprocessor.helpers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.node.ToolSelectNode;

/**
 * Smoke test proving {@link TestDataGenerator} builds a usable
 * {@link LayerPostProcessResult} list — the fixture engine M4's aux-component tests depend on.
 */
class TestDataGeneratorTest
{
	@Test
	void generatesOneLayerResultPerLayerDefinitionWithDurationStamped()
	{
		List<LayerDefinition> layers = List.of(
				new LayerDefinition(0, new ToolDefinition[] { new ToolDefinition(0, 30.0, 10f) }));

		List<LayerPostProcessResult> results = TestDataGenerator.generateLayerResults(layers);

		assertThat(results).hasSize(1);
		LayerPostProcessResult result = results.get(0);
		assertThat(result.getLayerData().getLayerNumber()).isZero();
		assertThat(result.getLayerData().getFinishTimeFromStartOfPrint_secs()).contains(30.0);

		ToolSelectNode toolSelect = (ToolSelectNode) result.getLayerData().getChildren().get(0);
		assertThat(toolSelect.getToolNumber()).isZero();
		assertThat(toolSelect.getEstimatedDuration()).isEqualTo(30.0);
		assertThat(toolSelect.getStartTimeFromStartOfPrint_secs()).contains(0.0);
	}

	@Test
	void noDurationVariantLeavesTimingUnset()
	{
		List<LayerDefinition> layers = List.of(
				new LayerDefinition(0, new ToolDefinition[] { new ToolDefinition(0, 30.0, 10f) }));

		List<LayerPostProcessResult> results = TestDataGenerator.generateLayerResults_NoDuration(layers);

		assertThat(results.get(0).getLayerData().getFinishTimeFromStartOfPrint_secs()).isEmpty();
	}
}
