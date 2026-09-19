package org.rbxslicer.project.api;

import java.io.IOException;
import java.nio.file.Path;

import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.ProfileValidator;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.RbxprojFile;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.ModelFileEntry;

/**
 * Saves an {@link IProject} to a {@code .rbxproj} ZIP archive — the write-side counterpart to
 * {@link IProjectReader}. {@code org.rbxslicer.project.RbxprojWriter} is this module's own
 * implementation.
 */
public interface IProjectWriter {

	/**
	 * Write {@code project} to a {@code .rbxproj} archive at {@code targetPath}.
	 * Creates the archive if absent. Model files already present (matched by SHA-256) are
	 * reused; only new models are added. Metadata, placements, and profiles are always overwritten.
	 *
	 * @param project    the project to save
	 * @param targetPath path on the base filesystem (should end with {@link RbxprojFile#EXTENSION})
	 * @return {@code project}'s geometry hash, computed from exactly what was just written — see
	 *         {@code RbxprojWriter#write}'s own javadoc for why a caller gets this for free
	 * @throws IOException if writing fails, or (when this writer validates against a
	 *                      {@link PrintProfileLibraryManager}) if a project profile fails
	 *                      {@link ProfileValidator}
	 */
	String write(IProject project, Path targetPath) throws IOException;

	/**
	 * Add a model to an existing {@code .rbxproj} archive, reusing an already-stored copy if
	 * identical content (by SHA-256, or by {@link IProjectModel#getRbxprojContentHash()} when the
	 * model was itself loaded from a {@code .rbxproj}) is already present. On success, records the
	 * stored entry path (and content hash, if newly computed) back onto {@code model} via
	 * {@link IProjectModel#setRbxprojEntryPath} / {@link IProjectModel#setRbxprojContentHash}.
	 * Does not touch {@code placements.json} — the caller is responsible for adding a placement
	 * that references {@link IProjectModel#getRbxprojEntryPath()} on the next {@link #write}.
	 *
	 * @param rbxprojPath path on the base filesystem to the existing {@code .rbxproj} file
	 * @param model       the model to add — must have an accessible {@link IProjectModel#getSourcePath()}
	 *                    unless it already carries a {@link IProjectModel#getRbxprojContentHash()}
	 *                    matching an entry already in the archive
	 * @return the manifest entry for the stored file — newly created, or the existing match
	 */
	ModelFileEntry addModel(Path rbxprojPath, IProjectModel model) throws IOException;

	/**
	 * Remove a model from an existing {@code .rbxproj} archive, but only if no placement in the
	 * archive's current {@code placements.json} still references its stored file — stored files
	 * are shared across placements when content is deduplicated, so removing one placement's
	 * model does not necessarily mean the underlying file is unused. Does not touch
	 * {@code placements.json} itself; the caller removes the placement and calls {@link #write}
	 * before pruning the now-orphaned file with this method. On success, clears
	 * {@code model}'s {@link IProjectModel#getRbxprojEntryPath()}.
	 *
	 * @param rbxprojPath path on the base filesystem to the existing {@code .rbxproj} file
	 * @param model       the model to remove — must carry a {@link IProjectModel#getRbxprojEntryPath()}
	 *                    set by a prior {@link #addModel} or by {@code RbxprojReader}
	 * @return {@code true} if the file was removed, {@code false} if it's still referenced by a
	 *         placement and was left in place
	 */
	boolean removeModel(Path rbxprojPath, IProjectModel model) throws IOException;

	/**
	 * Replace this project's cached slice — GCode, the settings that produced it, and the fully
	 * resolved profile used — inside an existing {@code .rbxproj} archive. A project holds at most
	 * one slice at a time; any prior GCode/settings/profile are overwritten.
	 *
	 * @param rbxprojPath      path on the base filesystem to the existing {@code .rbxproj} file
	 * @param gcodeFile        path on the base filesystem to the generated {@code .gcode} file
	 * @param gcodeSettings    every input that produced this slice — see {@link GcodeSettingsData}
	 * @param resolvedProfile  the fully resolved (base + delta) profile actually used to slice
	 */
	void updateGcode(Path rbxprojPath, Path gcodeFile, GcodeSettingsData gcodeSettings,
			RbxPrintProfile resolvedProfile) throws IOException;

}
