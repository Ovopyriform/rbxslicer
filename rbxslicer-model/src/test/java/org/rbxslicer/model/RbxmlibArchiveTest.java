package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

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
				List.of(), "stl", Files.size(sourceFile), Instant.now().toString(), null, null, null);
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
	void writeThumbnailStoresBytesAndStampsManifestEntry(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);
		byte[] png = {1, 2, 3, 4};

		boolean written = RbxmlibArchive.writeThumbnail(archive, "M000000000000001", png);

		assertThat(written).isTrue();
		assertThat(RbxmlibArchive.readThumbnail(archive, "M000000000000001")).contains(png);
		RbxModel reread = RbxmlibArchive.readManifest(archive).getModels().get(0);
		assertThat(reread.getThumbnailPath()).isEqualTo("models/M000000000000001/thumbnail.png");
		assertThat(reread.getThumbnailUpdatedAt()).isNotNull();
	}

	@Test
	void writeThumbnailReplacesAPreviousOne(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);
		RbxmlibArchive.writeThumbnail(archive, "M000000000000001", new byte[] {1});

		RbxmlibArchive.writeThumbnail(archive, "M000000000000001", new byte[] {2, 3});

		assertThat(RbxmlibArchive.readThumbnail(archive, "M000000000000001")).contains(new byte[] {2, 3});
	}

	@Test
	void writeThumbnailReturnsFalseForAnUnknownModel(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive);

		assertThat(RbxmlibArchive.writeThumbnail(archive, "NO-SUCH-ID", new byte[] {1})).isFalse();
	}

	@Test
	void addModelWithCompanionStoresBothFiles(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path obj = Path.of(RbxmlibArchiveTest.class.getResource("/cube.obj").toURI());
		Path mtl = Path.of(RbxmlibArchiveTest.class.getResource("/cube.mtl").toURI());
		RbxModel model = new RbxModel("M000000000000001", "cube.obj", "Cube", "A test cube",
				List.of(), "obj", Files.size(obj), Instant.now().toString(), null, "cube.mtl", null);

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

	@Test
	void createWithNameAndDescriptionWritesThemToManifest(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");

		RbxmlibArchive.create(archive, "Workshop Parts", "Parts for the workshop project");

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getName()).isEqualTo("Workshop Parts");
		assertThat(manifest.getDescription()).isEqualTo("Parts for the workshop project");
		assertThat(manifest.getModels()).isEmpty();
	}

	@Test
	void createWithoutNameAndDescriptionLeavesThemNull(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");

		RbxmlibArchive.create(archive);

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getName()).isNull();
		assertThat(manifest.getDescription()).isNull();
	}

	@Test
	void updateLibraryMetadataReplacesNameAndDescriptionOnly(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxmlibArchive.create(archive, "Original Name", "Original description");
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);

		RbxmlibArchive.updateLibraryMetadata(archive, "New Name", "New description");

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getName()).isEqualTo("New Name");
		assertThat(manifest.getDescription()).isEqualTo("New description");
		assertThat(manifest.getModels()).extracting(RbxModel::getId).containsExactly("M000000000000001");
	}

	@Test
	void updateLibraryMetadataPreservesLibraryId(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Original Name", "Original description");
		String libraryId = RbxmlibArchive.readManifest(archive).getLibraryId();

		RbxmlibArchive.updateLibraryMetadata(archive, "New Name", "New description");

		assertThat(RbxmlibArchive.readManifest(archive).getLibraryId()).isEqualTo(libraryId);
	}

	@Test
	void updateLibraryMetadataPreservesColour(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Original Name", "Original description");
		RbxmlibArchive.setColour(archive, "#639922");

		RbxmlibArchive.updateLibraryMetadata(archive, "New Name", "New description");

		assertThat(RbxmlibArchive.readManifest(archive).getColour()).isEqualTo("#639922");
	}

	@Test
	void updateLibraryMetadataWithColourReplacesAllThree(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Original Name", "Original description");
		RbxmlibArchive.setColour(archive, "#639922");

		RbxmlibArchive.updateLibraryMetadata(archive, "New Name", "New description", "#185FA5");

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getName()).isEqualTo("New Name");
		assertThat(manifest.getDescription()).isEqualTo("New description");
		assertThat(manifest.getColour()).isEqualTo("#185FA5");
	}

	@Test
	void setColourReplacesColourOnlyLeavingEverythingElseUntouched(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		Path cube = fixtureCube();
		RbxmlibArchive.create(archive, "Original Name", "Original description");
		RbxModel model = modelFor(cube, "M000000000000001");
		RbxmlibArchive.addModel(archive, model, cube);

		RbxmlibArchive.setColour(archive, "#185FA5");

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getColour()).isEqualTo("#185FA5");
		assertThat(manifest.getName()).isEqualTo("Original Name");
		assertThat(manifest.getDescription()).isEqualTo("Original description");
		assertThat(manifest.getModels()).extracting(RbxModel::getId).containsExactly("M000000000000001");
	}

	// --- libraryId (format version 2) ---

	@Test
	void createMintsLibraryIdAndWritesVersion2(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");

		RbxmlibArchive.create(archive);

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getVersion()).isEqualTo(2);
		assertThat(manifest.getLibraryId()).isNotBlank();
	}

	@Test
	void createMintsDistinctLibraryIdsForDifferentArchives(@TempDir Path tempDir) throws Exception
	{
		Path archiveA = tempDir.resolve("a.rbxmlib");
		Path archiveB = tempDir.resolve("b.rbxmlib");

		RbxmlibArchive.create(archiveA);
		RbxmlibArchive.create(archiveB);

		assertThat(RbxmlibArchive.readManifest(archiveA).getLibraryId())
				.isNotEqualTo(RbxmlibArchive.readManifest(archiveB).getLibraryId());
	}

	@Test
	void addModelPreservesLibraryIdNameAndDescription(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Workshop Parts", "Parts for the workshop project");
		String libraryId = RbxmlibArchive.readManifest(archive).getLibraryId();

		RbxmlibArchive.addModel(archive, modelFor(fixtureCube(), "M000000000000001"), fixtureCube());

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getLibraryId()).isEqualTo(libraryId);
		assertThat(manifest.getName()).isEqualTo("Workshop Parts");
		assertThat(manifest.getDescription()).isEqualTo("Parts for the workshop project");
	}

	@Test
	void removeModelPreservesLibraryIdNameAndDescription(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Workshop Parts", "Parts for the workshop project");
		RbxmlibArchive.addModel(archive, modelFor(fixtureCube(), "M000000000000001"), fixtureCube());
		String libraryId = RbxmlibArchive.readManifest(archive).getLibraryId();

		RbxmlibArchive.removeModel(archive, "M000000000000001");

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getLibraryId()).isEqualTo(libraryId);
		assertThat(manifest.getName()).isEqualTo("Workshop Parts");
		assertThat(manifest.getDescription()).isEqualTo("Parts for the workshop project");
	}

	@Test
	void updateModelPreservesLibraryIdNameAndDescription(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Workshop Parts", "Parts for the workshop project");
		RbxModel model = modelFor(fixtureCube(), "M000000000000001");
		RbxmlibArchive.addModel(archive, model, fixtureCube());
		String libraryId = RbxmlibArchive.readManifest(archive).getLibraryId();

		RbxmlibArchive.updateModel(archive, model.copy("Edited", "Edited", List.of()));

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getLibraryId()).isEqualTo(libraryId);
		assertThat(manifest.getName()).isEqualTo("Workshop Parts");
		assertThat(manifest.getDescription()).isEqualTo("Parts for the workshop project");
	}

	@Test
	void ensureLibraryIdBackfillsAVersion1Manifest(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		writeVersion1ManifestWithNoLibraryId(archive);

		String minted = RbxmlibArchive.ensureLibraryId(archive);

		assertThat(minted).isNotBlank();
		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getVersion()).isEqualTo(2);
		assertThat(manifest.getLibraryId()).isEqualTo(minted);
	}

	@Test
	void ensureLibraryIdIsIdempotent(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		writeVersion1ManifestWithNoLibraryId(archive);

		String first = RbxmlibArchive.ensureLibraryId(archive);
		String second = RbxmlibArchive.ensureLibraryId(archive);

		assertThat(second).isEqualTo(first);
	}

	@Test
	void setLibraryIdOverwritesUnconditionally(@TempDir Path tempDir) throws Exception
	{
		Path archive = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(archive, "Workshop Parts", "Parts for the workshop project");

		RbxmlibArchive.setLibraryId(archive, "bundled");

		RbxmlibManifest manifest = RbxmlibArchive.readManifest(archive);
		assertThat(manifest.getLibraryId()).isEqualTo("bundled");
		assertThat(manifest.getName()).isEqualTo("Workshop Parts");
	}

	/** Hand-writes a version-1 manifest (no {@code libraryId} field) — what an archive predating this field looks like. */
	private static void writeVersion1ManifestWithNoLibraryId(Path archive) throws Exception
	{
		RbxmlibArchive.create(archive);
		try (FileSystem zip = FileSystems.newFileSystem(archive, Map.of()))
		{
			String json = "{\"version\":1,\"libraryId\":null,\"name\":null,\"description\":null,\"models\":[]}";
			Files.writeString(zip.getPath("manifest.json"), json);
		}
	}
}
