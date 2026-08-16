package org.rbxslicer.mesh.project;

import java.util.Optional;

import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.project.api.IProjectModel;

/**
 * Narrows an {@link IProjectModel} back to its loaded {@link TriangleMesh}, for callers (e.g.
 * {@code rbxslicer-workflow}) that only hold the interface. {@link IProjectModel} is deliberately
 * geometry-free, so this is the sanctioned way to reach the geometry rather than an
 * {@code instanceof MeshProjectModel} check scattered at call sites.
 */
public final class MeshAccess
{
	private MeshAccess()
	{
	}

	/**
	 * @param model any project model, from any {@link org.rbxslicer.project.api.IProjectFactory}
	 * @return the model's mesh, or empty if {@code model} isn't a {@link MeshProjectModel} leaf
	 *         (a group, or a model produced by some other module's loader)
	 */
	public static Optional<TriangleMesh> meshOf(IProjectModel model)
	{
		if (model instanceof MeshProjectModel meshModel)
			return Optional.ofNullable(meshModel.getMesh());
		return Optional.empty();
	}
}
