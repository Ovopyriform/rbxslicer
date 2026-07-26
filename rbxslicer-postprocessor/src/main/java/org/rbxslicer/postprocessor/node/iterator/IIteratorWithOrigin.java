package org.rbxslicer.postprocessor.node.iterator;

import java.util.Iterator;

import org.rbxslicer.postprocessor.node.GCodeEventNode;

/**
 * An {@link Iterator} over {@link GCodeEventNode}s that is anchored to an origin node — the node
 * the iterator was created from. Several {@link GCodeEventNode} iterators (sibling and
 * tree-spanning walks) need to know their origin to compute where to start or how to resume
 * looking upward past it, so the origin is set explicitly via {@link #setOriginNode} rather than
 * inferred from construction order.
 *
 * <p>Ported from the legacy {@code nodeFunctions.IteratorWithOrigin} abstract class. That class
 * had no concrete methods of its own — only the abstract {@code setOriginNode} on top of
 * {@link Iterator} — so it is ported as a genuine interface rather than an abstract class.
 */
public interface IIteratorWithOrigin<T> extends Iterator<T>
{
	/**
	 * @param originNode the node this iterator was created from.
	 */
	void setOriginNode(GCodeEventNode originNode);
}
