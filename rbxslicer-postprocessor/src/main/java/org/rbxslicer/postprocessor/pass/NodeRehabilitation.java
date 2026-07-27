package org.rbxslicer.postprocessor.pass;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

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

/**
 * The per-layer node-management phases that run before tool assignment/close logic (§3b phases
 * 1-3, 7-8 of {@code GCODE_POSTPROCESSING.md}). Ported from the legacy
 * {@code NodeManagementUtilities}. The search/lookup helpers used only by {@code CloseLogic}
 * (M3) — {@code findNextExtrusion}, {@code findAvailableExtrusion}, etc. — are not ported here;
 * they belong with their sole consumer.
 *
 * <p>Phases 4/5 ({@code movePerimeterSections}/{@code moveSupportSections}) and
 * {@code tidySections} are dropped per spec §3b/§14 verdicts — dead-gated (their only enabling
 * code is commented out in legacy) or entirely uncalled.
 */
public class NodeRehabilitation
{
	private final PostProcessorFeatureSet featureSet;
	private final List<NozzleProxy> nozzleProxies;

	public NodeRehabilitation(PostProcessorFeatureSet featureSet, List<NozzleProxy> nozzleProxies)
	{
		this.featureSet = featureSet;
		this.nozzleProxies = nozzleProxies;
	}

