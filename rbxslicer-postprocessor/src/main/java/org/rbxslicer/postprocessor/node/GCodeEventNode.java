package org.rbxslicer.postprocessor.node;

import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;

import org.rbxslicer.postprocessor.node.iterator.IIteratorWithOrigin;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithStartPoint;
import org.rbxslicer.postprocessor.node.provider.Comment;
import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * The tree node every post-processing phase operates on. A GCode file is parsed into a tree of
 * these (layer &gt; object &gt; section &gt; line, roughly), walked forwards and backwards by the
 * eight iterators below.
 *
 * <p>Ported from the legacy {@code nodes.GCodeEventNode}. Tree linkage is a parent pointer plus
 * an ordered {@link LinkedList} of children — <b>there are no sibling pointers</b>; siblings are
 * derived on demand via {@code children.indexOf(this)}. This means sibling/index lookups use
 * reference (identity) equality on purpose.
 *
 * <p><b>Do not add {@code equals()}/{@code hashCode()} to this class or any subclass.</b> Every
 * sibling lookup in this class, and every close/open/tool-assignment pass built on top of it,
 * depends on {@code indexOf}/{@code remove} using reference equality. Adding value-based equality
 * would silently break all of them.
 */
public abstract class GCodeEventNode
{
	private final Comment comment = new Comment();
	private Optional<Integer> gCodeLineNumber = Optional.empty();
	private Optional<GCodeEventNode> parent = Optional.empty();
	protected final LinkedList<GCodeEventNode> children = new LinkedList<>();
	private Optional<Double> finishTimeFromStartOfPrint_secs = Optional.empty();

	public boolean isLeaf()
	{
		return children.isEmpty();
	}

	public boolean hasParent()
	{
		return parent.isPresent();
	}

