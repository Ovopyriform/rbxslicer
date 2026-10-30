package org.rbxslicer.browser;

import java.util.ArrayDeque;
import java.util.Deque;

import org.rbxslicer.project.api.IProject;

/**
 * One project's undo and redo stacks of {@link ModelTreeSnapshot}s. {@link #record} takes the tree
 * as it was <i>before</i> an edit; {@link #undo}/{@link #redo} swap the current tree for the
 * snapshot on top of one stack and push the current tree onto the other. A new edit clears redo.
 * Capped at {@link #LIMIT} undo steps, dropping the oldest.
 *
 * <p>Not thread-safe: only touch it on the owning project's session thread.
 */
final class UndoHistory
{
	/** The most undo steps kept per project. */
	static final int LIMIT = 100;

	private final Deque<ModelTreeSnapshot> undoStack = new ArrayDeque<>();
	private final Deque<ModelTreeSnapshot> redoStack = new ArrayDeque<>();

	/** Notes {@code before} (the tree as it was ahead of an edit) as one undo step and forgets redo. */
	void record(ModelTreeSnapshot before)
	{
		undoStack.push(before);
		if (undoStack.size() > LIMIT)
			undoStack.removeLast();
		redoStack.clear();
	}

	boolean canUndo()
	{
		return !undoStack.isEmpty();
	}

	boolean canRedo()
	{
		return !redoStack.isEmpty();
	}

	/** @return whether a step was undone ({@code false} when there was nothing to undo) */
	boolean undo(IProject project)
	{
		return swap(project, undoStack, redoStack);
	}

	/** @return whether a step was redone ({@code false} when there was nothing to redo) */
	boolean redo(IProject project)
	{
		return swap(project, redoStack, undoStack);
	}

	private static boolean swap(IProject project, Deque<ModelTreeSnapshot> from, Deque<ModelTreeSnapshot> to)
	{
		if (from.isEmpty())
			return false;
		to.push(ModelTreeSnapshot.capture(project));
		from.pop().restore(project);
		return true;
	}
}