	/** Phase 1 (first layer only): drop a leading unretract with no matching retract before it. */
	public void removeFirstUnretractWithNoRetract(LayerNode layerNode)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);

		while (layerIterator.hasNext())
		{
			GCodeEventNode node = layerIterator.next();

			if (node instanceof RetractNode)
			{
				break;
			}
			else if (node instanceof UnretractNode)
			{
				node.removeFromParent();
				break;
			}
		}
	}

	/**
	 * Phase 2: delete unretracts (if {@link PostProcessorFeature#REMOVE_ALL_UNRETRACTS} is
	 * enabled) or fill them with the in-force nozzle's ejection volume (valve-less degradation).
	 */
	public void rehabilitateUnretractNodes(LayerNode layerNode)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);
		List<UnretractNode> nodesToDelete = new ArrayList<>();
		NozzleProxy nozzleInUse = nozzleProxies.get(0);

		while (layerIterator.hasNext())
		{
			GCodeEventNode node = layerIterator.next();

			if (node instanceof ToolSelectNode toolSelectNode)
			{
				nozzleInUse = nozzleProxies.get(toolSelectNode.getToolNumber());
			}
			else if (node instanceof UnretractNode unretractNode)
			{
				if (featureSet.isEnabled(PostProcessorFeature.REMOVE_ALL_UNRETRACTS))
				{
					nodesToDelete.add(unretractNode);
				}
				else
				{
					unretractNode.getExtrusion().setE(nozzleInUse.getNozzleSettings().ejectionVolumeMm3());
				}
			}
		}

		for (UnretractNode unretractNode : nodesToDelete)
		{
			unretractNode.removeFromParent();
		}
	}

	/**
	 * Phase 3: resolve {@code OrphanObjectDelineationNode}s into real {@code ObjectDelineationNode}s
	 * — "at start of file, treat as object 0; otherwise inherit the last layer's object" (§4).
	 */
	public void rehomeOrphanObjects(LayerNode layerNode, LayerPostProcessResult lastLayerResult)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);

		List<OrphanObjectDelineationNode> orphans = new ArrayList<>();
		while (layerIterator.hasNext())
		{
			GCodeEventNode node = layerIterator.next();
			if (node instanceof OrphanObjectDelineationNode orphanNode)
			{
				orphans.add(orphanNode);
			}
		}

		for (OrphanObjectDelineationNode orphanNode : orphans)
		{
			ObjectDelineationNode newObjectNode = new ObjectDelineationNode();

			int potentialObjectNumber = orphanNode.getPotentialObjectNumber();

			if (potentialObjectNumber < 0)
			{
				Optional<Integer> lastObjectNumber = lastLayerResult.getLastObjectNumber();
				if (lastObjectNumber.isPresent())
				{
					potentialObjectNumber = lastObjectNumber.get();
				}
				else
				{
					throw new IllegalStateException(
							"Cannot determine object number for orphan on layer " + layerNode.getLayerNumber());
				}

				if (potentialObjectNumber < 0)
				{
					potentialObjectNumber = 0;
				}
			}

			newObjectNode.setObjectNumber(potentialObjectNumber);

			List<GCodeEventNode> nodesToMove = new ArrayList<>(orphanNode.getChildren());
			for (GCodeEventNode nodeToMove : nodesToMove)
			{
				nodeToMove.removeFromParent();
				newObjectNode.addChildAtEnd(nodeToMove);
			}

			orphanNode.addSiblingBefore(newObjectNode);
			orphanNode.removeFromParent();
		}
	}

	/** Phase 7: recompute each section's cached total extrusion. */
	public void recalculateSectionExtrusion(LayerNode layerNode)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);

		while (layerIterator.hasNext())
		{
			GCodeEventNode node = layerIterator.next();
			if (node instanceof SectionNode sectionNode)
			{
				sectionNode.recalculateExtrusion();
			}
		}
	}

	/**
	 * Phase 8: annotate each retract with the extrusion since the last retract and the candidate
	 * sections a close may draw from, and (for valve-less heads) substitute a plain retract of
	 * exactly the ejection volume.
	 *
	 * <p><b>Ledger B-05, KEPT (reverted from an earlier FIXED attempt):</b> legacy resets
	 * {@code sectionNodes} by copying it into a new list of the <em>same contents</em> after each
	 * retract, rather than clearing it — so candidate sections accumulate without bound across
	 * every retract within one tool-select. An earlier pass "fixed" this by clearing instead, on
	 * the theory that unbounded accumulation was a pure bug with no output effect. It is not
	 * output-invisible: running the M5 golden-rung-C pipeline with the clearing version crashes
	 * in {@code CloseLogic.replaceOpenNozzleWithPartialOpen} ({@code List.get(-1)} on an empty
	 * {@code InScopeEvents}) for a retract whose own since-last-retract section list is empty —
	 * legacy's accumulation quirk is exactly what keeps that list non-empty in every real case.
	 * Kept bug-compatible per decision 5; see {@code PORTING_LEDGER.md} row B-05.
	 */
	public void calculatePerRetractExtrusionAndNode(LayerNode layerNode)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);

		ExtrusionNode lastExtrusionNode = null;
		double extrusionInRetract = 0;

		List<SectionNode> sectionNodes = new ArrayList<>();
		SectionNode lastSectionNode = null;

		NozzleProxy nozzleInUse = nozzleProxies.get(0);

		while (layerIterator.hasNext())
		{
			GCodeEventNode node = layerIterator.next();
			if (node instanceof ToolSelectNode toolSelectNode)
			{
				extrusionInRetract = 0;
				sectionNodes = new ArrayList<>();
				lastSectionNode = null;
				lastExtrusionNode = null;

				nozzleInUse = nozzleProxies.get(toolSelectNode.getToolNumber());
			}
			else if (node instanceof ExtrusionNode extrusionNode)
			{
				Optional<SectionNode> parentSection = lookForParentSectionNode(extrusionNode);
				if (parentSection.isPresent() && lastSectionNode != parentSection.get())
				{
					sectionNodes.add(parentSection.get());
					lastSectionNode = parentSection.get();
				}

				extrusionInRetract += extrusionNode.getExtrusion().getE();
				extrusionInRetract += extrusionNode.getExtrusion().getD();
				lastExtrusionNode = extrusionNode;
			}
			else if (node instanceof RetractNode retractNode)
			{
				retractNode.setExtrusionSinceLastRetract(extrusionInRetract);
				retractNode.setSectionsToConsider(sectionNodes);

				if (!featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES))
				{
					retractNode.getExtrusion().setE(-nozzleInUse.getNozzleSettings().ejectionVolumeMm3());
				}

				// B-05, reverted to KEPT: an earlier pass "fixed" this to clear sectionNodes
				// instead of copy-forward, believing unbounded accumulation across retracts was a
				// pure bug. It isn't output-invisible - golden rung C's pipeline run crashes
				// downstream in CloseLogic.replaceOpenNozzleWithPartialOpen (empty inScopeEvents,
				// List.get(-1)) once a retract's own since-last-retract section list is allowed to
				// be empty. Legacy's accumulation quirk is what keeps that list non-empty in
				// practice. Kept bug-compatible per decision 5 - see PORTING_LEDGER.md.
				sectionNodes = new ArrayList<>(sectionNodes);
				extrusionInRetract = 0;

				if (lastExtrusionNode != null)
				{
					retractNode.setPriorExtrusionNode(lastExtrusionNode);
					lastExtrusionNode = null;
				}
			}
		}
	}

	private Optional<SectionNode> lookForParentSectionNode(GCodeEventNode eventNode)
	{
		GCodeEventNode nodeUnderConsideration = eventNode;

		while (nodeUnderConsideration.hasParent())
		{
			GCodeEventNode parent = nodeUnderConsideration.getParent().get();
			if (parent instanceof SectionNode sectionNode)
			{
				return Optional.of(sectionNode);
			}
			nodeUnderConsideration = parent;
		}

		return Optional.empty();
	}
}
