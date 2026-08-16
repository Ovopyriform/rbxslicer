package org.rbxslicer.mesh.project;

import java.util.List;

import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * The one {@link IProjectFactory} implementation this module offers, producing
 * {@link MeshProject}/{@link MeshProjectModel} instances. {@code RbxprojReader} calls
 * {@link #createGroup} bottom-up as it rebuilds a nested placement tree.
 */
public final class MeshProjectFactory implements IProjectFactory
{
	@Override
	public IProject create()
	{
		return new MeshProject();
	}

	@Override
	public IProjectModel createGroup(List<IProjectModel> children, ModelTransformData transform)
	{
		return MeshProjectModel.group(children, transform);
	}
}
