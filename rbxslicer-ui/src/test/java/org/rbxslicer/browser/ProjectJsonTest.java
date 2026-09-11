package org.rbxslicer.browser;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.project.manager.ProjectSummary;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit test for {@link ProjectJson}'s {@code ProjectSummary} -> JSON mapping. */
class ProjectJsonTest
{
	@Test
	void savedProjectCarriesItsPathAndState()
	{
		ProjectSummary summary = new ProjectSummary("printer-1", Path.of("/tmp/spaceship_base.rbxproj"),
				"spaceship_base", "2024-01-03T00:00:00Z");

		ObjectNode json = ProjectJson.projectSummaryJson(summary);

		assertThat(json.get("path").asText()).isEqualTo(Path.of("/tmp/spaceship_base.rbxproj").toString());
		assertThat(json.get("projectName").asText()).isEqualTo("spaceship_base");
		assertThat(json.get("lastModified").asText()).isEqualTo("2024-01-03T00:00:00Z");
		assertThat(json.get("state").asText()).isEqualTo("saved");
	}

	@Test
	void unsavedProjectHasANullPathAndStateUnsaved()
	{
		ProjectSummary summary = new ProjectSummary("printer-1", null, "cable_clip", null);

		ObjectNode json = ProjectJson.projectSummaryJson(summary);

		assertThat(json.get("path").isNull()).isTrue();
		assertThat(json.get("lastModified").isNull()).isTrue();
		assertThat(json.get("state").asText()).isEqualTo("unsaved");
	}

	@Test
	void projectsArrayCarriesOneEntryPerSummaryInOrder()
	{
		List<ProjectSummary> summaries = List.of(
				new ProjectSummary("printer-1", Path.of("/tmp/a.rbxproj"), "a", "2024-01-01T00:00:00Z"),
				new ProjectSummary("printer-1", null, "b", null));

		ArrayNode json = ProjectJson.projectsArray(summaries);

		assertThat(json).hasSize(2);
		assertThat(json.get(0).get("projectName").asText()).isEqualTo("a");
		assertThat(json.get(1).get("projectName").asText()).isEqualTo("b");
	}
}
