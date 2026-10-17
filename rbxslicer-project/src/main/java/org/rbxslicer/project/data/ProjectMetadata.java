package org.rbxslicer.project.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.rbxslicer.material.MaterialType;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Project identity and settings. Written to {@code project.json}.
 *
 * <p>{@code version} is the archive's own version — {@code placements.json} and
 * {@code models/manifest.json} are written atomically alongside this file by
 * {@link org.rbxslicer.project.RbxprojWriter#write} and share this version rather than each
 * carrying its own; see {@code RBXPROJ_FORMAT.md}.
 *
 * <p>Print settings live in {@code profiles/} (see {@code org.rbxslicer.printprofile.RbxPrintProfile})
 * rather than as scalar fields on this class — {@code selectedProfile} is a reference to one,
 * resolved against the project's own profiles and/or the bundled/user print profile library.
 */
public class ProjectMetadata {

	public final int version;
	public final String projectName;
	public final String lastModified;

	/** {@code org.rbxslicer.printer.definition.RbxPrinter} id this project is defined against, e.g. {@code "RBX01"}. */
	public final String printerModelId;

	/** Reference to the print profile currently active in the UI. {@code null} if none selected yet. */
	public final ProfileRef selectedProfile;

	/**
	 * Advisory-only list of material families this project prints well in, e.g. {@code [PLA, PTG]}.
	 * Not an extruder assignment — see {@code gcode/settings.json}'s {@code materials} for what a
	 * project was actually sliced with. Empty (not {@code null}) when the author set none.
	 */
	public final List<MaterialType> recommendedMaterials;

	/**
	 * Sparse Cura-setting overrides the user has applied on top of {@link #selectedProfile},
	 * keyed by Cura setting id (JSON-native typed values). Resolved as a third layer after the
	 * profile — see {@code RBXPROJ_FORMAT.md}. Empty (not {@code null}) when there are none.
	 */
	public final Map<String, Object> settingOverrides;

	@JsonCreator
	public ProjectMetadata(
			@JsonProperty("version") int version,
			@JsonProperty("projectName") String projectName,
			@JsonProperty("lastModified") String lastModified,
			@JsonProperty("printerModelId") String printerModelId,
			@JsonProperty("selectedProfile") ProfileRef selectedProfile,
			@JsonProperty("recommendedMaterials") List<MaterialType> recommendedMaterials,
			@JsonProperty("settingOverrides") Map<String, Object> settingOverrides) {
		this.version = version;
		this.projectName = projectName;
		this.lastModified = lastModified;
		this.printerModelId = printerModelId;
		this.selectedProfile = selectedProfile;
		this.recommendedMaterials = recommendedMaterials != null ? recommendedMaterials : new ArrayList<>();
		this.settingOverrides = settingOverrides != null ? new LinkedHashMap<>(settingOverrides) : new LinkedHashMap<>();
	}
}
