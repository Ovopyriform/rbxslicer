package org.rbxslicer.postprocessor.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.helpers.LayerDefinition;
import org.rbxslicer.postprocessor.helpers.TestDataGenerator;
import org.rbxslicer.postprocessor.helpers.ToolDefinition;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.NozzleValvePositionNode;
import org.rbxslicer.postprocessor.settings.HeadType;

/**
 * Ported verbatim from the legacy {@code OutputVerifierTest}'s 5 live tests — all pin the
 * "no false positive" side of {@code OutputVerifier}, using the already-ported
 * {@code TestDataGenerator} fixture engine.
 */
class OutputVerifierTest
{
	@Test
	void verifyAllLayers_noNozzleOpen_reportsNothing()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		List<VerifierResult> verifierResults =
				new OutputVerifier(featureSet).verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).isEmpty();
	}

	@Test
	void verifyAllLayers_allGood_reportsNothing()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		NozzleValvePositionNode openNozzle = new NozzleValvePositionNode();
		openNozzle.getNozzlePosition().setB(1.0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtStart(openNozzle);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		List<VerifierResult> verifierResults =
				new OutputVerifier(featureSet).verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).isEmpty();
	}

	@Test
	void verifyAllLayers_heaterOnOff_reportsNothing()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500),
				new ToolDefinition(0, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		NozzleValvePositionNode openNozzle = new NozzleValvePositionNode();
		openNozzle.getNozzlePosition().setB(1.0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtStart(openNozzle);

		MCodeNode switchOffNozzle0 = new MCodeNode();
		switchOffNozzle0.setMNumber(104);
		switchOffNozzle0.setSNumber(0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtEnd(switchOffNozzle0);

		MCodeNode heatNozzle0 = new MCodeNode();
		heatNozzle0.setMNumber(104);
		heatNozzle0.setSOnly(true);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(2).addChildAtStart(heatNozzle0);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		List<VerifierResult> verifierResults =
				new OutputVerifier(featureSet).verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).isEmpty();
	}

	@Test
	void verifyAllLayers_nozzleCloseInExtrusion_reportsNothing()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		NozzleValvePositionNode openNozzle = new NozzleValvePositionNode();
		openNozzle.getNozzlePosition().setB(1.0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtStart(openNozzle);

		ExtrusionNode extrusionToOperateOn = (ExtrusionNode)
				allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).getAbsolutelyTheLastEvent();
		extrusionToOperateOn.getExtrusion().dNotInUse();
		extrusionToOperateOn.getExtrusion().eNotInUse();
		extrusionToOperateOn.getNozzlePosition().setB(0);

		NozzleValvePositionNode openNozzle2 = new NozzleValvePositionNode();
		openNozzle2.getNozzlePosition().setB(1.0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).addChildAtStart(openNozzle2);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		List<VerifierResult> verifierResults =
				new OutputVerifier(featureSet).verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).isEmpty();
	}

	@Test
	void verifyAllLayers_nozzleCloseInExtrusionWithRetract_reportsNothing()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		NozzleValvePositionNode openNozzle = new NozzleValvePositionNode();
		openNozzle.getNozzlePosition().setB(1.0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtStart(openNozzle);

		ExtrusionNode extrusionToOperateOn = (ExtrusionNode)
				allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).getAbsolutelyTheLastEvent();
		extrusionToOperateOn.getExtrusion().dNotInUse();
		extrusionToOperateOn.getExtrusion().eNotInUse();
		extrusionToOperateOn.getNozzlePosition().setB(0);
		extrusionToOperateOn.getExtrusion().setE(-10);

		NozzleValvePositionNode openNozzle2 = new NozzleValvePositionNode();
		openNozzle2.getNozzlePosition().setB(1.0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).addChildAtStart(openNozzle2);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		List<VerifierResult> verifierResults =
				new OutputVerifier(featureSet).verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).isEmpty();
	}

	/**
	 * None of the 5 tests ported above (mechanically, from the legacy suite) ever trigger a real
	 * violation - they only pin the "no false positive" path. Added fresh to close that gap.
	 */
	@Test
	void verifyAllLayers_extrusionWhileHeaterOff_reportsExtrudeNoHeat()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		MCodeNode switchOffHeater0 = new MCodeNode();
		switchOffHeater0.setMNumber(104);
		switchOffHeater0.setSNumber(0);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtStart(switchOffHeater0);

		OutputVerifier verifier = new OutputVerifier(new PostProcessorFeatureSet());
		List<VerifierResult> verifierResults = verifier.verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).hasSize(1);
		assertThat(verifierResults.get(0).getResultType()).isEqualTo(VerifierResult.ResultType.EXTRUDE_NO_HEAT);
	}

	@Test
	void verifyAllLayers_extrusionWhileNotFullyOpen_reportsExtrudeNotFullyOpen()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5, 10)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		NozzleValvePositionNode partialOpen = new NozzleValvePositionNode();
		partialOpen.getNozzlePosition().setB(0.5);
		allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).addChildAtStart(partialOpen);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		List<VerifierResult> verifierResults =
				new OutputVerifier(featureSet).verifyAllLayers(allLayerPostProcessResults, HeadType.DUAL_MATERIAL_HEAD);

		assertThat(verifierResults).hasSize(1);
		assertThat(verifierResults.get(0).getResultType()).isEqualTo(VerifierResult.ResultType.EXTRUDE_NOT_FULLY_OPEN);
	}
}
