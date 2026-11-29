package org.rbxslicer.project;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.ModelOriginal;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * The one {@link IProjectModel} implementation this module offers — serves as both a leaf model
 * ({@link #getChildren()} empty) and a group (carries children, no content of its own), matching
 * the interface's own "empty children = leaf" contract. Constructed by
 * {@link RbxProjectFactory#createModel} / {@link RbxProjectFactory#createGroup}.
 *
 * <p>Deliberately geometry-free — see {@link IProjectModel}'s javadoc. A consumer that needs a
 * leaf's actual file bytes (e.g. a mesh parser) calls {@link #openContent()}.
 */
public final class RbxProjectModel implements IProjectModel
{
	private static final ModelTransformData IDENTITY = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0);

	private final Path sourcePath;
	private final List<IProjectModel> children;
	private final GroupOrigin groupOrigin;

	private RbxProject owner;
	private String rbxprojEntryPath;
	private String rbxprojContentHash;
	private ModelOriginal original;
	private String modelName;
	private int extruder;
	private boolean locked;
	private ModelTransformData transform = IDENTITY;

	/**
	 * A leaf model — {@code sourcePath} may be {@code null} when this node is being rebuilt from a
	 * {@code .rbxproj} archive ({@link #setRbxprojEntryPath} follows immediately), but is never
	 * {@code null} for a freshly imported model.
	 */
	public RbxProjectModel(Path sourcePath, String modelName)
	{
		this.sourcePath = sourcePath;
		this.children = List.of();
		this.groupOrigin = null;
		this.modelName = modelName;
	}

	/** A group node — {@link #getSourcePath()} is always {@code null}, {@link #openContent()} always fails. */
	static RbxProjectModel group(List<IProjectModel> children, ModelTransformData transform, GroupOrigin origin)
	{
		return new RbxProjectModel(children, transform, origin);
	}

	private RbxProjectModel(List<IProjectModel> children, ModelTransformData transform, GroupOrigin origin)
	{
		this.sourcePath = null;
		this.children = new ArrayList<>(children);
		this.modelName = "Group";
		this.transform = transform != null ? transform : IDENTITY;
		this.groupOrigin = origin != null ? origin : GroupOrigin.SPLIT;
	}

	/** Set by {@link RbxProject#addModel} when this node (or an ancestor group) is attached. */
	void setOwner(RbxProject owner)
	{
		this.owner = owner;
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
	public GroupOrigin getGroupOrigin()
	{
		return groupOrigin;
	}

	@Override
	public boolean isLocked()
	{
		return locked;
	}

	@Override
	public void setLocked(boolean locked)
	{
		if (groupOrigin != GroupOrigin.USER)
			throw new IllegalStateException("only a group made by the user can be locked");
		this.locked = locked;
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

	/**
	 * Opens this leaf's raw file content — from {@link #getSourcePath()} if it still exists on the
	 * base filesystem, otherwise from the owning {@code .rbxproj} archive at
	 * {@link #getRbxprojEntryPath()} via {@link RbxprojReader#readModelContent} — the sole zipfs
	 * read path, {@code RbxProjectModel} never opens the archive itself. The returned stream is
	 * independent of the archive's own (short-lived) ZIP filesystem — content is read eagerly and
	 * buffered in memory.
	 *
	 * @throws IOException if this is a group, or neither route can reach content
	 */
	@Override
	public InputStream openContent() throws IOException
	{
		return open(sourcePath, rbxprojEntryPath, "content");
	}

	@Override
	public ModelOriginal getOriginal()
	{
		return original;
	}

	@Override
	public void setOriginal(ModelOriginal original)
	{
		this.original = original;
	}

	@Override
	public InputStream openOriginal() throws IOException
	{
		if (original == null)
			throw new IOException("Model '" + modelName + "' has no original file");
		return open(original.sourcePath(), original.entryPath(), "original file");
	}

	private InputStream open(Path source, String entryPath, String what) throws IOException
	{
		if (source != null && Files.exists(source))
			return Files.newInputStream(source);

		Path projectPath = owner != null ? owner.getProjectPath() : null;
		if (projectPath != null && entryPath != null)
		{
			byte[] bytes = new RbxprojReader().readModelContent(projectPath, entryPath)
					.orElseThrow(() -> new IOException(
							"Model '" + modelName + "' entry '" + entryPath + "' not found in " + projectPath));
			return new ByteArrayInputStream(bytes);
		}

		throw new IOException("Model '" + modelName + "' has no readable " + what);
	}

	@Override
	public String toString()
	{
		return "RbxProjectModel{"
				+ "modelName='" + modelName + '\''
				+ ", leaf=" + children.isEmpty()
				+ ", extruder=" + extruder
				+ '}';
	}
}
