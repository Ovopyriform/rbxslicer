package org.rbxslicer.postprocessor.node;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithOrigin;

/**
 * Ported from the legacy {@code nodes.GCodeEventNodeTest} — 16 live tests (25 {@code @Test}
 * methods in the original, 9 commented out; see {@code GCODE_POSTPROCESSING.md} §5/§18). This is
 * the executable specification for {@link GCodeEventNode}, the one class the whole
 * post-processing pipeline walks. Ported first, before writing {@link GCodeEventNode} itself.
 *
 * <p>All 16 tests build the same fixed 16-node tree:
 * {@code A -> [B1 -> [C1,C2,C3], B2 -> [C4,C5,C6], B3 -> [C7 -> [D1,D2,D3], C8, C9]]}.
 */
class GCodeEventNodeTest
{
	/** A vanilla instance of the abstract {@link GCodeEventNode}. */
	private GCodeEventNode node()
	{
		return new GCodeEventNode()
		{
		};
	}

	/** Builds the fixed 16-node fixture tree and returns its nodes by name, in declaration order. */
	private GCodeEventNode[] tree()
	{
		GCodeEventNode nodeA = node();
		GCodeEventNode nodeB1 = node();
		GCodeEventNode nodeB2 = node();
		GCodeEventNode nodeB3 = node();
		GCodeEventNode nodeC1 = node();
		GCodeEventNode nodeC2 = node();
		GCodeEventNode nodeC3 = node();
		GCodeEventNode nodeC4 = node();
		GCodeEventNode nodeC5 = node();
		GCodeEventNode nodeC6 = node();
		GCodeEventNode nodeC7 = node();
		GCodeEventNode nodeC8 = node();
		GCodeEventNode nodeC9 = node();
		GCodeEventNode nodeD1 = node();
		GCodeEventNode nodeD2 = node();
		GCodeEventNode nodeD3 = node();

		nodeB1.addChildAtEnd(nodeC1);
		nodeB1.addChildAtEnd(nodeC2);
		nodeB1.addChildAtEnd(nodeC3);

		nodeB2.addChildAtEnd(nodeC4);
		nodeB2.addChildAtEnd(nodeC5);
		nodeB2.addChildAtEnd(nodeC6);

		nodeB3.addChildAtEnd(nodeC7);
		nodeB3.addChildAtEnd(nodeC8);
		nodeB3.addChildAtEnd(nodeC9);

		nodeC7.addChildAtEnd(nodeD1);
		nodeC7.addChildAtEnd(nodeD2);
		nodeC7.addChildAtEnd(nodeD3);

		nodeA.addChildAtEnd(nodeB1);
		nodeA.addChildAtEnd(nodeB2);
		nodeA.addChildAtEnd(nodeB3);

		return new GCodeEventNode[] { nodeA, nodeB1, nodeB2, nodeB3, nodeC1, nodeC2, nodeC3,
				nodeC4, nodeC5, nodeC6, nodeC7, nodeC8, nodeC9, nodeD1, nodeD2, nodeD3 };
	}

	// Index constants matching the array returned by tree(), for readability at call sites.
	private static final int A = 0, B1 = 1, B2 = 2, B3 = 3, C1 = 4, C2 = 5, C3 = 6, C4 = 7,
			C5 = 8, C6 = 9, C7 = 10, C8 = 11, C9 = 12, D1 = 13, D2 = 14, D3 = 15;

	@Test
	void testIsLeaf()
	{
		GCodeEventNode instance = node();

		assertThat(instance.isLeaf()).isTrue();

		instance.addChildAtEnd(node());
		assertThat(instance.isLeaf()).isFalse();
	}

	@Test
	void testChildrenAndMeBackwardsIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be C8
		List<GCodeEventNode> result1 = drain(t[C8].childrenAndMeBackwardsIterator());
		assertThat(result1).containsExactly(t[C8]);

		// From C7 should be D3,D2,D1,C7
		List<GCodeEventNode> result2 = drain(t[C7].childrenAndMeBackwardsIterator());
		assertThat(result2).containsExactly(t[D3], t[D2], t[D1], t[C7]);

