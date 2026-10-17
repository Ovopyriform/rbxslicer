package org.rbxslicer.project.api;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.data.ProfileRef;

/**
 * A 3D print project that can be serialised to a {@code .rbxproj} archive.
 * Abstracts over any concrete scene/project representation.
 */
public interface IProject {

	String getProjectName();

	void setProjectName(String name);

	/** Path on the base filesystem to the {@code .rbxproj} archive this project was loaded from. {@code null} for unsaved/new projects. */
	Path getProjectPath();

	void setProjectPath(Path projectPath);

	/** {@code org.rbxslicer.printer.definition.RbxPrinter} id this project is defined against, e.g. {@code "RBX01"}. */
	String getPrinterModelId();

	void setPrinterModelId(String printerModelId);

	/** Reference to the print profile currently active in the UI. {@code null} if none selected yet. */
	ProfileRef getSelectedProfile();

	void setSelectedProfile(ProfileRef selectedProfile);

	/** Advisory material families this project prints well in. Never {@code null}, empty if unset. */
	List<MaterialType> getRecommendedMaterials();

	void setRecommendedMaterials(List<MaterialType> recommendedMaterials);

	/** This project's own print profiles, stored in the archive's {@code profiles/} directory. Never {@code null}. */
	List<RbxPrintProfile> getProfiles();

	void setProfiles(List<RbxPrintProfile> profiles);

	/**
	 * Sparse Cura-setting overrides layered on top of {@link #getSelectedProfile()} when this
	 * project is sliced, keyed by Cura setting id. Never {@code null}, empty if none.
	 */
	Map<String, Object> getSettingOverrides();

	void setSettingOverrides(Map<String, Object> settingOverrides);

	/**
	 * Returns all top-level items placed directly on the print bed.
	 * May include groups (which themselves contain leaf models, possibly nested further).
	 */
	List<IProjectModel> getTopLevelModels();

	void addModel(IProjectModel model);
}
