package org.rbxslicer.project.api;

import java.nio.file.Path;
import java.util.Optional;

import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.ProjectMetadata;

public interface IProjectReader {

	/**
	 * Load a {@code .rbxproj} archive.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return populated project, or {@code null} if loading failed
	 */
	IProject read(Path rbxprojPath);

	/**
	 * Read only {@code project.json} from a {@code .rbxproj} archive — no model placements are
	 * loaded, so this works without an {@link IProjectFactory}.
	 * Intended for listing/registering known projects without paying for a full load.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return the project metadata, or empty if the archive can't be read or its version is unsupported
	 */
	Optional<ProjectMetadata> readMetadata(Path rbxprojPath);

	/**
	 * Extract this project's cached GCode to a temp file on the base filesystem. A project holds
	 * at most one slice at a time.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return path to the extracted GCode file, or empty if no GCode is cached
	 */
	Optional<Path> readGcode(Path rbxprojPath);

	/**
	 * Read the settings snapshot stored alongside the cached GCode.
	 * Compare against a freshly built snapshot to determine if the cache is stale — see
	 * {@link GcodeSettingsData#isStaleAgainst(GcodeSettingsData)}.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return the settings used when the GCode was generated, or empty if none stored
	 */
	Optional<GcodeSettingsData> readGcodeSettings(Path rbxprojPath);

	/**
	 * Fold the archive's stored placement tree and model manifest into the gcode-staleness digest
	 * — see {@code org.rbxslicer.project.GeometryHasher}. Reflects only what was last written (via
	 * {@code IProjectWriter.write}), not any in-memory {@link IProject} state.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return {@code sha256:<hex>}, or empty if the archive can't be read
	 */
	Optional<String> readGeometryHash(Path rbxprojPath);

	/**
	 * Read the fully-resolved print profile the cached slice was produced with — see
	 * {@code RbxprojFile#GCODE_PROFILE_ENTRY}.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return the resolved profile, or empty if no slice is cached
	 */
	Optional<RbxPrintProfile> readGcodeProfile(Path rbxprojPath);

	/**
	 * Read one stored model file's raw bytes directly out of the archive — the archive-backed
	 * counterpart to {@link IProjectModel#openContent()}'s own resolution, exposed for callers
	 * that only have an entry path (e.g. {@link IProjectModel#getRbxprojEntryPath()}) rather than
	 * a live {@link IProjectModel}.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @param entryPath the archive-relative entry path (e.g. {@code "models/<uuid>-name.stl"})
	 * @return the entry's bytes, or empty if the archive or the entry can't be read
	 */
	Optional<byte[]> readModelContent(Path rbxprojPath, String entryPath);

}
