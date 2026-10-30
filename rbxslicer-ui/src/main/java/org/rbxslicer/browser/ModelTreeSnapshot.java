package org.rbxslicer.browser;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * A restorable copy of one project's model tree: which nodes are at the top level and, for every
 * node in the tree, its transform, extruder, name, lock and children. Node <i>identity</i> is
 * kept (the snapshot holds the node objects themselves), so a node brought back by
 * {@link #restore} still carries its archive entry path, content hash and owner and still reads
 * through {@link IProjectModel#openContent()}.
 *
 * <p>Used by {@link UndoHistory}. Not thread-safe: capture and restore on the project's own thread.
 */
final class ModelTreeSnapshot
{
	private record NodeState(ModelTransformData transform, int extruder, String name, boolean locked,
			List<IProjectModel> children)
	{
	}

	private final List<IProjectModel> topLevel;
	private final Map<IProjectModel, NodeState> states = new IdentityHashMap<>();

	private ModelTreeSnapshot(List<IProjectModel> topLevel)
	{
		this.topLevel = topLevel;
	}

	/** Copies the current state of every node under {@code project}'s top level. */
	static ModelTreeSnapshot capture(IProject project)
	{
		ModelTreeSnapshot snapshot = new ModelTreeSnapshot(new ArrayList<>(project.getTopLevelModels()));
		for (IProjectModel node : snapshot.topLevel)
			snapshot.remember(node);
		return snapshot;
	}

	private void remember(IProjectModel node)
	{
		states.put(node, new NodeState(node.getTransform(), node.getExtruder(), node.getModelName(), node.isLocked(),
				new ArrayList<>(node.getChildren())));
		for (IProjectModel child : node.getChildren())
			remember(child);
	}

	/** Puts the tree back as captured: the same top-level nodes in order, each node's fields and children as they were. */
	void restore(IProject project)
	{
		for (Map.Entry<IProjectModel, NodeState> entry : states.entrySet())
		{
			IProjectModel node = entry.getKey();
			NodeState state = entry.getValue();
			node.applyTransform(state.transform());
			node.setExtruder(state.extruder());
			node.setModelName(state.name());
			if (node.getGroupOrigin() == GroupOrigin.USER)
				node.setLocked(state.locked());
			if (!state.children().isEmpty())
			{
				List<IProjectModel> children = node.getChildren();
				children.clear();
				children.addAll(state.children());
			}
		}
		List<IProjectModel> top = project.getTopLevelModels();
		top.clear();
		top.addAll(topLevel);
	}
}
