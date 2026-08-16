package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.PostProcessingMode;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.InnerPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.ObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.SupportSectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.settings.NozzleSettings;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Ported from the legacy {@code NozzleAssignmentUtilitiesTestIgnore}'s 4 live tests (its 5th is
 * commented out in the source, not ported). Revives the Surefire-skipped suite under a real name
 * per the M3 gate. {@code HeadFile}/Guice/{@code RoboxProfile} plumbing legacy needed just to
 * construct a {@code NozzleProxy} list is dropped — {@link ToolAssignment} takes the plain
 * {@link PostProcessorSettings} contract instead (§19 decision 4).
 */
class ToolAssignmentTest
{
	private static PostProcessorSettings settings(int fillNozzle, int perimeterNozzle, int supportNozzle)
	{
		return new PostProcessorSettings(
				2, 0.4f, 0, fillNozzle, perimeterNozzle, supportNozzle, supportNozzle, false, false, false, 0.2f, 5,
				List.of(new NozzleSettings(0.8f, 0.5f), new NozzleSettings(0.8f, 0.5f)),
				Optional.empty(), Optional.empty());
	}

	private static List<NozzleProxy> nozzleProxies(PostProcessorSettings settings)
	{
		return List.of(
				proxy(settings.nozzle(0), 0),
				proxy(settings.nozzle(1), 1));
	}

	private static NozzleProxy proxy(NozzleSettings nozzleSettings, int number)
	{
		NozzleProxy proxy = new NozzleProxy(nozzleSettings);
		proxy.setNozzleReferenceNumber(number);
		return proxy;
	}

	private static ExtrusionNode extrusion()
	{
		ExtrusionNode node = new ExtrusionNode();
		node.getExtrusion().setE(1);
		return node;
	}

	@Test
	void assignExtrusionToCorrectExtruder_supportInFirstMaterial_remapsDByToolNumber()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(1);

		ToolSelectNode tool1 = new ToolSelectNode();
		tool1.setToolNumber(0);
		ToolSelectNode tool2 = new ToolSelectNode();
		tool2.setToolNumber(1);
		ToolSelectNode tool3 = new ToolSelectNode();
		tool3.setToolNumber(0);

		OuterPerimeterSectionNode outer1 = new OuterPerimeterSectionNode();
		ExtrusionNode outer1Extrusion = extrusion();
		outer1.addChildAtEnd(outer1Extrusion);
		tool1.addChildAtEnd(outer1);

		FillSectionNode fill1 = new FillSectionNode();
		ExtrusionNode fill1Extrusion = extrusion();
		fill1.addChildAtEnd(fill1Extrusion);
		tool2.addChildAtEnd(fill1);

		OuterPerimeterSectionNode outer2 = new OuterPerimeterSectionNode();
		ExtrusionNode outer2Extrusion = extrusion();
		outer2.addChildAtEnd(outer2Extrusion);
		tool3.addChildAtEnd(outer2);

		layer.addChildAtEnd(tool1);
		layer.addChildAtEnd(tool2);
		layer.addChildAtEnd(tool3);

		ToolAssignment toolAssignment = new ToolAssignment(
				nozzleProxies(settings(0, 0, 0)),
				settings(0, 0, 0),
				PostProcessingMode.SUPPORT_IN_FIRST_MATERIAL,
				Map.of());

		toolAssignment.assignExtrusionToCorrectExtruder(layer);

		assertThat(((IExtrusionProvider) outer2Extrusion).getExtrusion().isEInUse()).isFalse();
		assertThat(((IExtrusionProvider) outer2Extrusion).getExtrusion().isDInUse()).isTrue();

		assertThat(((IExtrusionProvider) fill1Extrusion).getExtrusion().isEInUse()).isTrue();
		assertThat(((IExtrusionProvider) fill1Extrusion).getExtrusion().isDInUse()).isFalse();

