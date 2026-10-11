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
			array.add(projectSummaryJson(p, p == activeSummary));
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
				.put("path", path)
				.put("projectName", p.getProjectName())
				.put("lastModified", p.getLastModified())
				.put("state", path == null ? "unsaved" : "saved")
				.put("active", active);
	}

	/**
	 * The Prepare viewport's models: one {@code {index, name, extruder, meshUrl, transform}} per top-level
	 * <i>leaf</i>. {@code index} is the position in {@code topLevel}; {@code meshUrl} is
	 * {@code app://project-mesh/<percent-encoded archive entry path>}. A group, or a leaf not yet
	 * stored in the archive (no entry path), is skipped — group transforms aren't composed yet.
	 */
	static ArrayNode projectModelsArray(List<IProjectModel> topLevel)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (int i = 0; i < topLevel.size(); i++)
		{
			IProjectModel model = topLevel.get(i);
			if (!model.getChildren().isEmpty())
			{
				LOGGER.warn("Skipping top-level group '{}' — groups are not drawn yet", model.getModelName());
				continue;
			}
			String entry = model.getRbxprojEntryPath();
			if (entry == null)
				continue;
			ModelTransformData t = model.getTransform();
			array.add(MAPPER.createObjectNode()
					.put("index", i)
					.put("name", model.getModelName())
					.put("extruder", model.getExtruder())
					.put("meshUrl", "app://project-mesh/" + URLEncoder.encode(entry, StandardCharsets.UTF_8).replace("+", "%20"))
					.set("transform", MAPPER.createObjectNode()
							.put("x", t.x).put("y", t.y).put("z", t.z)
							.put("xScale", t.xScale).put("yScale", t.yScale).put("zScale", t.zScale)
							.put("rotationTurn", t.rotationTurn).put("rotationLean", t.rotationLean)
							.put("rotationTwist", t.rotationTwist)));
		}
		return array;
	}
}
