package org.rbxslicer.postprocessor.node.iterator;

import java.util.Iterator;
import java.util.List;

import org.rbxslicer.postprocessor.node.GCodeEventNode;

/**
 * A pre-order tree-spanning {@link Iterator} over {@link GCodeEventNode}s that can either start
 * from the beginning ({@code null}/empty start-node hierarchy) or resume mid-tree from a given
 * path of nodes.
 *
 * <p>Ported from the legacy {@code nodeFunctions.IteratorWithStartPoint} abstract class, whose
 * constructor called the abstract {@code initialiseWithList} before the anonymous subclass's own
 * field initializers ran — a constructor-calls-overridable-method pattern that looks like a bug
 * (fields set during that call appearing to be immediately overwritten by their defaults) but
 * turns out not to be one: none of the fields it sets have explicit initializer expressions, so
 * nothing runs to reset them afterward (verified with a minimal reproduction; see
 * {@code GCODE_POSTPROCESSING.md} §5). Ported here as a genuine interface — the caller
 * ({@link GCodeEventNode#treeSpanningIterator}) constructs the implementation, then calls
 * {@link #initialiseWithList} explicitly, which is behaviourally identical without the smell.
 *
 * <p><strong>Note:</strong> {@link #initialiseWithList} may destructively consume (remove
 * elements from) the {@code startNodeHierarchy} list passed to it — this is legacy behaviour
 * (quirk Q-i), kept deliberately since callers already pass a fresh list per call.
 */
public interface IIteratorWithStartPoint<T> extends Iterator<T>
{
	/**
	 * @param startNodeHierarchy the path of nodes to resume from, outermost first, or
	 * {@code null}/empty to start from the beginning of this node's children. May be
	 * destructively consumed.
	 */
	void initialiseWithList(List<GCodeEventNode> startNodeHierarchy);
}
