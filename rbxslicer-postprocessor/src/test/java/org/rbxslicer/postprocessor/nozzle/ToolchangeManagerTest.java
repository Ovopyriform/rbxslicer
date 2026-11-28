package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.pass.CameraTriggerInserter;
import org.rbxslicer.postprocessor.settings.CameraTriggerInfo;
import org.rbxslicer.postprocessor.settings.NozzleSettings;

/**
 * Fresh tests against the M3 port of {@link ToolchangeManager} - ported from legacy
 * {@code UtilityMethods}' toolchange-suppression and camera/close coordination methods, which
 * (like the rest of {@code UtilityMethods}) has no dedicated legacy test suite of its own.
 */
class ToolchangeManagerTest
{
	private static NozzleProxy nozzle()
	{
		NozzleProxy proxy = new NozzleProxy(new NozzleSettings(2.0f, 0.1f));
		proxy.setNozzleReferenceNumber(0);
		return proxy;
	}

	private static ToolchangeManager manager(PostProcessorFeatureSet featureSet)
	{
		CloseLogic closeLogic = new CloseLogic(featureSet, new CloseUtilities(1, 0.4f), () -> "ID1");
		return new ToolchangeManager(
				featureSet, closeLogic, new CameraTriggerInserter(),
				new CameraTriggerInfo(false, false, 0, 0));
	}

	@Test
	void suppressUnnecessaryToolChanges_consecutiveSameTool_suppressesTheSecond()
	{
		LayerNode layer = new LayerNode();
		ToolSelectNode tool0a = new ToolSelectNode();
		tool0a.setToolNumber(0);
		ToolSelectNode tool0b = new ToolSelectNode();
		tool0b.setToolNumber(0);
		layer.addChildAtEnd(tool0a);
		layer.addChildAtEnd(tool0b);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		ToolchangeManager manager = manager(featureSet);

		manager.suppressUnnecessaryToolChangesAndInsertToolchangeCloses(layer, () -> null, List.of(nozzle()));

		assertThat(tool0a.isNodeOutputSuppressed()).isFalse();
		assertThat(tool0b.isNodeOutputSuppressed()).isTrue();
		assertThat(tool0b.isRedundant()).isTrue();
	}

	@Test
	void suppressUnnecessaryToolChanges_toolChangeDuringMovement_fusesIntoTrailingLayerChangeAndSuppresses()
	{
		LayerNode layer = new LayerNode();
		ToolSelectNode tool0 = new ToolSelectNode();
		tool0.setToolNumber(0);
		LayerChangeDirectiveNode layerChange = new LayerChangeDirectiveNode();
		tool0.addChildAtEnd(layerChange);

		ToolSelectNode tool1 = new ToolSelectNode();
		tool1.setToolNumber(1);

		layer.addChildAtEnd(tool0);
		layer.addChildAtEnd(tool1);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		ToolchangeManager manager = manager(featureSet);

		manager.suppressUnnecessaryToolChangesAndInsertToolchangeCloses(layer, () -> null, List.of(nozzle(), nozzle()));

		assertThat(layerChange.renderForOutput()).startsWith("T1");
		assertThat(tool1.isNodeOutputSuppressed()).isTrue();
		assertThat(tool1.isRedundant()).isFalse();
	}

	@Test
	void closeAtEndOfToolSelectIfNecessary_extrusionWithNoTrailingClose_insertsProgressiveClose()
	{
		LayerNode layer = new LayerNode();
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		FillSectionNode fill = new FillSectionNode();
		toolSelect.addChildAtEnd(fill);

		ExtrusionNode e1 = new ExtrusionNode();
		e1.getExtrusion().setE(1);
		ExtrusionNode e2 = new ExtrusionNode();
		e2.getExtrusion().setE(1);
		fill.addChildAtEnd(e1);
		fill.addChildAtEnd(e2);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);
		ToolchangeManager manager = manager(featureSet);

		manager.closeAtEndOfToolSelectIfNecessary(toolSelect, List.of(nozzle()));

		// e1/e2 together (2.0mm3) exactly cover the nozzle's ejection volume - the last-printed
		// extrusion (e2) should end up with B=0 (fully closed).
		assertThat(e2.getNozzlePosition().getB()).isEqualTo(0.0);
	}

	@Test
	void insertCameraTriggersAndCloses_disabledFeature_doesNothing()
	{
		LayerNode layer = new LayerNode();
		LayerChangeDirectiveNode layerChange = new LayerChangeDirectiveNode();
		layer.addChildAtEnd(layerChange);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		ToolchangeManager manager = manager(featureSet);

		manager.insertCameraTriggersAndCloses(layer, List.of(nozzle()));

		assertThat(layer.getChildren()).containsExactly(layerChange);
	}

	@Test
	void insertCameraTriggersAndCloses_enabled_appendsTriggerAroundLayerChange()
	{
		LayerNode layer = new LayerNode();
		LayerChangeDirectiveNode layerChange = new LayerChangeDirectiveNode();
		layer.addChildAtEnd(layerChange);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.INSERT_CAMERA_CONTROL_POINTS);
		ToolchangeManager manager = manager(featureSet);

		manager.insertCameraTriggersAndCloses(layer, List.of(nozzle()));

		assertThat(layer.getChildren()).hasSizeGreaterThan(1);
	}
}