		assertThat(((IExtrusionProvider) outer1Extrusion).getExtrusion().isEInUse()).isFalse();
		assertThat(((IExtrusionProvider) outer1Extrusion).getExtrusion().isDInUse()).isTrue();
	}

	@Test
	void insertNozzleControlSectionsByObject_twoObjects_groupsSectionsByResolvedTool()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(1);

		ObjectDelineationNode object1 = new ObjectDelineationNode();
		object1.setObjectNumber(0);
		ObjectDelineationNode object2 = new ObjectDelineationNode();
		object2.setObjectNumber(1);

		InnerPerimeterSectionNode inner1 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer1 = new OuterPerimeterSectionNode();
		FillSectionNode fill1 = new FillSectionNode();
		FillSectionNode fill2 = new FillSectionNode();
		InnerPerimeterSectionNode inner2 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer2 = new OuterPerimeterSectionNode();

		inner1.addChildAtEnd(extrusion());
		outer1.addChildAtEnd(extrusion());
		fill1.addChildAtEnd(extrusion());
		fill2.addChildAtEnd(extrusion());
		inner2.addChildAtEnd(extrusion());
		outer2.addChildAtEnd(extrusion());

		object1.addChildAtEnd(inner1);
		object1.addChildAtEnd(outer1);
		object1.addChildAtEnd(fill1);

		object2.addChildAtEnd(fill2);
		object2.addChildAtEnd(inner2);
		object2.addChildAtEnd(outer2);

		layer.addChildAtEnd(object1);
		layer.addChildAtEnd(object2);

		LayerPostProcessResult lastLayerResult = new LayerPostProcessResult(layer, 0, null, null, null, -1, 0);

		Map<Integer, Integer> objectToNozzleNumberMap = new HashMap<>();
		objectToNozzleNumberMap.put(0, 0);
		objectToNozzleNumberMap.put(1, 1);

		ToolAssignment toolAssignment = new ToolAssignment(
				nozzleProxies(settings(0, 0, 0)),
				settings(0, 0, 0),
				PostProcessingMode.SUPPORT_IN_FIRST_MATERIAL,
				objectToNozzleNumberMap);

		int lastObjectNumber = toolAssignment.insertNozzleControlSectionsByObject(layer, lastLayerResult);

		assertThat(lastObjectNumber).isEqualTo(1);
		assertThat(layer.getChildren()).hasSize(2);
		assertThat(layer.getChildren().get(0)).isInstanceOf(ToolSelectNode.class);
		assertThat(layer.getChildren().get(1)).isInstanceOf(ToolSelectNode.class);

		ToolSelectNode tool1 = (ToolSelectNode) layer.getChildren().get(0);
		ToolSelectNode tool2 = (ToolSelectNode) layer.getChildren().get(1);

		assertThat(tool1.getChildren()).containsExactly(inner1, outer1, fill1);
		assertThat(tool2.getChildren()).containsExactly(fill2, inner2, outer2);
	}

	@Test
	void insertNozzleControlSectionsByObject_missingObjectInNozzleMap_throwsIllegalStateException()
	{
		// Ledger B-07: legacy unboxes objectToNozzleNumberMap.get(...) without a presence check
		// (NPE risk). Fixed here with an explicit, loud failure instead.
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(1);

		ObjectDelineationNode object1 = new ObjectDelineationNode();
		object1.setObjectNumber(0);
		FillSectionNode fill = new FillSectionNode();
		fill.addChildAtEnd(extrusion());
		object1.addChildAtEnd(fill);
		layer.addChildAtEnd(object1);

		LayerPostProcessResult lastLayerResult = new LayerPostProcessResult(layer, 0, null, null, null, -1, 0);

		// NO_AVAILABLE_EXTRUDERS isn't TASK_BASED/SUPPORT_IN_*/LEAVE_TOOL_CHANGES_ALONE_*/FORCED_*,
		// so resolveToolNumber falls through to requiredNozzleForObject - and the map is empty.
		ToolAssignment toolAssignment = new ToolAssignment(
				nozzleProxies(settings(0, 0, 0)),
				settings(0, 0, 0),
				PostProcessingMode.NO_AVAILABLE_EXTRUDERS,
				Map.of());

		assertThatThrownBy(() -> toolAssignment.insertNozzleControlSectionsByObject(layer, lastLayerResult))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("0");
	}

	@Test
	void insertNozzleControlSectionsByObject_supportSections_splitAcrossToolChangesOnObjectBoundary()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(1);

		ObjectDelineationNode object1 = new ObjectDelineationNode();
		object1.setObjectNumber(0);
		ObjectDelineationNode object2 = new ObjectDelineationNode();
		object2.setObjectNumber(1);
		ObjectDelineationNode object3 = new ObjectDelineationNode();
		object3.setObjectNumber(0);

		InnerPerimeterSectionNode inner1 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer1 = new OuterPerimeterSectionNode();
		SupportSectionNode support1 = new SupportSectionNode();
		InnerPerimeterSectionNode inner2 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer2 = new OuterPerimeterSectionNode();
		SupportSectionNode support2 = new SupportSectionNode();
		InnerPerimeterSectionNode inner3 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer3 = new OuterPerimeterSectionNode();
		SupportSectionNode support3 = new SupportSectionNode();

		inner1.addChildAtEnd(extrusion());
		outer1.addChildAtEnd(extrusion());
		support1.addChildAtEnd(extrusion());
		inner2.addChildAtEnd(extrusion());
		outer2.addChildAtEnd(extrusion());
		support2.addChildAtEnd(extrusion());
		inner3.addChildAtEnd(extrusion());
		outer3.addChildAtEnd(extrusion());
		support3.addChildAtEnd(extrusion());

		object1.addChildAtEnd(inner1);
		object1.addChildAtEnd(outer1);
		object1.addChildAtEnd(support1);

		object2.addChildAtEnd(inner2);
		object2.addChildAtEnd(outer2);
		object2.addChildAtEnd(support2);

		object3.addChildAtEnd(inner3);
		object3.addChildAtEnd(outer3);
		object3.addChildAtEnd(support3);

		layer.addChildAtEnd(object1);
		layer.addChildAtEnd(object2);
		layer.addChildAtEnd(object3);

		LayerPostProcessResult lastLayerResult = new LayerPostProcessResult(layer, 0, null, null, null, -1, 0);

		Map<Integer, Integer> objectToNozzleNumberMap = new HashMap<>();
		objectToNozzleNumberMap.put(0, 0);
		objectToNozzleNumberMap.put(1, 1);
		objectToNozzleNumberMap.put(2, 0);

		ToolAssignment toolAssignment = new ToolAssignment(
				nozzleProxies(settings(0, 0, 0)),
				settings(0, 0, 0),
				PostProcessingMode.SUPPORT_IN_FIRST_MATERIAL,
				objectToNozzleNumberMap);

		int lastObjectNumber = toolAssignment.insertNozzleControlSectionsByObject(layer, lastLayerResult);

		assertThat(lastObjectNumber).isZero();
		assertThat(layer.getChildren()).hasSize(4);

		ToolSelectNode tool1 = (ToolSelectNode) layer.getChildren().get(0);
		ToolSelectNode tool2 = (ToolSelectNode) layer.getChildren().get(1);
		ToolSelectNode tool3 = (ToolSelectNode) layer.getChildren().get(2);
		ToolSelectNode tool4 = (ToolSelectNode) layer.getChildren().get(3);

		assertThat(tool1.getChildren()).containsExactly(inner1, outer1);
		assertThat(tool2.getChildren()).containsExactly(support1, inner2, outer2, support2);
		assertThat(tool3.getChildren()).containsExactly(inner3, outer3);
		assertThat(tool4.getChildren()).containsExactly(support3);
	}

	@Test
	void insertNozzleControlSectionsByObject_supportInSecondMaterial_supportGoesToOwnToolPerObject()
	{
		LayerNode layer = new LayerNode();
		layer.setLayerNumber(1);

		ObjectDelineationNode object1 = new ObjectDelineationNode();
		object1.setObjectNumber(0);
		ObjectDelineationNode object2 = new ObjectDelineationNode();
		object2.setObjectNumber(1);
		ObjectDelineationNode object3 = new ObjectDelineationNode();
		object3.setObjectNumber(0);

		InnerPerimeterSectionNode inner1 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer1 = new OuterPerimeterSectionNode();
		SupportSectionNode support1 = new SupportSectionNode();
		InnerPerimeterSectionNode inner2 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer2 = new OuterPerimeterSectionNode();
		SupportSectionNode support2 = new SupportSectionNode();
		InnerPerimeterSectionNode inner3 = new InnerPerimeterSectionNode();
		OuterPerimeterSectionNode outer3 = new OuterPerimeterSectionNode();
		SupportSectionNode support3 = new SupportSectionNode();

		inner1.addChildAtEnd(extrusion());
		outer1.addChildAtEnd(extrusion());
		support1.addChildAtEnd(extrusion());
		inner2.addChildAtEnd(extrusion());
		outer2.addChildAtEnd(extrusion());
		support2.addChildAtEnd(extrusion());
		inner3.addChildAtEnd(extrusion());
		outer3.addChildAtEnd(extrusion());
		support3.addChildAtEnd(extrusion());

		object1.addChildAtEnd(inner1);
		object1.addChildAtEnd(outer1);
		object1.addChildAtEnd(support1);

		object2.addChildAtEnd(inner2);
		object2.addChildAtEnd(outer2);
		object2.addChildAtEnd(support2);

		object3.addChildAtEnd(inner3);
		object3.addChildAtEnd(outer3);
		object3.addChildAtEnd(support3);

		layer.addChildAtEnd(object1);
		layer.addChildAtEnd(object2);
		layer.addChildAtEnd(object3);

		LayerPostProcessResult lastLayerResult = new LayerPostProcessResult(layer, 0, null, null, null, -1, 0);

		Map<Integer, Integer> objectToNozzleNumberMap = new HashMap<>();
		objectToNozzleNumberMap.put(0, 1);
		objectToNozzleNumberMap.put(1, 0);
		objectToNozzleNumberMap.put(2, 1);

		ToolAssignment toolAssignment = new ToolAssignment(
				nozzleProxies(settings(0, 0, 0)),
				settings(0, 0, 0),
				PostProcessingMode.SUPPORT_IN_FIRST_MATERIAL,
				objectToNozzleNumberMap);

		int lastObjectNumber = toolAssignment.insertNozzleControlSectionsByObject(layer, lastLayerResult);

		assertThat(lastObjectNumber).isZero();
		assertThat(layer.getChildren()).hasSize(3);

		ToolSelectNode tool1 = (ToolSelectNode) layer.getChildren().get(0);
		ToolSelectNode tool2 = (ToolSelectNode) layer.getChildren().get(1);
		ToolSelectNode tool3 = (ToolSelectNode) layer.getChildren().get(2);

		assertThat(tool1.getChildren()).containsExactly(inner1, outer1, support1);
		assertThat(tool2.getChildren()).containsExactly(inner2, outer2);
		assertThat(tool3.getChildren()).containsExactly(support2, inner3, outer3, support3);
	}
}