	/**
	 * @return an iterator over this node's own children in reverse (last-to-first) order,
	 * descending one level into each non-leaf child, followed by this node itself last.
	 */
	public IIteratorWithOrigin<GCodeEventNode> childrenAndMeBackwardsIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			private GCodeEventNode originNode;
			private int currentIndex = children.size() - 1;
			private Iterator<GCodeEventNode> childIterator = null;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= -1;
			}

			@Override
			public GCodeEventNode next()
			{
				if (currentIndex >= 0)
				{
					if (childIterator != null && childIterator.hasNext())
					{
						return childIterator.next();
					}
					else if (childIterator != null)
					{
						childIterator = null;
						GCodeEventNode child = children.get(currentIndex);
						currentIndex--;
						return child;
					}
					else
					{
						GCodeEventNode child = children.get(currentIndex);
						if (child.isLeaf())
						{
							currentIndex--;
							return child;
						}
						else
						{
							childIterator = child.children.descendingIterator();
							return childIterator.next();
						}
					}
				}
				else
				{
					currentIndex--;
					return originNode;
				}
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	/** @return this node followed by its earlier siblings, in reverse order. Requires a parent. */
	public IIteratorWithOrigin<GCodeEventNode> meAndSiblingsBackwardsIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			@SuppressWarnings("unused")
			private GCodeEventNode originNode;
			private int currentIndex;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
				currentIndex = parent.get().children.indexOf(originNode);
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= 0;
			}

			@Override
			public GCodeEventNode next()
			{
				return parent.get().children.get(currentIndex--);
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	/** @return this node's earlier siblings only (excluding this node), in reverse order. */
	public IIteratorWithOrigin<GCodeEventNode> siblingsBackwardsIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			@SuppressWarnings("unused")
			private GCodeEventNode originNode;
			private int currentIndex;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
				currentIndex = parent.get().children.indexOf(originNode) - 1;
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= 0;
			}

			@Override
			public GCodeEventNode next()
			{
				return parent.get().children.get(currentIndex--);
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	/** @return this node's later siblings only (excluding this node), in forward order. */
	public IIteratorWithOrigin<GCodeEventNode> siblingsIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			@SuppressWarnings("unused")
			private GCodeEventNode originNode;
			private int currentIndex;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
				currentIndex = parent.get().children.indexOf(originNode) + 1;
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= 0 && currentIndex < parent.get().children.size();
			}

			@Override
			public GCodeEventNode next()
			{
				return parent.get().children.get(currentIndex++);
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	/** @return this node followed by its later siblings, in forward order. */
	public IIteratorWithOrigin<GCodeEventNode> meAndSiblingsIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			@SuppressWarnings("unused")
			private GCodeEventNode originNode;
			private int currentIndex;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
				currentIndex = parent.get().children.indexOf(originNode);
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= 0 && currentIndex < parent.get().children.size();
			}

			@Override
			public GCodeEventNode next()
			{
				return parent.get().children.get(currentIndex++);
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	/**
	 * Forward pre-order depth-first walk over this node's descendants (excluding this node
	 * itself). Passing {@code null} or an empty {@code startNodeHierarchy} starts from the
	 * beginning; passing a path of nodes resumes mid-tree, as if the walk had already reached
	 * that path.
	 *
	 * <p><b>Q-i:</b> a non-empty {@code startNodeHierarchy} is destructively consumed (elements
	 * removed as they're matched) — kept deliberately, callers pass a fresh list per call.
	 *
	 * @param startNodeHierarchy path of nodes to resume from (outermost first), or {@code null}.
	 */
	public IIteratorWithStartPoint<GCodeEventNode> treeSpanningIterator(List<GCodeEventNode> startNodeHierarchy)
	{
		IIteratorWithStartPoint<GCodeEventNode> it = new IIteratorWithStartPoint<GCodeEventNode>()
		{
			private boolean needToConsumeInitialValue;
			private int childIndex;
			private Iterator<GCodeEventNode> childIterator;

			@Override
			public boolean hasNext()
			{
				return (childIndex < children.size() && !needToConsumeInitialValue)
						|| (childIndex < children.size() - 1 && needToConsumeInitialValue)
						|| (childIterator != null && childIterator.hasNext());
			}

			@Override
			public GCodeEventNode next()
			{
				GCodeEventNode childToReturn;

				if (childIterator != null && childIterator.hasNext())
				{
					childToReturn = childIterator.next();
				}
				else
				{
					childIterator = null;

					if (needToConsumeInitialValue)
					{
						needToConsumeInitialValue = false;
						childIndex++;
					}

					GCodeEventNode child = children.get(childIndex++);
					if (!child.isLeaf())
					{
						childIterator = child.treeSpanningIterator(startNodeHierarchy);
					}
					childToReturn = child;
				}

				return childToReturn;
			}

			@Override
			public void initialiseWithList(List<GCodeEventNode> startNodeHierarchy)
			{
				if (startNodeHierarchy != null && !startNodeHierarchy.isEmpty())
				{
					childIndex = children.indexOf(startNodeHierarchy.get(0));
					startNodeHierarchy.remove(0);

					needToConsumeInitialValue = true;

					childIterator = children.get(childIndex).treeSpanningIterator(startNodeHierarchy);
				}
				else
				{
					childIndex = 0;
					childIterator = null;
					needToConsumeInitialValue = false;
				}
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.initialiseWithList(startNodeHierarchy);
		return it;
	}

	/**
	 * Reverse pre-order walk: preceding siblings (descending into each non-leaf one), then the
	 * parent itself, then continuing upward from the parent. Excludes this node (the origin).
	 * Terminates at the root.
	 */
	public IIteratorWithOrigin<GCodeEventNode> treeSpanningBackwardsIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			private GCodeEventNode originNode;
			private int currentIndex;
			private IIteratorWithOrigin<GCodeEventNode> parentIterator = null;
			private Iterator<GCodeEventNode> childIterator = null;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
				if (parent.isPresent())
				{
					currentIndex = parent.get().children.indexOf(originNode) - 1;
				}
				else
				{
					currentIndex = -1;
				}
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= 0
						|| ((parentIterator != null && parentIterator.hasNext())
								|| (childIterator != null && childIterator.hasNext())
								|| (originNode != null && originNode.hasParent()));
			}

			@Override
			public GCodeEventNode next()
			{
				if (childIterator != null && childIterator.hasNext())
				{
					return childIterator.next();
				}
				else
				{
					childIterator = null;
				}

				if (parentIterator != null && parentIterator.hasNext())
				{
					return parentIterator.next();
				}
				else
				{
					parentIterator = null;
				}

				if (currentIndex >= 0)
				{
					GCodeEventNode child = parent.get().children.get(currentIndex--);
					if (child.isLeaf())
					{
						return child;
					}
					else
					{
						childIterator = child.childrenAndMeBackwardsIterator();
						return childIterator.next();
					}
				}
				else
				{
					// Look upwards from the origin node.
					GCodeEventNode parentNode = originNode.parent.get();
					parentIterator = parentNode.treeSpanningBackwardsIterator();
					parentIterator.setOriginNode(parentNode);
					originNode = null;
					return parentNode;
				}
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	/** Same walk as {@link #treeSpanningBackwardsIterator()}, but emits this node first. */
	public IIteratorWithOrigin<GCodeEventNode> treeSpanningBackwardsAndMeIterator()
	{
		IIteratorWithOrigin<GCodeEventNode> it = new IIteratorWithOrigin<GCodeEventNode>()
		{
			private GCodeEventNode originNode;
			private int currentIndex;
			private IIteratorWithOrigin<GCodeEventNode> parentIterator = null;
			private Iterator<GCodeEventNode> childIterator = null;
			private boolean originNodeConsumed = false;

			@Override
			public void setOriginNode(GCodeEventNode originNode)
			{
				this.originNode = originNode;
				if (parent.isPresent())
				{
					currentIndex = parent.get().children.indexOf(originNode) - 1;
				}
				else
				{
					currentIndex = -1;
				}
			}

			@Override
			public boolean hasNext()
			{
				return currentIndex >= 0
						|| ((parentIterator != null && parentIterator.hasNext())
								|| (childIterator != null && childIterator.hasNext())
								|| (originNode != null && originNode.hasParent()));
			}

			@Override
			public GCodeEventNode next()
			{
				if (!originNodeConsumed)
				{
					originNodeConsumed = true;
					return originNode;
				}

				if (childIterator != null && childIterator.hasNext())
				{
					return childIterator.next();
				}
				else
				{
					childIterator = null;
				}

				if (parentIterator != null && parentIterator.hasNext())
				{
					return parentIterator.next();
				}
				else
				{
					parentIterator = null;
				}

				if (currentIndex >= 0)
				{
					GCodeEventNode child = parent.get().children.get(currentIndex--);
					if (child.isLeaf())
					{
						return child;
					}
					else
					{
						childIterator = child.childrenAndMeBackwardsIterator();
						return childIterator.next();
					}
				}
				else
				{
					// Look upwards from the origin node.
					GCodeEventNode parentNode = originNode.parent.get();
					parentIterator = parentNode.treeSpanningBackwardsIterator();
					parentIterator.setOriginNode(parentNode);
					originNode = null;
					return parentNode;
				}
			}

			@Override
			public void remove()
			{
				throw new UnsupportedOperationException();
			}
		};

		it.setOriginNode(this);
		return it;
	}

	public Iterator<GCodeEventNode> childIterator()
	{
		return children.listIterator();
	}

	public Iterator<GCodeEventNode> childBackwardsIterator()
	{
		return children.descendingIterator();
	}

	public LinkedList<GCodeEventNode> getChildren()
	{
		return children;
	}

	/** No-ops silently if this node has no parent. */
	public void addSiblingBefore(GCodeEventNode newNode)
	{
		if (parent.isPresent())
		{
			GCodeEventNode parentNode = parent.get();
			int myIndex = parentNode.children.indexOf(this);
			parentNode.children.add(myIndex, newNode);
			newNode.parent = Optional.of(parentNode);
		}
	}

	/** No-ops silently if this node has no parent. */
	public void addSiblingAfter(GCodeEventNode newNode)
	{
		if (parent.isPresent())
		{
			GCodeEventNode parentNode = parent.get();
			int myIndex = parentNode.children.indexOf(this);
			parentNode.children.add(myIndex + 1, newNode);
			newNode.parent = Optional.of(parentNode);
		}
	}

	/** Clears this node's parent link; leaves any grandchildren attached to this node. */
	public void removeFromParent()
	{
		if (parent.isPresent())
		{
			parent.get().children.remove(this);
			parent = Optional.empty();
		}
	}

	public Optional<GCodeEventNode> getParent()
	{
		return parent;
	}

	/** @return the preceding sibling, or empty if this is the first child (never wraps to a cousin). */
	public Optional<GCodeEventNode> getSiblingBefore()
	{
		Optional<GCodeEventNode> returnValue = Optional.empty();

		if (parent.isPresent())
		{
			GCodeEventNode parentNode = parent.get();
			int myIndex = parentNode.children.indexOf(this);
			if (myIndex > 0)
			{
				return Optional.of(parentNode.children.get(myIndex - 1));
			}
		}

		return returnValue;
	}

	/** @return the following sibling, or empty if this is the last child. */
	public Optional<GCodeEventNode> getSiblingAfter()
	{
		Optional<GCodeEventNode> returnValue = Optional.empty();

		if (parent.isPresent())
		{
			GCodeEventNode parentNode = parent.get();
			int myIndex = parentNode.children.indexOf(this);
			if (myIndex < parentNode.children.size() - 1)
			{
				return Optional.of(parentNode.children.get(myIndex + 1));
			}
		}

		return returnValue;
	}

	/**
	 * @return the last leaf reachable by always taking the last child — i.e. the last sibling at
	 * the deepest-last branch, not necessarily the structurally deepest descendant.
	 */
	public GCodeEventNode getAbsolutelyTheLastEvent()
	{
		if (!isLeaf())
		{
			return children.getLast().getAbsolutelyTheLastEvent();
		}
		else
		{
			return this;
		}
	}

	/**
	 * Does not detach {@code newNode} from any prior parent — callers must
	 * {@link #removeFromParent()} it first if it already has one.
	 */
	public void addChildAtEnd(GCodeEventNode newNode)
	{
		children.addLast(newNode);
		newNode.parent = Optional.of(this);
	}

	/** Same caveat as {@link #addChildAtEnd(GCodeEventNode)} regarding a prior parent. */
	public void addChildAtStart(GCodeEventNode newNode)
	{
		children.addFirst(newNode);
		newNode.parent = Optional.of(this);
	}

	/** @return the rendered comment form: {@code ""} if empty, else {@code ";" + text}. */
	public String getCommentText()
	{
		return comment.renderComments();
	}

	public String getRawCommentText()
	{
		return comment.getComment();
	}

	public void setCommentText(String commentText)
	{
		comment.setComment(commentText);
	}

	public void appendCommentText(String commentText)
	{
		comment.setComment(comment.getComment() + " " + commentText);
	}

	public Optional<Integer> getGCodeLineNumber()
	{
		return gCodeLineNumber;
	}

	public void setGCodeLineNumber(int gCodeLineNumber)
	{
		this.gCodeLineNumber = Optional.of(gCodeLineNumber);
	}

	public Optional<Double> getFinishTimeFromStartOfPrint_secs()
	{
		return finishTimeFromStartOfPrint_secs;
	}

	public void setFinishTimeFromStartOfPrint_secs(double value)
	{
		finishTimeFromStartOfPrint_secs = Optional.of(value);
	}

	/** Debug utility: prints this node and its descendants to stdout. Not used by any pipeline phase. */
	public void dumpTree()
	{
		dumpTreeImpl(0, "");
	}

	private void dumpTreeImpl(int level, String indent)
	{
		Iterator<GCodeEventNode> cIterator = childIterator();
		String s = indent + this.getClass().getSimpleName();
		if (this instanceof IRenderable renderable)
		{
			s += ": \"" + renderable.renderForOutput().trim() + "\"";
		}
		System.out.println(s);

		int nextLevel = level + 1;
		String nextIndent = indent + "  ";
		while (cIterator.hasNext())
		{
			GCodeEventNode node = cIterator.next();
			node.dumpTreeImpl(nextLevel, nextIndent);
		}
	}
}
