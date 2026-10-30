package org.rbxslicer.browser;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.manager.ProjectSummary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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

	private static org.rbxslicer.project.api.IProjectModel storedPart(String name, int extruder, String entry)
	{
		org.rbxslicer.project.api.IProjectModel part = org.mockito.Mockito.mock(org.rbxslicer.project.api.IProjectModel.class);
		org.mockito.Mockito.when(part.getModelName()).thenReturn(name);
		org.mockito.Mockito.when(part.getChildren()).thenReturn(List.of());
		org.mockito.Mockito.when(part.getExtruder()).thenReturn(extruder);
		org.mockito.Mockito.when(part.getRbxprojEntryPath()).thenReturn(entry);
		org.mockito.Mockito.when(part.getTransform())
				.thenReturn(new org.rbxslicer.project.data.ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		return part;
	}

	@Test
	void aGroupCarriesItsOwnPlacementAndEachPartsMeshAndExtruder()
	{
		org.rbxslicer.project.api.IProjectModel group = org.mockito.Mockito.mock(org.rbxslicer.project.api.IProjectModel.class);
		org.mockito.Mockito.when(group.getModelName()).thenReturn("Bracket");
		var first = storedPart("Bracket 1", 0, "models/aa-Bracket 1.stl");
		var second = storedPart("Bracket 2", 1, "models/bb-Bracket 2.stl");
		org.mockito.Mockito.when(group.getChildren()).thenReturn(List.of(first, second));
		org.mockito.Mockito.when(group.getTransform())
				.thenReturn(new org.rbxslicer.project.data.ModelTransformData(100, 70, -5, 1, 1, 1, 0, 0, 0));

		ArrayNode json = ProjectJson.projectModelsArray(List.of(group));

		assertThat(json).hasSize(1);
		assertThat(json.get(0).get("index").asInt()).isZero();
		assertThat(json.get(0).get("name").asText()).isEqualTo("Bracket");
		assertThat(json.get(0).has("meshUrl")).isFalse();
		assertThat(json.get(0).get("transform").get("x").asDouble()).isEqualTo(100.0);
		ArrayNode parts = (ArrayNode) json.get(0).get("parts");
		assertThat(parts).hasSize(2);
		assertThat(parts.get(1).get("part").asInt()).isEqualTo(1);
		assertThat(parts.get(1).get("extruder").asInt()).isEqualTo(1);
		assertThat(parts.get(1).get("meshUrl").asText()).isEqualTo("app://project-mesh/models%2Fbb-Bracket%202.stl");
		assertThat(parts.get(1).get("transform").get("xScale").asDouble()).isEqualTo(1.0);
	}

	@Test
	void aGroupWithAnUnstoredPartIsNotDrawn()
	{
		org.rbxslicer.project.api.IProjectModel group = org.mockito.Mockito.mock(org.rbxslicer.project.api.IProjectModel.class);
		var stored = storedPart("a", 0, "models/aa-a.stl");
		var unstored = storedPart("b", 0, null);
		org.mockito.Mockito.when(group.getChildren()).thenReturn(List.of(stored, unstored));

		assertThat(ProjectJson.projectModelsArray(List.of(group))).isEmpty();
	}

	@Test
	void groupsHoldingAnUnstoredLeafAndUnstoredLeavesAreNotDrawn()
	{
		IProjectModel unstored = mock(IProjectModel.class);
		when(unstored.getChildren()).thenReturn(List.of());
		IProjectModel group = mock(IProjectModel.class);
		when(group.getChildren()).thenReturn(List.of(unstored));
		IProjectModel outer = mock(IProjectModel.class);
		when(outer.getChildren()).thenReturn(List.of(group));

		assertThat(ProjectJson.projectModelsArray(List.of(group, unstored, outer))).isEmpty();
	}

	@Test
	void aGroupNestedInAGroupIsDrawnAsAGroupPart()
	{
		IProjectModel leafA = storedLeaf("A", "models/a.stl", 1);
		IProjectModel leafB = storedLeaf("B", "models/b.stl", 0);
		IProjectModel inner = mock(IProjectModel.class);
		when(inner.getChildren()).thenReturn(List.of(leafA, leafB));
		when(inner.getModelName()).thenReturn("Inner");
		when(inner.getTransform()).thenReturn(new ModelTransformData(1, 2, 3, 1, 1, 1, 0, 0, 0));
		IProjectModel leafC = storedLeaf("C", "models/c.stl", 0);
		IProjectModel outer = mock(IProjectModel.class);
		when(outer.getChildren()).thenReturn(List.of(inner, leafC));
		when(outer.getModelName()).thenReturn("Outer");
		when(outer.getTransform()).thenReturn(new ModelTransformData(10, 20, 0, 1, 1, 1, 0, 0, 0));

		var json = ProjectJson.projectModelsArray(List.of(outer));

		assertThat(json).hasSize(1);
		var group = json.get(0);
		assertThat(group.path("index").asInt()).isZero();
		assertThat(group.path("name").asText()).isEqualTo("Outer");
		var parts = group.path("parts");
		assertThat(parts).hasSize(2);
		var nested = parts.get(0);
		assertThat(nested.path("part").asInt()).isZero();
		assertThat(nested.path("name").asText()).isEqualTo("Inner");
		assertThat(nested.has("meshUrl")).isFalse(); // a group has no mesh or reel of its own
		assertThat(nested.has("extruder")).isFalse();
		assertThat(nested.path("transform").path("x").asDouble()).isEqualTo(1.0);
		assertThat(nested.path("parts")).hasSize(2);
		assertThat(nested.path("parts").get(1).path("part").asInt()).isEqualTo(1);
		assertThat(nested.path("parts").get(0).path("extruder").asInt()).isEqualTo(1);
		assertThat(nested.path("parts").get(0).path("meshUrl").asText()).startsWith("app://project-mesh/");
		assertThat(parts.get(1).path("part").asInt()).isEqualTo(1);
		assertThat(parts.get(1).path("name").asText()).isEqualTo("C");
	}

	@Test
	void aGroupCarriesHowItCameToBe_atTheTopAndNested_andALeafCarriesNone()
	{
		IProjectModel leafA = storedLeaf("A", "models/a.stl", 0);
		IProjectModel leafB = storedLeaf("B", "models/b.stl", 0);
		IProjectModel leafC = storedLeaf("C", "models/c.stl", 0);
		IProjectModel inner = mock(IProjectModel.class);
		when(inner.getChildren()).thenReturn(List.of(leafA, leafB));
		when(inner.getModelName()).thenReturn("Inner");
		when(inner.getTransform()).thenReturn(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		when(inner.getGroupOrigin()).thenReturn(org.rbxslicer.project.data.GroupOrigin.SPLIT);
		IProjectModel outer = mock(IProjectModel.class);
		when(outer.getChildren()).thenReturn(List.of(inner, leafC));
		when(outer.getModelName()).thenReturn("Outer");
		when(outer.getTransform()).thenReturn(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		when(outer.getGroupOrigin()).thenReturn(org.rbxslicer.project.data.GroupOrigin.USER);

		var group = ProjectJson.projectModelsArray(List.of(outer)).get(0);

		assertThat(group.path("origin").asText()).isEqualTo("USER");
		assertThat(group.path("parts").get(0).path("origin").asText()).isEqualTo("SPLIT");
		assertThat(group.path("parts").get(1).has("origin")).isFalse(); // a leaf has none
		assertThat(group.path("parts").get(0).path("parts").get(0).has("origin")).isFalse();
	}

	private static IProjectModel storedLeaf(String name, String entry, int extruder)
	{
		IProjectModel leaf = mock(IProjectModel.class);
		when(leaf.getChildren()).thenReturn(List.of());
		when(leaf.getModelName()).thenReturn(name);
		when(leaf.getRbxprojEntryPath()).thenReturn(entry);
		when(leaf.getExtruder()).thenReturn(extruder);
		when(leaf.getTransform()).thenReturn(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		return leaf;
	}
}
