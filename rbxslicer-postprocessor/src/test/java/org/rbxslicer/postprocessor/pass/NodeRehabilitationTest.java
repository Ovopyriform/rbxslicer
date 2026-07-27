package org.rbxslicer.postprocessor.pass;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.ObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OrphanObjectDelineationNode;
import org.rbxslicer.postprocessor.node.RetractNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.UnretractNode;
import org.rbxslicer.postprocessor.nozzle.NozzleProxy;
import org.rbxslicer.postprocessor.settings.NozzleSettings;

class NodeRehabilitationTest
{
	private final List<NozzleProxy> nozzles = List.of(nozzle(0, 0.8f), nozzle(1, 1.2f));

	private static NozzleProxy nozzle(int number, float ejectionVolume)
	{
		NozzleProxy proxy = new NozzleProxy(new NozzleSettings(ejectionVolume, 0.5f));
		proxy.setNozzleReferenceNumber(number);
		return proxy;
	}

	@Test
	void removeFirstUnretractWithNoRetract_dropsLeadingUnretractOnly()
	{
		LayerNode layer = new LayerNode(0);
		UnretractNode leadingUnretract = new UnretractNode();
		ExtrusionNode extrusion = new ExtrusionNode();
		layer.addChildAtEnd(leadingUnretract);
		layer.addChildAtEnd(extrusion);

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles)
				.removeFirstUnretractWithNoRetract(layer);

		assertThat(layer.getChildren()).containsExactly(extrusion);
	}

	@Test
	void removeFirstUnretractWithNoRetract_stopsAtFirstRetract()
	{
		LayerNode layer = new LayerNode(0);
		RetractNode retract = new RetractNode();
		UnretractNode unretractAfterRetract = new UnretractNode();
		layer.addChildAtEnd(retract);
		layer.addChildAtEnd(unretractAfterRetract);

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles)
				.removeFirstUnretractWithNoRetract(layer);

		// A retract came first, so the unretract is left alone.
		assertThat(layer.getChildren()).containsExactly(retract, unretractAfterRetract);
	}

	@Test
	void rehabilitateUnretractNodes_removeAllUnretractsEnabled_deletesThem()
	{
		LayerNode layer = new LayerNode(0);
		UnretractNode unretract = new UnretractNode();
		layer.addChildAtEnd(unretract);

		PostProcessorFeatureSet features = new PostProcessorFeatureSet();
		features.enableFeature(PostProcessorFeature.REMOVE_ALL_UNRETRACTS);

		new NodeRehabilitation(features, nozzles).rehabilitateUnretractNodes(layer);

		assertThat(layer.getChildren()).isEmpty();
	}

	@Test
	void rehabilitateUnretractNodes_valveLess_fillsWithInForceNozzleEjectionVolume()
	{
		LayerNode layer = new LayerNode(0);
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(1);
		layer.addChildAtEnd(toolSelect);
		UnretractNode unretract = new UnretractNode();
		toolSelect.addChildAtEnd(unretract);

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles).rehabilitateUnretractNodes(layer);

		assertThat(unretract.getExtrusion().getE()).isEqualTo((double) 1.2f);
	}

	@Test
	void rehomeOrphanObjects_atStartOfFile_defaultsToObjectZero()
	{
		LayerNode layer = new LayerNode(0);
		OrphanObjectDelineationNode orphan = new OrphanObjectDelineationNode();
		orphan.setPotentialObjectNumber(-1);
		ExtrusionNode extrusion = new ExtrusionNode();
		orphan.addChildAtEnd(extrusion);
		layer.addChildAtEnd(orphan);

		LayerPostProcessResult noPriorLayer = new LayerPostProcessResult(
				new LayerNode(), -1, null, null, null, 0, 0);
		// getLastObjectNumber() is always Optional.of(...) per the ctor — simulate "unset" by
		// using a negative sentinel, matching legacy's own re-check for potentialObjectNumber < 0.

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles)
				.rehomeOrphanObjects(layer, noPriorLayer);

		assertThat(layer.getChildren()).hasSize(1);
		GCodeEventNode replaced = layer.getChildren().get(0);
		assertThat(replaced).isInstanceOf(ObjectDelineationNode.class);
		assertThat(((ObjectDelineationNode) replaced).getObjectNumber()).isZero();
		assertThat(replaced.getChildren()).containsExactly(extrusion);
	}

	@Test
	void rehomeOrphanObjects_inheritsLastLayersObjectNumber()
	{
		LayerNode layer = new LayerNode(1);
		OrphanObjectDelineationNode orphan = new OrphanObjectDelineationNode();
		orphan.setPotentialObjectNumber(-1);
		layer.addChildAtEnd(orphan);

		LayerPostProcessResult priorLayer = new LayerPostProcessResult(
				new LayerNode(), 3, null, null, null, 0, 0);

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles)
				.rehomeOrphanObjects(layer, priorLayer);

		ObjectDelineationNode replaced = (ObjectDelineationNode) layer.getChildren().get(0);
		assertThat(replaced.getObjectNumber()).isEqualTo(3);
	}

	@Test
	void calculatePerRetractExtrusionAndNode_bugB05Kept_sectionsAccumulateAcrossRetracts()
	{
		LayerNode layer = new LayerNode(0);
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		SectionNode section1 = new org.rbxslicer.postprocessor.node.FillSectionNode();
		ExtrusionNode e1 = new ExtrusionNode();
		e1.getExtrusion().setE(1.0);
		section1.addChildAtEnd(e1);
		toolSelect.addChildAtEnd(section1);
		RetractNode retract1 = new RetractNode();
		toolSelect.addChildAtEnd(retract1);

		SectionNode section2 = new org.rbxslicer.postprocessor.node.SkinSectionNode();
		ExtrusionNode e2 = new ExtrusionNode();
		e2.getExtrusion().setE(1.0);
		section2.addChildAtEnd(e2);
		toolSelect.addChildAtEnd(section2);
		RetractNode retract2 = new RetractNode();
		toolSelect.addChildAtEnd(retract2);

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles)
				.calculatePerRetractExtrusionAndNode(layer);

		// Ledger B-05, kept bug-compatible: retract2 accumulates section1 AND section2, not just
		// section2 - legacy copies sectionNodes forward rather than clearing it per retract, and
		// this accumulation is load-bearing (see CloseLogic's crash-without-it, in this class's
		// javadoc and PORTING_LEDGER.md row B-05).
		assertThat(retract1.getSectionsToConsider()).containsExactly(section1);
		assertThat(retract2.getSectionsToConsider()).containsExactly(section1, section2);
	}

	@Test
	void recalculateSectionExtrusion_sumsChildExtrusionE()
	{
		LayerNode layer = new LayerNode(0);
		SectionNode section = new org.rbxslicer.postprocessor.node.FillSectionNode();
		ExtrusionNode e1 = new ExtrusionNode();
		e1.getExtrusion().setE(1.5);
		ExtrusionNode e2 = new ExtrusionNode();
		e2.getExtrusion().setE(2.5);
		section.addChildAtEnd(e1);
		section.addChildAtEnd(e2);
		layer.addChildAtEnd(section);

		new NodeRehabilitation(new PostProcessorFeatureSet(), nozzles).recalculateSectionExtrusion(layer);

		assertThat(section.getTotalExtrusion()).isEqualTo(4.0);
	}
}
