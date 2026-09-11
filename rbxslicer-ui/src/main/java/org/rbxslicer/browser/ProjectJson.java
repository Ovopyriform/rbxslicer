package org.rbxslicer.browser;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.project.manager.ProjectSummary;

/**
 * JSON view mapping for the printers panel's projects section — the {@code ProjectSummary}
 * counterpart of {@link PrinterJson}.
 */
final class ProjectJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private ProjectJson() {}

	static ArrayNode projectsArray(List<ProjectSummary> projects)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (ProjectSummary p : projects)
			array.add(projectSummaryJson(p));
		return array;
	}

	/**
	 * Flattens one project into the shape {@code project-list.js} renders as a row. {@code path}
	 * is the row's key and doubles as {@code CMD_CLOSE_PROJECT}'s payload; it's {@code null}
	 * exactly when {@code state} is {@code "unsaved"} — a project created but never saved, of
	 * which a printer can have at most one at a time (see {@code ProjectManager#createProject}).
	 */
	static ObjectNode projectSummaryJson(ProjectSummary p)
	{
		String path = p.getPath() == null ? null : p.getPath().toString();
		return MAPPER.createObjectNode()
				.put("path", path)
				.put("projectName", p.getProjectName())
				.put("lastModified", p.getLastModified())
				.put("state", path == null ? "unsaved" : "saved");
	}
}
