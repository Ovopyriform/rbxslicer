package org.rbxslicer.mesh.project;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * The one {@link IProjectModel} implementation this module offers — serves as both a leaf model
 * (carries a loaded {@link TriangleMesh}, {@link #getChildren()} empty) and a group (carries
 * children, no mesh of its own), matching the interface's own "empty children = leaf" contract.
 *
 * <p>{@link #getMesh()} is deliberately not on {@link IProjectModel} itself (that interface is
 * geometry-free by design — see its javadoc) — reach it via {@link MeshAccess#meshOf}.
 */
public final class MeshProjectModel implements IProjectModel
{
	private static final ModelTransformData IDENTITY = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0);

	private final Path sourcePath;
	private final TriangleMesh mesh;
	private final List<IProjectModel> children;

	private String rbxprojEntryPath;
	private String rbxprojContentHash;
	private String modelName;
	private int extruder;
	private ModelTransformData transform = IDENTITY;

	/** A freshly imported leaf model — {@code sourcePath}/{@code mesh} are never {@code null}. */
	public MeshProjectModel(Path sourcePath, TriangleMesh mesh, String modelName)
	{
		this.sourcePath = sourcePath;
		this.mesh = mesh;
		this.children = List.of();
		this.modelName = modelName;
	}

	/** A group node — {@link #getSourcePath()}/{@link #getMesh()} are always {@code null}. */
	static MeshProjectModel group(List<IProjectModel> children, ModelTransformData transform)
	{
		return new MeshProjectModel(children, transform);
	}

	private MeshProjectModel(List<IProjectModel> children, ModelTransformData transform)
	{
		this.sourcePath = null;
		this.mesh = null;
		this.children = new ArrayList<>(children);
		this.modelName = "Group";
		this.transform = transform != null ? transform : IDENTITY;
	}

	/** This leaf's loaded geometry, or {@code null} for a group. Prefer {@link MeshAccess#meshOf}. */
	public TriangleMesh getMesh()
	{
		return mesh;
	}

	@Override
	public Path getSourcePath()
	{
		return sourcePath;
	}

	@Override
	public String getRbxprojEntryPath()
	{
		return rbxprojEntryPath;
	}

	@Override
	public void setRbxprojEntryPath(String entryPath)
	{
		this.rbxprojEntryPath = entryPath;
	}

	@Override
	public String getRbxprojContentHash()
	{
		return rbxprojContentHash;
	}

	@Override
	public void setRbxprojContentHash(String hash)
	{
		this.rbxprojContentHash = hash;
	}

	@Override
	public String getModelName()
	{
		return modelName;
	}

	@Override
	public void setModelName(String name)
	{
		this.modelName = name;
	}

	@Override
	public int getExtruder()
	{
		return extruder;
	}

	@Override
	public void setExtruder(int extruder)
	{
		this.extruder = extruder;
	}

	@Override
	public List<IProjectModel> getChildren()
	{
		return children;
	}

	@Override
	public Set<IProjectModel> getLeafModels()
	{
		if (children.isEmpty())
			return Set.of(this);

		Set<IProjectModel> leaves = new LinkedHashSet<>();
		for (IProjectModel child : children)
			leaves.addAll(child.getLeafModels());
		return leaves;
	}

	@Override
	public ModelTransformData getTransform()
	{
		return transform;
	}

	@Override
	public void applyTransform(ModelTransformData transform)
	{
		this.transform = transform != null ? transform : IDENTITY;
	}

	@Override
	public String toString()
	{
		return "MeshProjectModel{"
				+ "modelName='" + modelName + '\''
				+ ", leaf=" + children.isEmpty()
				+ ", extruder=" + extruder
				+ '}';
	}
}
