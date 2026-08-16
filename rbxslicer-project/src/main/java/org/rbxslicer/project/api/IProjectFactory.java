package org.rbxslicer.project.api;

import java.util.List;

import org.rbxslicer.project.data.ModelTransformData;

/**
 * Creates blank {@link IProject} instances and group nodes.
 */
public interface IProjectFactory {

	IProject create();

	/**
	 * Create a group node wrapping {@code children}, with {@code transform} as the group
	 * container's own placement. Used by {@code RbxprojReader} to rebuild the nested placement
	 * tree bottom-up as it descends {@code placements.json}.
	 */
	IProjectModel createGroup(List<IProjectModel> children, ModelTransformData transform);
}
