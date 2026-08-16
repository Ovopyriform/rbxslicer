package org.rbxslicer.project;

import java.io.IOException;

public final class RbxprojFile {

	public static final String EXTENSION = ".rbxproj";
	public static final String EXTENSION_WITHOUT_DOT = "rbxproj";
	public static final String PROJECT_JSON_ENTRY = "project.json";
	public static final String PLACEMENTS_JSON_ENTRY = "placements.json";
	public static final String MODELS_DIR = "models/";
	public static final String MODELS_MANIFEST_ENTRY = "models/manifest.json";

	/** No {@code index.json} here (unlike every bundled classpath library) — zipfs supports directory listing. */
	public static final String PROFILES_DIR = "profiles/";
	public static final String PROFILE_EXTENSION = ".rbxprintprofile";

	public static final String GCODE_DIR = "gcode/";
	public static final String GCODE_ENTRY = GCODE_DIR + "output.gcode";
	public static final String GCODE_SETTINGS_ENTRY = GCODE_DIR + "settings.json";
	public static final String GCODE_PROFILE_ENTRY = GCODE_DIR + "profile.rbxprintprofile";

	/** {@code project.json}'s version — also governs the atomically-written {@code placements.json}/{@code models/manifest.json}. */
	public static final int CURRENT_VERSION = 2;
	public static final int MINIMUM_SUPPORTED_VERSION = 2;

	/** {@code gcode/settings.json}'s own version — written independently of the rest of the archive, by {@code updateGcode}. */
	public static final int GCODE_SETTINGS_VERSION = 1;

	/**
	 * Returns the project-relative archive entry for a project profile.
	 *
	 * @param id the profile's minted id (e.g. {@code "P7F3A9C21D4E8B6"}) — used verbatim as the
	 *           filename, matching {@code PrintProfileLibraryManager.saveUserProfile}'s convention
	 * @throws IllegalArgumentException if {@code id} would escape {@link #PROFILES_DIR} or contain
	 *                                   a path separator — ids are minted safely, so this only fires
	 *                                   on a hand-edited or imported profile
	 */
	public static String profileEntry(String id) {
		if (id == null || !id.matches("[A-Za-z0-9_-]+"))
			throw new IllegalArgumentException("Profile id is not usable as an archive entry: " + id);
		return PROFILES_DIR + id + PROFILE_EXTENSION;
	}

	/**
	 * Reject an archive whose declared version this build cannot read correctly, rather than
	 * parsing it optimistically. An archive with too old a version would otherwise open looking
	 * silently incomplete (unrecognised fields ignored) instead of producing a clear error; there
	 * is no migration path yet, since {@link #MINIMUM_SUPPORTED_VERSION} equals
	 * {@link #CURRENT_VERSION} — no {@code .rbxproj} predates this format revision (see
	 * {@code RBXPROJ_FORMAT.md}).
	 *
	 * @param version the {@code version} field read from {@code project.json}
	 * @throws IOException if {@code version} is newer than this build supports, or older than the
	 *                      minimum this build can read (including a missing/defaulted version field,
	 *                      which Jackson resolves to {@code 0})
	 */
	public static void requireSupportedVersion(int version) throws IOException {
		if (version > CURRENT_VERSION)
			throw new IOException("Project was written by a newer version of rbxslicer (version "
					+ version + ", this build supports up to " + CURRENT_VERSION + ")");
		if (version < MINIMUM_SUPPORTED_VERSION)
			throw new IOException("Unsupported project version " + version
					+ " (minimum supported: " + MINIMUM_SUPPORTED_VERSION + ")");
	}

	private RbxprojFile() {
	}
}
