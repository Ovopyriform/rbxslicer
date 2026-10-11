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

	@Test
	void modelsCarryAnEncodedMeshUrlAndTheirPlacement()
	{
		org.rbxslicer.project.api.IProjectModel leaf = org.mockito.Mockito.mock(org.rbxslicer.project.api.IProjectModel.class);
		org.mockito.Mockito.when(leaf.getModelName()).thenReturn("tri");
		org.mockito.Mockito.when(leaf.getChildren()).thenReturn(List.of());
		org.mockito.Mockito.when(leaf.getExtruder()).thenReturn(1);
		org.mockito.Mockito.when(leaf.getRbxprojEntryPath()).thenReturn("models/ab12cd34-my part.stl");
		org.mockito.Mockito.when(leaf.getTransform())
				.thenReturn(new org.rbxslicer.project.data.ModelTransformData(1, 2, 3, 1, 1, 1, 90, 0, 0));

		ArrayNode json = ProjectJson.projectModelsArray(List.of(leaf));

		assertThat(json).hasSize(1);
		assertThat(json.get(0).get("index").asInt()).isZero();
		assertThat(json.get(0).get("extruder").asInt()).isEqualTo(1);
		assertThat(json.get(0).get("meshUrl").asText()).isEqualTo("app://project-mesh/models%2Fab12cd34-my%20part.stl");
		assertThat(json.get(0).get("transform").get("z").asDouble()).isEqualTo(3.0);
		assertThat(json.get(0).get("transform").get("rotationTurn").asDouble()).isEqualTo(90.0);
	}

	@Test
	void groupsAndUnstoredLeavesAreNotDrawn()
	{
		org.rbxslicer.project.api.IProjectModel group = org.mockito.Mockito.mock(org.rbxslicer.project.api.IProjectModel.class);
		org.mockito.Mockito.when(group.getChildren()).thenReturn(List.of(group));
		org.rbxslicer.project.api.IProjectModel unstored = org.mockito.Mockito.mock(org.rbxslicer.project.api.IProjectModel.class);
		org.mockito.Mockito.when(unstored.getChildren()).thenReturn(List.of());

		assertThat(ProjectJson.projectModelsArray(List.of(group, unstored))).isEmpty();
	}
}