		// From B3 should be C9,C8,D3,D2,D1,C7,B3
		List<GCodeEventNode> result3 = drain(t[B3].childrenAndMeBackwardsIterator());
		assertThat(result3).containsExactly(t[C9], t[C8], t[D3], t[D2], t[D1], t[C7], t[B3]);
	}

	@Test
	void testMeAndSiblingsBackwardsIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be C8 and C7
		List<GCodeEventNode> result1 = drain(t[C8].meAndSiblingsBackwardsIterator());
		assertThat(result1).containsExactly(t[C8], t[C7]);

		// From D3 should be D3,D2,D1
		List<GCodeEventNode> result2 = drain(t[D3].meAndSiblingsBackwardsIterator());
		assertThat(result2).containsExactly(t[D3], t[D2], t[D1]);
	}

	@Test
	void testSiblingsBackwardsIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be C7
		List<GCodeEventNode> result1 = drain(t[C8].siblingsBackwardsIterator());
		assertThat(result1).containsExactly(t[C7]);

		// From D3 should be D2,D1
		List<GCodeEventNode> result2 = drain(t[D3].siblingsBackwardsIterator());
		assertThat(result2).containsExactly(t[D2], t[D1]);
	}

	@Test
	void testSiblingsIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be C9
		assertThat(drain(t[C8].siblingsIterator())).containsExactly(t[C9]);

		// From D2 should be D3
		assertThat(drain(t[D2].siblingsIterator())).containsExactly(t[D3]);

		// From D3 should be nothing
		assertThat(drain(t[D3].siblingsIterator())).isEmpty();
	}

	@Test
	void testMeAndSiblingsIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be C8, C9
		assertThat(drain(t[C8].meAndSiblingsIterator())).containsExactly(t[C8], t[C9]);

		// From D2 should be D2, D3
		assertThat(drain(t[D2].meAndSiblingsIterator())).containsExactly(t[D2], t[D3]);

		// From D3 should be D3 (last-element edge case)
		assertThat(drain(t[D3].meAndSiblingsIterator())).containsExactly(t[D3]);
	}

	@Test
	void testTreeSpanningIterator()
	{
		GCodeEventNode[] t = tree();

		// From C7 should be D1, D2, D3
		assertThat(drainIterator(t[C7].treeSpanningIterator(null))).containsExactly(t[D1], t[D2], t[D3]);

		// From B3 should be C7, D1, D2, D3, C8, C9
		assertThat(drainIterator(t[B3].treeSpanningIterator(null)))
				.containsExactly(t[C7], t[D1], t[D2], t[D3], t[C8], t[C9]);

		// From A should be all 15 descendants
		assertThat(drainIterator(t[A].treeSpanningIterator(null)))
				.containsExactly(t[B1], t[C1], t[C2], t[C3], t[B2], t[C4], t[C5], t[C6],
						t[B3], t[C7], t[D1], t[D2], t[D3], t[C8], t[C9]);

		// From C9 should be nothing (leaf, last element)
		assertThat(drainIterator(t[C9].treeSpanningIterator(null))).isEmpty();

		// From A, resuming at [B3, C7], should be the remaining D1, D2, D3, C8, C9
		List<GCodeEventNode> startList = new ArrayList<>();
		startList.add(t[B3]);
		startList.add(t[C7]);
		assertThat(drainIterator(t[A].treeSpanningIterator(startList)))
				.containsExactly(t[D1], t[D2], t[D3], t[C8], t[C9]);
	}

	@Test
	void testTreeSpanningBackwardsIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be D3,D2,D1,C7,B3,C6,C5,C4,B2,C3,C2,C1,B1,A (14)
		assertThat(drain(t[C8].treeSpanningBackwardsIterator()))
				.containsExactly(t[D3], t[D2], t[D1], t[C7], t[B3], t[C6], t[C5], t[C4],
						t[B2], t[C3], t[C2], t[C1], t[B1], t[A]);

		// From C7 should be B3,C6,C5,C4,B2,C3,C2,C1,B1,A (10)
		assertThat(drain(t[C7].treeSpanningBackwardsIterator()))
				.containsExactly(t[B3], t[C6], t[C5], t[C4], t[B2], t[C3], t[C2], t[C1], t[B1], t[A]);
	}

	@Test
	void testTreeSpanningBackwardsAndMeIterator()
	{
		GCodeEventNode[] t = tree();

		// From C8 should be C8,D3,D2,D1,C7,B3,C6,C5,C4,B2,C3,C2,C1,B1,A (15)
		assertThat(drain(t[C8].treeSpanningBackwardsAndMeIterator()))
				.containsExactly(t[C8], t[D3], t[D2], t[D1], t[C7], t[B3], t[C6], t[C5], t[C4],
						t[B2], t[C3], t[C2], t[C1], t[B1], t[A]);

		// From C7 should be C7,B3,C6,C5,C4,B2,C3,C2,C1,B1,A (11)
		assertThat(drain(t[C7].treeSpanningBackwardsAndMeIterator()))
				.containsExactly(t[C7], t[B3], t[C6], t[C5], t[C4], t[B2], t[C3], t[C2], t[C1], t[B1], t[A]);
	}

	@Test
	void testAddSiblingBefore()
	{
		GCodeEventNode[] t = tree();
		GCodeEventNode insertedNode = node();

		t[C7].addSiblingBefore(insertedNode);

		assertThat(t[B3].children).containsExactly(insertedNode, t[C7], t[C8], t[C9]);
	}

	@Test
	void testAddSiblingAfter()
	{
		GCodeEventNode[] t = tree();
		GCodeEventNode insertedNode = node();

		t[C7].addSiblingAfter(insertedNode);

		assertThat(t[B3].children).containsExactly(t[C7], insertedNode, t[C8], t[C9]);
	}

	@Test
	void testAddSiblingAfter_lastElement()
	{
		GCodeEventNode[] t = tree();
		GCodeEventNode insertedNode = node();

		assertThat(t[C7].children).hasSize(3);

		t[D3].addSiblingAfter(insertedNode);

		assertThat(t[C7].children).containsExactly(t[D1], t[D2], t[D3], insertedNode);
	}

	@Test
	void testAddChildAtEnd()
	{
		GCodeEventNode[] t = tree();

		assertThat(t[C7].children).hasSize(3);

		GCodeEventNode addedNode = node();
		t[C7].addChildAtEnd(addedNode);

		assertThat(t[C7].children).containsExactly(t[D1], t[D2], t[D3], addedNode);
		for (GCodeEventNode child : t[C7].children)
		{
			assertThat(child.getParent()).contains(t[C7]);
		}

		assertThat(t[C7].getParent()).contains(t[B3]);
	}

	@Test
	void testGetSiblingBefore()
	{
		GCodeEventNode[] t = tree();

		Optional<GCodeEventNode> result1 = t[C8].getSiblingBefore();
		assertThat(result1).contains(t[C7]);

		// First child of its parent: does not wrap to a cousin.
		Optional<GCodeEventNode> result2 = t[C4].getSiblingBefore();
		assertThat(result2).isEmpty();
	}

	@Test
	void testGetSiblingAfter()
	{
		GCodeEventNode[] t = tree();

		Optional<GCodeEventNode> result1 = t[C7].getSiblingAfter();
		assertThat(result1).contains(t[C8]);

		// Last child of its parent.
		Optional<GCodeEventNode> result2 = t[B3].getSiblingAfter();
		assertThat(result2).isEmpty();
	}

	@Test
	void testGetAbsolutelyTheLastEvent()
	{
		GCodeEventNode[] t = tree();

		// The last *sibling* at the deepest-last branch (C9), not the structurally deepest
		// descendant (D3) — this asymmetry is deliberate legacy behaviour.
		GCodeEventNode result = t[A].getAbsolutelyTheLastEvent();
		assertThat(result).isSameAs(t[C9]);
	}

	private static List<GCodeEventNode> drain(IIteratorWithOrigin<GCodeEventNode> it)
	{
		List<GCodeEventNode> result = new ArrayList<>();
		while (it.hasNext())
		{
			result.add(it.next());
		}
		return result;
	}

	private static List<GCodeEventNode> drainIterator(Iterator<GCodeEventNode> it)
	{
		List<GCodeEventNode> result = new ArrayList<>();
		while (it.hasNext())
		{
			result.add(it.next());
		}
		return result;
	}
}
