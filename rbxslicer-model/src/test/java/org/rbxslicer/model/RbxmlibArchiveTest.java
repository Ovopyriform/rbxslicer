package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises {@link RbxmlibArchive} directly against the real NIO ZIP FileSystem provider — the
 * seam this module's JPMS status depends on (see module-info's {@code requires jdk.zipfs}).
 */
class RbxmlibArchiveTest
{
	private static Path fixtureCube() throws URISyntaxException
	{
		return Path.of(RbxmlibArchiveTest.class.getResource("/cube.stl").toURI());
	}

	private static RbxModel modelFor(Path sourceFile, String id) throws IOException
	{
		return new RbxModel(id, sourceFile.getFileName().toString(), "Cube", "A test cube",
				List.of(), "stl", Files.size(sourceFile), Instant.now().toString(), null, null);
	}

	@Test
	void addModelStoresBytesAndManifestEntry(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");

		RbxmlibArchive.addModel(archive, model, cube);

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getModels()).hasSize(1);
		assertThat(manifest.getModels().get(0).getId()).isEqualTo("M000000000000001");

		byte[] stored = RbxmlibArchive.readModelData(archive, model);
		assertThat(stored).isEqualTo(Files.readAllBytes(cube));
	}

	@Test
	void addingSecondModelPreservesFirst(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel first = modelFor(cube, "M000000000000001");
		RbxModel second = modelFor(cube, "M000000000000002");

		RbxmlibArchive.addModel(archive, first, cube);
		RbxmlibArchive.addModel(archive, second, cube);

		assertThat(RbxmlibArchive.readManifest(archive).getModels())
				.extracting(RbxModel::getId)
				.containsExactlyInAnyOrder("M000000000000001", "M000000000000002");
	}

	@Test
	void removeModelDeletesEntryAndBytes(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);

		boolean removed = RbxmlibArchive.removeModel(archive, "M000000000000001");

		assertThat(removed).isTrue();
		assertThat(RbxmlibArchive.readManifest(archive).getModels()).isEmpty();
	}

	@Test
	void removeModelReturnsFalseWhenAbsent(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxmlibArchive.addModel(archive, modelFor(cube, "M000000000000001"), cube);

		assertThat(RbxmlibArchive.removeModel(archive, "NO-SUCH-ID")).isFalse();
	}

	@Test
	void updateModelReplacesManifestEntryOnly(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);

		RbxModel updated = model.copy("Edited Cube", "Edited description", List.of("Custom"));
		boolean found = RbxmlibArchive.updateModel(archive, updated);

		assertThat(found).isTrue();
		RbxModel reread = RbxmlibArchive.readManifest(archive).getModels().get(0);
		assertThat(reread.getDisplayName()).isEqualTo("Edited Cube");
		assertThat(reread.getDescription()).isEqualTo("Edited description");
		assertThat(RbxmlibArchive.readModelData(archive, reread)).isEqualTo(Files.readAllBytes(cube));
	}

	@Test
	void readManifestOfMissingArchiveIsEmpty(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("does-not-exist.rbxmlib");

		assertThat(RbxmlibArchive.readManifest(archive).getModels()).isNotNull().isEmpty();
	}

	@Test
	void readThumbnailIsEmptyWhenNoneStored(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);

		assertThat(RbxmlibArchive.readThumbnail(archive, "M000000000000001")).isEmpty();
	}

	@Test
	void addModelWithCompanionStoresBothFiles(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path obj = Path.of(RbxmlibArchiveTest.class.getResource("/cube.obj").toURI());
		Path mtl = Path.of(RbxmlibArchiveTest.class.getResource("/cube.mtl").toURI());
		RbxModel model = new RbxModel("M000000000000001", "cube.obj", "Cube", "A test cube",
				List.of(), "obj", Files.size(obj), Instant.now().toString(), null, "cube.mtl");

		RbxmlibArchive.addModel(archive, model, obj, mtl);

		assertThat(RbxmlibArchive.readModelData(archive, model)).isEqualTo(Files.readAllBytes(obj));
		assertThat(RbxmlibArchive.readCompanionData(archive, model)).contains(Files.readAllBytes(mtl));
	}

	@Test
	void readCompanionDataIsEmptyWhenModelHasNone(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);

		assertThat(RbxmlibArchive.readCompanionData(archive, model)).isEmpty();
	}

	@Test
	void createWritesEmptyManifest(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");

		RbxmlibArchive.create(archive);

		assertThat(Files.exists(archive)).isTrue();
		assertThat(RbxmlibArchive.readManifest(archive).getModels()).isEmpty();
	}

	@Test
	void createRejectsExistingArchive(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive);

		assertThatThrownBy(() -> RbxmlibArchive.create(archive)).isInstanceOf(IOException.class);
	}
}
