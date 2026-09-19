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

		ObjectNode json = ProjectJson.projectSummaryJson(summary, false);

		assertThat(json.get("path").asText()).isEqualTo(Path.of("/tmp/spaceship_base.rbxproj").toString());
		assertThat(json.get("projectName").asText()).isEqualTo("spaceship_base");
		assertThat(json.get("lastModified").asText()).isEqualTo("2024-01-03T00:00:00Z");
		assertThat(json.get("state").asText()).isEqualTo("saved");
		assertThat(json.get("active").asBoolean()).isFalse();
	}

	@Test
	void unsavedProjectHasANullPathAndStateUnsaved()
	{
		ProjectSummary summary = new ProjectSummary("printer-1", null, "cable_clip", null);

		ObjectNode json = ProjectJson.projectSummaryJson(summary, false);

		assertThat(json.get("path").isNull()).isTrue();
		assertThat(json.get("lastModified").isNull()).isTrue();
		assertThat(json.get("state").asText()).isEqualTo("unsaved");
	}

	@Test
	void activeProjectCarriesActiveTrue()
	{
		ProjectSummary summary = new ProjectSummary("printer-1", Path.of("/tmp/a.rbxproj"), "a", "2024-01-01T00:00:00Z");

		ObjectNode json = ProjectJson.projectSummaryJson(summary, true);

		assertThat(json.get("active").asBoolean()).isTrue();
	}

	@Test
	void projectsArrayCarriesOneEntryPerSummaryInOrder_andMarksOnlyTheActiveOne()
	{
		ProjectSummary a = new ProjectSummary("printer-1", Path.of("/tmp/a.rbxproj"), "a", "2024-01-01T00:00:00Z");
		ProjectSummary b = new ProjectSummary("printer-1", null, "b", null);
		List<ProjectSummary> summaries = List.of(a, b);

		ArrayNode json = ProjectJson.projectsArray(summaries, b);

		assertThat(json).hasSize(2);
		assertThat(json.get(0).get("projectName").asText()).isEqualTo("a");
		assertThat(json.get(0).get("active").asBoolean()).isFalse();
		assertThat(json.get(1).get("projectName").asText()).isEqualTo("b");
		assertThat(json.get(1).get("active").asBoolean()).isTrue();
	}

	@Test
	void projectsArrayWithNoActiveSummary_marksNoneActive()
	{
		ProjectSummary a = new ProjectSummary("printer-1", Path.of("/tmp/a.rbxproj"), "a", "2024-01-01T00:00:00Z");

		ArrayNode json = ProjectJson.projectsArray(List.of(a), null);

		assertThat(json.get(0).get("active").asBoolean()).isFalse();
	}
}
