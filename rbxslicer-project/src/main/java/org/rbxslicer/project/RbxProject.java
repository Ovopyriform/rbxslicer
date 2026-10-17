package org.rbxslicer.project;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ProfileRef;

/**
 * The one {@link IProject} implementation this module offers — a plain in-memory bean, no scene
 * graph or UI coupling. Constructed by {@link RbxProjectFactory#create()}.
 */
public final class RbxProject implements IProject
{
	private String projectName = "Untitled";
	private Path projectPath;
	private String printerModelId;
	private ProfileRef selectedProfile;
	private List<MaterialType> recommendedMaterials = new ArrayList<>();
	private List<RbxPrintProfile> profiles = new ArrayList<>();
	private Map<String, Object> settingOverrides = new LinkedHashMap<>();
	private final List<IProjectModel> topLevelModels = new ArrayList<>();

	@Override
	public String getProjectName()
	{
		return projectName;
	}

	@Override
	public void setProjectName(String name)
	{
		this.projectName = name;
	}

	@Override
	public Path getProjectPath()
	{
		return projectPath;
	}

	@Override
	public void setProjectPath(Path projectPath)
	{
		this.projectPath = projectPath;
	}

	@Override
	public String getPrinterModelId()
	{
		return printerModelId;
	}

	@Override
	public void setPrinterModelId(String printerModelId)
	{
		this.printerModelId = printerModelId;
	}

	@Override
	public ProfileRef getSelectedProfile()
	{
		return selectedProfile;
	}

	@Override
	public void setSelectedProfile(ProfileRef selectedProfile)
	{
		this.selectedProfile = selectedProfile;
	}

	@Override
	public List<MaterialType> getRecommendedMaterials()
	{
		return recommendedMaterials;
	}

	@Override
	public void setRecommendedMaterials(List<MaterialType> recommendedMaterials)
	{
		this.recommendedMaterials = recommendedMaterials != null ? recommendedMaterials : new ArrayList<>();
	}

	@Override
	public List<RbxPrintProfile> getProfiles()
	{
		return profiles;
	}

	@Override
	public void setProfiles(List<RbxPrintProfile> profiles)
	{
		this.profiles = profiles != null ? profiles : new ArrayList<>();
	}

	@Override
	public Map<String, Object> getSettingOverrides()
	{
		return settingOverrides;
	}

	@Override
	public void setSettingOverrides(Map<String, Object> settingOverrides)
	{
		this.settingOverrides = settingOverrides != null ? new LinkedHashMap<>(settingOverrides) : new LinkedHashMap<>();
	}

	@Override
	public List<IProjectModel> getTopLevelModels()
	{
		return topLevelModels;
	}

	@Override
	public void addModel(IProjectModel model)
	{
		topLevelModels.add(model);
		claimOwnership(model);
	}

	/**
	 * Recursively marks this project as the owner of {@code model} and its children — a
	 * {@link RbxProjectModel} loaded from an archive resolves {@link IProjectModel#openContent()}
	 * against its owning project's {@link #getProjectPath()}, so ownership must be set as soon as a
	 * node (or group) is attached.
	 */
	private void claimOwnership(IProjectModel model)
	{
		if (model instanceof RbxProjectModel rbxModel)
			rbxModel.setOwner(this);
		for (IProjectModel child : model.getChildren())
			claimOwnership(child);
	}

	@Override
	public String toString()
	{
		return "RbxProject{"
				+ "projectName='" + projectName + '\''
				+ ", printerModelId='" + printerModelId + '\''
				+ ", topLevelModels=" + topLevelModels.size()
				+ '}';
	}
}
