package org.rbxslicer.project.api;

import java.nio.file.Path;
import java.util.List;

import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * Creates blank {@link IProject} instances and model/group nodes.
 */
public interface IProjectFactory {

	IProject create();

	/**
	 * Create a leaf model node. Used by {@code RbxprojReader} to rebuild a placement's model node
	 * without any knowledge of the file format the model was authored in — this factory owns the
	 * concrete {@link IProjectModel}, so it decides how {@link IProjectModel#openContent()} will
	 * later reach the bytes.
	 *
	 * @param sourcePath original source path this model was imported from, or {@code null} when
	 *                   rebuilding a node loaded from a {@code .rbxproj} archive (content is then
	 *                   reached via the model's {@code rbxprojEntryPath} once set)
	 * @param modelName  initial display name
	 */
	IProjectModel createModel(Path sourcePath, String modelName);

	/**
	 * Create a group node wrapping {@code children}, with {@code transform} as the group
	 * container's own placement. Used by {@code RbxprojReader} to rebuild the nested placement
	 * tree bottom-up as it descends {@code placements.json}. The group is a {@link GroupOrigin#SPLIT} one.
	 */
	default IProjectModel createGroup(List<IProjectModel> children, ModelTransformData transform) {
		return createGroup(children, transform, GroupOrigin.SPLIT);
	}

	/** As {@link #createGroup(List, ModelTransformData)}, recording how the group came to be. */
	IProjectModel createGroup(List<IProjectModel> children, ModelTransformData transform, GroupOrigin origin);
}
