package org.rbxslicer.project.api;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * A model or group that can be placed on the print bed and stored in a {@code .rbxproj} archive.
 * Abstracts over any concrete model container representation.
 */
public interface IProjectModel {

	/** Original source path from which this model was imported. May be {@code null}, and is always {@code null} for a group. */
	Path getSourcePath();

	/** Entry path within the {@code .rbxproj} archive this model was loaded from. {@code null} for freshly imported models or groups. */
	String getRbxprojEntryPath();

	void setRbxprojEntryPath(String entryPath);

	/** SHA-256 hex hash of the model file content as stored in the {@code .rbxproj} archive. {@code null} for freshly imported models or groups. */
	String getRbxprojContentHash();

	void setRbxprojContentHash(String hash);

	String getModelName();

	void setModelName(String name);

	/** Extruder assignment: 0 or 1. Meaningless for a group. */
	int getExtruder();

	void setExtruder(int extruder);

	/**
	 * Direct children of this node. Empty for a leaf model; non-empty (and this node treated as a
	 * group) otherwise. A group's children may themselves be groups.
	 */
	List<IProjectModel> getChildren();

	/**
	 * How this group came to be (see {@link GroupOrigin}); {@code null} for a leaf model.
	 */
	GroupOrigin getGroupOrigin();

	/**
	 * Whether the user locked this group. A locked {@link GroupOrigin#USER} group is packed as one
	 * block by Arrange even when "pack grouped models separately" is on. Always {@code false} for a
	 * leaf model and for a {@link GroupOrigin#SPLIT} group (already rigid).
	 */
	boolean isLocked();

	/** @throws IllegalStateException if this is not a {@link GroupOrigin#USER} group */
	void setLocked(boolean locked);

	/**
	 * Returns all leaf models that actually hold mesh data.
	 * For a plain model this is a singleton set containing {@code this}.
	 * For a group this recurses through children.
	 */
	Set<IProjectModel> getLeafModels();

	/** Current position, rotation, and scale of this model or group container on the bed. */
	ModelTransformData getTransform();

	/** Apply stored transform data back onto this model or group container. */
	void applyTransform(ModelTransformData transform);

	/**
	 * Opens this leaf model's raw file content — from its {@link #getSourcePath()} if still
	 * accessible on the base filesystem, otherwise from the owning {@code .rbxproj} archive at
	 * {@link #getRbxprojEntryPath()}. The sanctioned way for a consumer (e.g. a geometry parser)
	 * to reach a model's bytes without opening the archive itself.
	 *
	 * @return a stream of this leaf's file content; caller must close it
	 * @throws IOException if this is a group (no content), or no content is reachable by either route
	 */
	InputStream openContent() throws IOException;

	/** The file this leaf's content was derived from, or {@code null} when the content is the model's own file. */
	ModelOriginal getOriginal();

	void setOriginal(ModelOriginal original);

	/**
	 * Opens {@link #getOriginal()}'s content, resolved the same way as {@link #openContent()}.
	 *
	 * @return a stream of the original file; caller must close it
	 * @throws IOException if this model has no original, or it is not reachable by either route
	 */
	InputStream openOriginal() throws IOException;
}
