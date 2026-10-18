package org.rbxslicer.postprocessor.nozzle;

import java.util.Iterator;
import java.util.LinkedList;
import java.util.Optional;

import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithOrigin;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;

/**
 * Tree-search helpers used exclusively by {@link CloseLogic}. Ported from the legacy
 * {@code NodeManagementUtilities} — the subset of that class's methods with no consumer outside
 * the close-logic path ({@code findNextMovement}, {@code findPriorMovement*},
 * {@code findAvailableExtrusion}, {@code lookForParentSectionNode}). {@code NodeManagementUtilities}
 * itself was dissolved: its M2-owned per-layer phases landed in {@code pass.NodeRehabilitation};
 * these close-only helpers land here, with their sole consumer.
 */
public final class NozzleTreeSearch
{
	private NozzleTreeSearch()
	{
	}

	public record AvailableExtrusion(double availableExtrusion, GCodeEventNode lastNodeExamined)
	{
	}

	/**
	 * Sums E+D over the in-scope window starting at {@code startNodeIndex}, stopping at the
	 * first node with an explicit B value set. <b>Note:</b> unlike
	 * {@code CloseLogic.extractAvailableMovements} (E only — ledger-tracked inconsistency, see
	 * {@code GCODE_POSTPROCESSING.md} §15/B-04), this sums both E and D.
	 */
	public static AvailableExtrusion findAvailableExtrusion(InScopeEvents inScopeEvents, int startNodeIndex, boolean forwards)
	{
		double availableExtrusion = 0;
		GCodeEventNode lastNodeExamined = null;

		int delta = forwards ? -1 : 1;

		for (int i = startNodeIndex; i >= 0 && i < inScopeEvents.getInScopeEvents().size(); i += delta)
		{
			GCodeEventNode node = inScopeEvents.getInScopeEvents().get(i);

			if (node instanceof INozzlePositionProvider provider && provider.getNozzlePosition().isBSet())
			{
				break;
			}

			if (node instanceof IExtrusionProvider extrusionProvider)
			{
				lastNodeExamined = node;
				availableExtrusion += extrusionProvider.getExtrusion().getE();
				availableExtrusion += extrusionProvider.getExtrusion().getD();
			}
		}
		return new AvailableExtrusion(availableExtrusion, lastNodeExamined);
	}

	public static Optional<SectionNode> lookForParentSectionNode(GCodeEventNode eventNode)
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

	/**
	 * Backward tree-spanning search from {@code node}'s parent for the nearest movement node.
	 * Falls back to the previous layer's last movement ({@link LayerNode#getMovementBeforeLayer()})
	 * when {@code node} is the first movement in its own layer's tree.
	 */
	public static Optional<IMovementProvider> findPriorMovement(GCodeEventNode node)
	{
		Iterator<GCodeEventNode> childIterator = node.treeSpanningBackwardsIterator();
		while (childIterator.hasNext())
		{
			GCodeEventNode childNode = childIterator.next();
			if (childNode instanceof IMovementProvider movementProvider)
			{
				return Optional.of(movementProvider);
			}
		}

		GCodeEventNode root = node;
		while (root.hasParent())
		{
			root = root.getParent().get();
		}
		if (root instanceof LayerNode layerNode)
		{
			return layerNode.getMovementBeforeLayer();
		}
		return Optional.empty();
	}

	/**
	 * Forward tree-spanning search for the next movement node, resuming from {@code node}'s
	 * position under {@code topLevelNode} — used when a backward search from {@code node} itself
	 * hits the very start of the tree and must instead look forward from where it left off.
	 */
	public static Optional<IMovementProvider> findNextMovement(GCodeEventNode topLevelNode, GCodeEventNode node)
	{
		LinkedList<GCodeEventNode> nodeHierarchy = new LinkedList<>();
		boolean foundTopLevel = false;
		GCodeEventNode currentNode = node;
		nodeHierarchy.add(node);

		while (currentNode.getParent().isPresent() && !foundTopLevel)
		{
			GCodeEventNode parent = currentNode.getParent().get();
			if (parent == topLevelNode)
			{
				foundTopLevel = true;
			}
			else
			{
				nodeHierarchy.addFirst(parent);
			}
			currentNode = parent;
		}

		Iterator<GCodeEventNode> childIterator = topLevelNode.treeSpanningIterator(nodeHierarchy);
		while (childIterator.hasNext())
		{
			GCodeEventNode childNode = childIterator.next();
			if (childNode instanceof IMovementProvider movementProvider)
			{
				return Optional.of(movementProvider);
			}
		}
		return Optional.empty();
	}

	/**
	 * The two movement points immediately preceding {@code seed} (searching backwards) — the
	 * "final segment" a perimeter-intersection search probes from.
	 */
	public static Optional<SearchSegment> findPriorMovementPoints(GCodeEventNode seed)
	{
		IMovementProvider startNode = null;
		IMovementProvider endNode = null;

		if (seed instanceof IMovementProvider seedMovement)
		{
			endNode = seedMovement;
		}

		IIteratorWithOrigin<GCodeEventNode> treeBackwards = seed.treeSpanningBackwardsIterator();
		while (treeBackwards.hasNext())
		{
			GCodeEventNode node = treeBackwards.next();
			if (node instanceof IMovementProvider movementProvider)
			{
				if (endNode == null)
				{
					endNode = movementProvider;
				}
				else if (startNode == null)
				{
					startNode = movementProvider;
					break;
				}
			}
		}

		if (startNode != null && endNode != null)
		{
			return Optional.of(new SearchSegment(startNode, endNode));
		}
		return Optional.empty();
	}
}
