package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.GroupPlacementNode;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.PlacementNode;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The first {@code .rbxproj} write/read round trip against this module's own concrete
 * {@link RbxProjectFactory}/{@link RbxProjectModel} implementation — models, a nested group,
 * content-hash dedup, and {@link IProjectModel#openContent()} resolving against the archive for a
 * freshly-read node (its {@code sourcePath} is always {@code null} — see {@link RbxprojReader}).
 */
class RbxProjectRoundTripTest {

	private static final byte[] CONTENT_A = "solid A\nendsolid A".getBytes(StandardCharsets.UTF_8);
	private static final byte[] CONTENT_B = "solid B\nendsolid B".getBytes(StandardCharsets.UTF_8);

	@Test
	void aLockedUserGroupStaysLockedAcrossARoundTrip_andAnUnlockedOneStaysUnlocked(@TempDir Path tempDir) throws Exception
	{
		Path source = tempDir.resolve("part.stl");
		Files.writeString(source, "solid a\nendsolid a\n");
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Locks");
		project.setPrinterModelId("RBX01");
		IProjectModel locked = factory.createGroup(List.of(factory.createModel(source, "p")), null, GroupOrigin.USER);
		locked.setLocked(true);
		IProjectModel open = factory.createGroup(List.of(factory.createModel(source, "q")), null, GroupOrigin.USER);
		project.addModel(locked);
		project.addModel(open);
		Path path = tempDir.resolve("locks.rbxproj");
		new RbxprojWriter().write(project, path);

		IProject loaded = new RbxprojReader(factory, tempDir).read(path);

		assertThat(loaded.getTopLevelModels()).extracting(IProjectModel::isLocked).containsExactly(true, false);
	}

	@Test
	void aSplitGroupAndALeafCannotBeLocked()
	{
		RbxProjectFactory factory = new RbxProjectFactory();
		IProjectModel split = factory.createGroup(List.of(factory.createModel(null, "p")), null);

		assertThatThrownBy(() -> split.setLocked(true)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> factory.createModel(null, "leaf").setLocked(true)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void writtenProjectReadsBackWithModelsGroupsAndDedup(@TempDir Path tempDir) throws Exception {
		Path sourceA = tempDir.resolve("partA.stl");
		Path sourceB = tempDir.resolve("partB.stl");
		Files.write(sourceA, CONTENT_A);
		Files.write(sourceB, CONTENT_B);

		RbxProjectFactory factory = new RbxProjectFactory();

		IProject project = factory.create();
		project.setProjectName("Round Trip Project");
		project.setPrinterModelId("RBX01");

		IProjectModel modelA = factory.createModel(sourceA, "partA");
		modelA.setExtruder(0);
		modelA.applyTransform(new ModelTransformData(10, 0, 20, 1, 1, 1, 0, 0, 0));
		project.addModel(modelA);

		// Two placements importing the *same* source content — must dedup to one stored archive entry.
		IProjectModel modelBFirst = factory.createModel(sourceB, "partB");
		modelBFirst.setExtruder(1);
		IProjectModel modelBSecond = factory.createModel(sourceB, "partB");
		modelBSecond.setExtruder(1);
		IProjectModel group = factory.createGroup(List.of(modelBFirst, modelBSecond),
				new ModelTransformData(-5, 0, -5, 1, 1, 1, 0, 0, 0));
		project.addModel(group);

		Path rbxprojPath = tempDir.resolve("project.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);

		RbxprojReader reader = new RbxprojReader(factory, tempDir);
		IProject loaded = reader.read(rbxprojPath);

		assertThat(loaded).isNotNull();
		assertThat(loaded.getProjectName()).isEqualTo("Round Trip Project");
		assertThat(loaded.getPrinterModelId()).isEqualTo("RBX01");
		assertThat(loaded.getTopLevelModels()).hasSize(2);

		IProjectModel loadedA = loaded.getTopLevelModels().get(0);
		assertThat(loadedA.getChildren()).isEmpty();
		assertThat(loadedA.getExtruder()).isEqualTo(0);
		assertThat(loadedA.getTransform().x).isEqualTo(10);
		assertThat(loadedA.getTransform().z).isEqualTo(20);
		assertThat(loadedA.getSourcePath()).isNull(); // rebuilt from the archive, not the base filesystem
		try (var in = loadedA.openContent()) {
			assertThat(in.readAllBytes()).isEqualTo(CONTENT_A);
		}

		IProjectModel loadedGroup = loaded.getTopLevelModels().get(1);
		assertThat(loadedGroup.getChildren()).hasSize(2);
		assertThat(loadedGroup.getTransform().x).isEqualTo(-5);
		IProjectModel loadedBFirst = loadedGroup.getChildren().get(0);
		assertThat(loadedBFirst.getExtruder()).isEqualTo(1);
		try (var in = loadedBFirst.openContent()) {
			assertThat(in.readAllBytes()).isEqualTo(CONTENT_B);
		}

		assertThat(storedModelFileCount(rbxprojPath)).isEqualTo(2);
	}

	@Test
	void aGroupNameSurvivesTheRoundTrip(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("part.stl");
		Files.write(source, CONTENT_A);
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Named group");
		project.setPrinterModelId("RBX01");
		IProjectModel group = factory.createGroup(List.of(factory.createModel(source, "part 1")), null);
		group.setModelName("Bracket");
		project.addModel(group);

		Path rbxprojPath = tempDir.resolve("named.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);
		IProject loaded = new RbxprojReader(factory, tempDir).read(rbxprojPath);

		assertThat(loaded.getTopLevelModels().get(0).getModelName()).isEqualTo("Bracket");
	}

	@Test
	void aGroupStoredWithoutANameStillReadsAndIsWrittenWithoutOne() throws Exception {
		ObjectMapper mapper = new ObjectMapper();
		String legacy = "{\"type\":\"group\",\"transform\":{\"x\":1.0,\"y\":0.0,\"z\":0.0,\"xScale\":1.0,\"yScale\":1.0,"
				+ "\"zScale\":1.0,\"rotationTurn\":0.0,\"rotationLean\":0.0,\"rotationTwist\":0.0},\"children\":[]}";

		GroupPlacementNode node = (GroupPlacementNode) mapper.readValue(legacy, PlacementNode.class);

		assertThat(node.name).isNull();
		assertThat(node.transform.x).isEqualTo(1.0);
		assertThat(mapper.writeValueAsString(node)).doesNotContain("\"name\"");
	}

	@Test
	void aUserGroupKeepsItsOriginThroughTheRoundTrip(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("part.stl");
		Files.write(source, CONTENT_A);
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("User group");
		project.setPrinterModelId("RBX01");
		project.addModel(factory.createGroup(List.of(factory.createModel(source, "part 1"), factory.createModel(source, "part 2")),
				null, GroupOrigin.USER));

		Path rbxprojPath = tempDir.resolve("user.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);
		IProject loaded = new RbxprojReader(factory, tempDir).read(rbxprojPath);

		assertThat(loaded.getTopLevelModels().get(0).getGroupOrigin()).isEqualTo(GroupOrigin.USER);
		assertThat(loaded.getTopLevelModels().get(0).getChildren()).allSatisfy(
				leaf -> assertThat(leaf.getGroupOrigin()).as("a leaf has no origin").isNull());
	}

	@Test
	void aSplitGroupIsWrittenWithoutAnOrigin_soEveryExistingFileAndItsGeometryHashAreUnchanged(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("part.stl");
		Files.write(source, CONTENT_A);
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Split group");
		project.setPrinterModelId("RBX01");
		project.addModel(factory.createGroup(List.of(factory.createModel(source, "part 1")), null));

		Path rbxprojPath = tempDir.resolve("split.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);

		try (FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			assertThat(Files.readString(zip.getPath("placements.json"))).doesNotContain("origin");
		}
		assertThat(new RbxprojReader(factory, tempDir).read(rbxprojPath).getTopLevelModels().get(0).getGroupOrigin())
				.isEqualTo(GroupOrigin.SPLIT);
	}

	@Test
	void aGroupStoredWithoutAnOriginReadsAsSplit() throws Exception {
		ObjectMapper mapper = new ObjectMapper();
		String legacy = "{\"type\":\"group\",\"transform\":{\"x\":1.0,\"y\":0.0,\"z\":0.0,\"xScale\":1.0,\"yScale\":1.0,"
				+ "\"zScale\":1.0,\"rotationTurn\":0.0,\"rotationLean\":0.0,\"rotationTwist\":0.0},\"children\":[]}";
		String user = legacy.replace("\"children\":[]", "\"children\":[],\"origin\":\"user\"");

		assertThat(((GroupPlacementNode) mapper.readValue(legacy, PlacementNode.class)).origin()).isEqualTo(GroupOrigin.SPLIT);
		GroupPlacementNode userNode = (GroupPlacementNode) mapper.readValue(user, PlacementNode.class);
		assertThat(userNode.origin()).isEqualTo(GroupOrigin.USER);
		assertThat(mapper.writeValueAsString(userNode)).contains("\"origin\":\"user\"");
	}

	private static int storedModelFileCount(Path rbxprojPath) throws Exception {
		try (FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			try (var files = Files.list(zip.getPath(RbxprojFile.MODELS_DIR))) {
				return (int) files.filter(p -> !p.toString().endsWith("manifest.json")).count();
			}
		}
	}

	@Test
	void settingOverridesSurviveAWriteReadRoundTrip(@TempDir Path tempDir) throws Exception {
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setPrinterModelId("RBX01");
		project.setSettingOverrides(java.util.Map.of("layer_height", 0.12, "support_enable", true, "bottom_layers", 4));

		Path rbxprojPath = tempDir.resolve("overrides.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);
		IProject loaded = new RbxprojReader(factory, tempDir).read(rbxprojPath);

		assertThat(loaded.getSettingOverrides())
				.containsEntry("layer_height", 0.12)
				.containsEntry("support_enable", true)
				.containsEntry("bottom_layers", 4)
				.hasSize(3);
	}

	@Test
	void aProjectWithNoOverridesReadsBackWithAnEmptyMap(@TempDir Path tempDir) throws Exception {
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setPrinterModelId("RBX01");

		Path rbxprojPath = tempDir.resolve("plain.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);

		assertThat(new RbxprojReader(factory, tempDir).read(rbxprojPath).getSettingOverrides()).isEmpty();
	}
}
