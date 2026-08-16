package org.rbxslicer.project.api;

import java.nio.file.Path;
import java.util.Optional;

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
	 * loaded, so this works without an {@link IProjectFactory} or any {@link IModelLoader}.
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

}
