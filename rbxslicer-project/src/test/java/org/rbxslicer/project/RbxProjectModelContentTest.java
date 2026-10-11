package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;

/** {@link IProjectModel#openContent()}'s three resolution paths. */
class RbxProjectModelContentTest {

	private final RbxProjectFactory factory = new RbxProjectFactory();

	@Test
	void opensFromSourcePathWhenStillAccessible(@TempDir Path tempDir) throws IOException {
		Path source = tempDir.resolve("part.stl");
		Files.write(source, "solid part\nendsolid part".getBytes(StandardCharsets.UTF_8));

		IProjectModel model = factory.createModel(source, "part");

		try (var in = model.openContent()) {
			assertThat(in.readAllBytes()).isEqualTo(Files.readAllBytes(source));
		}
	}

	@Test
	void opensFromArchiveWhenLoadedFromAProject(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("part.stl");
		byte[] content = "solid part\nendsolid part".getBytes(StandardCharsets.UTF_8);
		Files.write(source, content);

		IProject project = factory.create();
		project.setProjectName("Content Test");
		project.setPrinterModelId("RBX01");
		project.addModel(factory.createModel(source, "part"));

		Path archive = tempDir.resolve("project.rbxproj");
		new RbxprojWriter().write(project, archive);

		IProject loaded = new RbxprojReader(factory, tempDir).read(archive);
		IProjectModel loadedModel = loaded.getTopLevelModels().get(0);

		assertThat(loadedModel.getSourcePath()).isNull(); // must go through the archive, not the base filesystem
		try (var in = loadedModel.openContent()) {
			assertThat(in.readAllBytes()).isEqualTo(content);
		}
	}

	@Test
	void writeRecordsStoredEntryAndContentSurvivesSourceDeletion(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("part.stl");
		byte[] content = "solid part\nendsolid part".getBytes(StandardCharsets.UTF_8);
		Files.write(source, content);

		IProject project = factory.create();
		project.setProjectName("Content Test");
		project.setPrinterModelId("RBX01");
		IProjectModel model = factory.createModel(source, "part");
		project.addModel(model);

		Path archive = tempDir.resolve("project.rbxproj");
		project.setProjectPath(archive);
		new RbxprojWriter().write(project, archive);
		Files.delete(source); // e.g. a temp export removed once the project has saved it

		assertThat(model.getRbxprojEntryPath()).startsWith(RbxprojFile.MODELS_DIR);
		assertThat(model.getRbxprojContentHash()).isNotBlank();
		try (var in = model.openContent()) {
			assertThat(in.readAllBytes()).isEqualTo(content);
		}
	}

	@Test
	void throwsWhenNeitherSourceNorArchiveIsReachable() {
		IProjectModel model = factory.createModel(null, "orphan");

		assertThatThrownBy(model::openContent).isInstanceOf(IOException.class);
	}
}
