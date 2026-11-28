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
	 * <li>A group is {@code {index, name, transform, origin, parts}}, {@code parts} being, in the group's own
	 *     order, either {@code {part, name, extruder, meshUrl, transform}} for a leaf or
	 *     {@code {part, name, transform, origin, parts}} for a group nested inside it, to any depth —
	 *     {@code part} is the position within the parent, {@code transform} the node's own within it.
	 *     The group's {@code transform} places every part together; {@code origin} is its
	 *     {@code GroupOrigin} name ({@code USER} or {@code SPLIT}), omitted if unknown;
	 *     {@code locked: true} on a locked user group, omitted otherwise.</li>
	 * <li>A leaf not yet stored in the archive (no entry path), or a group with such a leaf under it,
	 *     is skipped.</li>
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
				ObjectNode group = groupJson(model);
				if (group == null)
				{
					LOGGER.warn("Skipping top-level group '{}' — it holds a model that isn't stored", model.getModelName());
					continue;
				}
				group.put("index", i);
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

	/** @return {@code null} unless every leaf under {@code group} is stored in the archive; carries no {@code index}/{@code part} */
	private static ObjectNode groupJson(IProjectModel group)
	{
		ArrayNode parts = MAPPER.createArrayNode();
		int part = 0;
		for (IProjectModel child : group.getChildren())
		{
			ObjectNode json;
			if (child.getChildren().isEmpty())
			{
				String entry = child.getRbxprojEntryPath();
				if (entry == null)
					return null;
				json = MAPPER.createObjectNode()
						.put("name", child.getModelName())
						.put("extruder", child.getExtruder())
						.put("meshUrl", meshUrl(entry));
				json.set("transform", transformJson(child.getTransform()));
			}
			else
			{
				json = groupJson(child);
				if (json == null)
					return null;
			}
			// `part` leads the object, as it always has on a leaf
			ObjectNode ordered = MAPPER.createObjectNode().put("part", part++);
			ordered.setAll(json);
			parts.add(ordered);
		}
		ObjectNode json = MAPPER.createObjectNode().put("name", group.getModelName());
		json.set("transform", transformJson(group.getTransform()));
		if (group.getGroupOrigin() != null)
			json.put("origin", group.getGroupOrigin().name());
		if (group.isLocked())
			json.put("locked", true);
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
	/** {@code { printerChoice: {...} }} — see {@link BridgeContract#CMD_OPEN_PROJECT}. */
	static ObjectNode printerChoiceResponse(ProjectCoordinator.PrinterChoice choice)
	{
		ObjectNode response = MAPPER.createObjectNode();
		response.set("printerChoice", MAPPER.valueToTree(choice));
		return response;
	}

}
