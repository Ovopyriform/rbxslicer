package org.rbxslicer.project;

import java.nio.file.Path;
import java.util.List;

import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;

import jakarta.inject.Singleton;

/**
 * The one {@link IProjectFactory} implementation this module offers, producing
 * {@link RbxProject}/{@link RbxProjectModel} instances. {@code RbxprojReader} calls
 * {@link #createModel}/{@link #createGroup} as it rebuilds the placement tree.
 */
@Singleton
public final class RbxProjectFactory implements IProjectFactory
{
	@Override
	public IProject create()
	{
		return new RbxProject();
	}

	@Override
	public IProjectModel createModel(Path sourcePath, String modelName)
	{
		return new RbxProjectModel(sourcePath, modelName);
	}

	@Override
	public IProjectModel createGroup(List<IProjectModel> children, ModelTransformData transform, GroupOrigin origin)
	{
		return RbxProjectModel.group(children, transform, origin);
	}
}
