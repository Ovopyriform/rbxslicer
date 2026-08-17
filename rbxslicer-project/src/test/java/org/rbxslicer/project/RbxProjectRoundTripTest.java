package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.rbxslicer.project.data.ModelTransformData;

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

	private static int storedModelFileCount(Path rbxprojPath) throws Exception {
		try (FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			try (var files = Files.list(zip.getPath(RbxprojFile.MODELS_DIR))) {
				return (int) files.filter(p -> !p.toString().endsWith("manifest.json")).count();
			}
		}
	}
}
