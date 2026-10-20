package org.rbxslicer.browser;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.manager.ProjectSummary;

/**
 * JSON view mapping for the printers panel's projects section — the {@code ProjectSummary}
 * counterpart of {@link PrinterJson}.
 */
final class ProjectJson
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private ProjectJson() {}

	/**
	 * @param activeSummary the printer's currently active project (see
	 *        {@code ProjectManager#getActiveProjectSummary}), or {@code null} if none
	 */
	static ArrayNode projectsArray(List<ProjectSummary> projects, ProjectSummary activeSummary)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (ProjectSummary p : projects)
			array.add(projectSummaryJson(p, activeSummary != null && p.getId().equals(activeSummary.getId())));
		return array;
	}

	/**
	 * Flattens one project into the shape {@code project-list.js} renders as a row. {@code path}
	 * is the row's key and doubles as {@code CMD_CLOSE_PROJECT}/{@code CMD_SET_ACTIVE_PROJECT}'s
	 * payload; it's {@code null} exactly when {@code state} is {@code "unsaved"} — a project
	 * created but never saved, of which a printer can have at most one at a time (see
	 * {@code ProjectManager#createProject}).
	 */
	static ObjectNode projectSummaryJson(ProjectSummary p, boolean active)
	{
		String path = p.getPath() == null ? null : p.getPath().toString();
		return MAPPER.createObjectNode()
				.put("id", p.getId())
				.put("path", path)
				.put("projectName", p.getProjectName())
				.put("lastModified", p.getLastModified())
				.put("state", path == null ? "unsaved" : "saved")
				.put("active", active);
	}

	/**
	 * The Prepare viewport's models: one entry per top-level node. {@code index} is the position in
	 * {@code topLevel}; {@code meshUrl} is {@code app://project-mesh/<percent-encoded archive entry path>}.
	 *
	 * <ul>
	 * <li>A leaf is {@code {index, name, extruder, meshUrl, transform}}.</li>
	 * <li>A group of stored leaves is {@code {index, name, transform, parts}}, {@code parts} being
	 *     {@code {part, name, extruder, meshUrl, transform}} in the group's own order — {@code part}
	 *     is the position within the group, {@code transform} the part's own within it. The group's
	 *     {@code transform} places every part together.</li>
	 * <li>A leaf not yet stored in the archive (no entry path), or a group that isn't a flat set of
	 *     stored leaves (nested groups aren't drawn), is skipped.</li>
	 * </ul>
	 */
	static ArrayNode projectModelsArray(List<IProjectModel> topLevel)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (int i = 0; i < topLevel.size(); i++)
		{
			IProjectModel model = topLevel.get(i);
			if (!model.getChildren().isEmpty())
			{
				ObjectNode group = groupJson(i, model);
				if (group == null)
					LOGGER.warn("Skipping top-level group '{}' — it isn't a flat set of stored models", model.getModelName());
				else
					array.add(group);
				continue;
			}
			String entry = model.getRbxprojEntryPath();
			if (entry == null)
				continue;
			array.add(MAPPER.createObjectNode()
					.put("index", i)
					.put("name", model.getModelName())
					.put("extruder", model.getExtruder())
					.put("meshUrl", meshUrl(entry))
					.set("transform", transformJson(model.getTransform())));
		}
		return array;
	}

	/** @return {@code null} unless every child of {@code group} is a leaf stored in the archive */
	private static ObjectNode groupJson(int index, IProjectModel group)
	{
		ArrayNode parts = MAPPER.createArrayNode();
		int part = 0;
		for (IProjectModel child : group.getChildren())
		{
			String entry = child.getRbxprojEntryPath();
			if (entry == null || !child.getChildren().isEmpty())
				return null;
			parts.add(MAPPER.createObjectNode()
					.put("part", part++)
					.put("name", child.getModelName())
					.put("extruder", child.getExtruder())
					.put("meshUrl", meshUrl(entry))
					.set("transform", transformJson(child.getTransform())));
		}
		ObjectNode json = MAPPER.createObjectNode()
				.put("index", index)
				.put("name", group.getModelName());
		json.set("transform", transformJson(group.getTransform()));
		json.set("parts", parts);
		return json;
	}

	private static String meshUrl(String entry)
	{
		return "app://project-mesh/" + URLEncoder.encode(entry, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static ObjectNode transformJson(ModelTransformData t)
	{
		return MAPPER.createObjectNode()
				.put("x", t.x).put("y", t.y).put("z", t.z)
				.put("xScale", t.xScale).put("yScale", t.yScale).put("zScale", t.zScale)
				.put("rotationTurn", t.rotationTurn).put("rotationLean", t.rotationLean)
				.put("rotationTwist", t.rotationTwist);
	}
}
