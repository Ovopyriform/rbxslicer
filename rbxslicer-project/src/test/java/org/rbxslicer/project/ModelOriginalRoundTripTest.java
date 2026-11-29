package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.ModelOriginal;

/**
 * A model stored as something derived from another file (a STEP solid tessellated to STL) keeps that
 * file in the project too, so the geometry can be re-read from its source long after the source has
 * gone from disk.
 */
class ModelOriginalRoundTripTest {

	private static final String STEP = "ISO-10303-21;";

	private final RbxProjectFactory factory = new RbxProjectFactory();

	@TempDir
	Path tempDir;

	private IProject project;
	private IProjectModel first;
	private IProjectModel second;
	private Path archive;
	private Path step;

	@BeforeEach
	void twoSolidsOfOneStepFile() throws IOException {
		step = Files.writeString(tempDir.resolve("assembly.step"), STEP);
		project = factory.create();
		project.setProjectName("Originals");
		project.setPrinterModelId("RBX01");
		first = solid("first", 0);
		second = solid("second", 1);
		project.addModel(first);
		project.addModel(second);
		archive = tempDir.resolve("originals.rbxproj");
		new RbxprojWriter().write(project, archive);
		project.setProjectPath(archive);
	}

	private IProjectModel solid(String name, int part) throws IOException {
		Path stl = Files.writeString(tempDir.resolve(name + ".stl"), "solid " + name);
		IProjectModel model = factory.createModel(stl, name);
		model.setOriginal(new ModelOriginal(step, null, null, part));
		return model;
	}

	@Test
	void eachModelReadsBackWithItsOriginalAndPart() throws IOException {
		Files.delete(step);

		List<IProjectModel> loaded = reload().getTopLevelModels();

		assertThat(loaded).extracting(model -> model.getOriginal().part()).containsExactly(0, 1);
		for (IProjectModel model : loaded)
			assertThat(text(model.openOriginal())).isEqualTo(STEP);
		assertThat(text(loaded.get(0).openContent())).isEqualTo("solid first");
	}

	@Test
	void theOriginalIsStoredOnceHoweverManyModelsCameFromIt() throws IOException {
		assertThat(storedFiles()).filteredOn(name -> name.endsWith(".step")).hasSize(1);
		assertThat(storedFiles()).filteredOn(name -> name.endsWith(".stl")).hasSize(2);
	}

	@Test
	void aModelJustSavedStillReachesItsOriginalOnceTheSourceIsGone() throws IOException {
		Files.delete(step);

		assertThat(text(first.openOriginal())).isEqualTo(STEP);
	}

	@Test
	void savingALoadedProjectAgainKeepsTheOriginal() throws IOException {
		Files.delete(step);
		IProject loaded = reload();

		new RbxprojWriter().write(loaded, archive);

		assertThat(reload().getTopLevelModels()).allSatisfy(model -> assertThat(model.getOriginal()).isNotNull());
	}

	@Test
	void theOriginalOutlivesARemovedModelWhileASiblingStillUsesIt() throws IOException {
		RbxprojWriter writer = new RbxprojWriter();

		project.getTopLevelModels().remove(first);
		writer.write(project, archive);
		writer.removeModel(archive, first);

		assertThat(storedFiles()).filteredOn(name -> name.endsWith(".step")).hasSize(1);

		project.getTopLevelModels().remove(second);
		writer.write(project, archive);
		writer.removeModel(archive, second);

		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void anOrdinaryModelHasNoOriginal() throws IOException {
		IProject plain = factory.create();
		plain.setProjectName("Plain");
		plain.setPrinterModelId("RBX01");
		plain.addModel(factory.createModel(Files.writeString(tempDir.resolve("p.stl"), "solid p"), "p"));
		Path path = tempDir.resolve("plain.rbxproj");
		new RbxprojWriter().write(plain, path);

		IProjectModel loaded = new RbxprojReader(factory, tempDir).read(path).getTopLevelModels().get(0);

		assertThat(loaded.getOriginal()).isNull();
		assertThatThrownBy(loaded::openOriginal).isInstanceOf(IOException.class);
		try (FileSystem zip = FileSystems.newFileSystem(path)) {
			assertThat(Files.readString(zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY))).doesNotContain("original");
		}
	}

	private IProject reload() {
		return new RbxprojReader(factory, tempDir).read(archive);
	}

	/** Names of the model files in the archive, the manifest aside. */
	private List<String> storedFiles() throws IOException {
		try (FileSystem zip = FileSystems.newFileSystem(archive);
				var files = Files.list(zip.getPath(RbxprojFile.MODELS_DIR))) {
			return new ArrayList<>(files.map(path -> path.getFileName().toString())
					.filter(name -> !name.equals("manifest.json"))
					.toList());
		}
	}

	private static String text(InputStream in) throws IOException {
		try (in) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
