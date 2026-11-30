package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Per-archive behaviour of {@link ModelLibrary}: the bundled library and a single opened user
 * library, each exercised directly (no {@link ModelLibraryManager} in the loop). Multi-library
 * open-set/active-library/persistence behaviour lives in {@link ModelLibraryManagerTest}.
 */
class ModelLibraryTest
{
	private static Path fixtureCube() throws URISyntaxException
	{
		return Path.of(ModelLibraryTest.class.getResource("/cube.stl").toURI());
	}

	private static Path fixtureObjWithMtl() throws URISyntaxException
	{
		return Path.of(ModelLibraryTest.class.getResource("/cube.obj").toURI());
	}

	private static Path fixtureObjWithoutMtl() throws URISyntaxException
	{
		return Path.of(ModelLibraryTest.class.getResource("/lonely.obj").toURI());
	}

	private static Path fixtureUnsupported() throws URISyntaxException
	{
		return Path.of(ModelLibraryTest.class.getResource("/not-a-model.txt").toURI());
	}

	private static Path userLibraryFile(Path tempDir)
	{
		return tempDir.resolve(ModelLibraryManager.DEFAULT_LIBRARY_FILENAME);
	}

	// --- bundled library ---

	@Test
	void loadsBundledSampleSet()
	{
		ModelLibrary bundled = ModelLibrary.openBundled();

		assertThat(bundled.getModels()).hasSize(8);
	}

	@Test
	void bundledLibraryInfoListsAllFiveCatalogsRegardlessOfEnabledState()
	{
		List<ModelLibrary.BundledLibraryInfo> info = ModelLibrary.bundledLibraryInfo();

		assertThat(info).extracting(ModelLibrary.BundledLibraryInfo::id, ModelLibrary.BundledLibraryInfo::displayName)
				.containsExactly(
						Tuple.tuple(ModelLibrary.BUNDLED_ID, "Sample Models"),
						Tuple.tuple(ModelLibrary.SUNGLASSES_BUNDLED_ID, "Sunglasses"),
						Tuple.tuple(ModelLibrary.PACKING_CLIPS_BUNDLED_ID, "Packing Clips"),
						Tuple.tuple(ModelLibrary.MONEY_BOX_BUNDLED_ID, "Money Box"),
						Tuple.tuple(ModelLibrary.COOKIE_CUTTER_BUNDLED_ID, "Cookie Cutter"));
	}

	@Test
	void bundledLibraryIsReadOnlyAndCategorized()
	{
		ModelLibrary bundled = ModelLibrary.openBundled();

		assertThat(bundled.getId()).isEqualTo(ModelLibrary.BUNDLED_ID);
		assertThat(bundled.getOrigin()).isEqualTo(ModelOrigin.BUNDLED);
		assertThat(bundled.isWritable()).isFalse();

		RbxModel cube = bundled.findById("SAMPLE-CUBE").orElseThrow();
		assertThat(cube.getCategories()).containsExactly(ModelLibraryManager.BUNDLED_CATEGORY);
	}

	@Test
	void openAllBundledOpensMainLibraryFirstThenTheCuratedSets()
	{
		List<ModelLibrary> all = ModelLibrary.openAllBundled();

		assertThat(all).extracting(ModelLibrary::getId).containsExactly(
				ModelLibrary.BUNDLED_ID, ModelLibrary.SUNGLASSES_BUNDLED_ID, ModelLibrary.PACKING_CLIPS_BUNDLED_ID,
				ModelLibrary.MONEY_BOX_BUNDLED_ID, ModelLibrary.COOKIE_CUTTER_BUNDLED_ID);
		assertThat(all).allMatch(library -> library.getOrigin() == ModelOrigin.BUNDLED && !library.isWritable());
	}

	@Test
	void openAllBundledWithAPredicateSkipsTheLibrariesItRejects()
	{
		List<ModelLibrary> all = ModelLibrary.openAllBundled(id -> !id.equals(ModelLibrary.BUNDLED_ID));

		assertThat(all).extracting(ModelLibrary::getId).containsExactly(
				ModelLibrary.SUNGLASSES_BUNDLED_ID, ModelLibrary.PACKING_CLIPS_BUNDLED_ID,
				ModelLibrary.MONEY_BOX_BUNDLED_ID, ModelLibrary.COOKIE_CUTTER_BUNDLED_ID);
	}

	@Test
	void bundledLibrariesCarryTheirDesignSystemColours()
	{
		// Hex values are the rbxslicer Design system's own tokens (tokens/colors.css,
		// tokens/feature-colors.css) — --success/--info/--warning/--accent-purple/--text-4. --brand
		// is deliberately not used here: it's rationed to primary actions/EPROM chip/scrubber/
		// "currently doing" indicators, not library-list dots.
		List<ModelLibrary> all = ModelLibrary.openAllBundled();

		assertThat(all).extracting(ModelLibrary::getId, ModelLibrary::getColour).containsExactly(
				Tuple.tuple(ModelLibrary.BUNDLED_ID, ModelLibrary.BUNDLED_COLOUR),
				Tuple.tuple(ModelLibrary.SUNGLASSES_BUNDLED_ID, "#185FA5"),
				Tuple.tuple(ModelLibrary.PACKING_CLIPS_BUNDLED_ID, "#BA7517"),
				Tuple.tuple(ModelLibrary.MONEY_BOX_BUNDLED_ID, "#534AB7"),
				Tuple.tuple(ModelLibrary.COOKIE_CUTTER_BUNDLED_ID, "#B4B2A9"));
	}

	@Test
	void bundledArchiveIsReadOnlyOnDisk()
	{
		// Defense-in-depth on top of ModelLibrary's own read-only guards below — the extracted
		// temp file itself is marked read-only, so nothing in this module can write through it.
		Path bundledTemp = ModelLibrary.extractBundledArchive();

		assertThat(Files.isWritable(bundledTemp)).isFalse();
	}

	@Test
	void bundledLibraryMutatorsThrow() throws Exception
	{
		ModelLibrary bundled = ModelLibrary.openBundled();

		assertThatThrownBy(() -> bundled.addModel(fixtureCube(), "", List.of()))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> bundled.removeModel("SAMPLE-CUBE"))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> bundled.updateMetadata("SAMPLE-CUBE", "x", "x", List.of()))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> bundled.saveThumbnail("SAMPLE-CUBE", new byte[] {1}))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void openModelDataReadsBundledSampleBytes() throws Exception
	{
		ModelLibrary bundled = ModelLibrary.openBundled();

		byte[] data;
		try (var in = bundled.openModelData("SAMPLE-CUBE"))
		{
			data = in.readAllBytes();
		}

		assertThat(data).isNotEmpty();
	}

	@Test
	void openThumbnailServesTheBakedInPreviewOfABundledModel() throws Exception
	{
		ModelLibrary bundled = ModelLibrary.openBundled();

		try (var in = bundled.openThumbnail("SAMPLE-CUBE").orElseThrow())
		{
			assertThat(in.readNBytes(4)).containsExactly(0x89, 'P', 'N', 'G');
		}
	}

	/** A bundled library is read-only at runtime, so a model without a baked-in preview could never get one. */
	@Test
	void everyBundledModelHasAPreviewImage() throws Exception
	{
		for (ModelLibrary library : ModelLibrary.openAllBundled(id -> true))
		{
			for (RbxModel model : library.getModels())
			{
				assertThat(model.getThumbnailPath()).as("%s/%s thumbnailPath", library.getId(), model.getId()).isNotNull();
				try (var in = library.openThumbnail(model.getId()).orElseThrow(
						() -> new AssertionError("no thumbnail for " + library.getId() + "/" + model.getId())))
				{
					assertThat(in.readAllBytes()).isNotEmpty();
				}
			}
		}
	}

	// --- user library ---

	@Test
	void addModelRoundTripsThroughUserLibrary(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		RbxModel added = library.addModel(fixtureCube(), "My cube", List.of("Prototype"));

		assertThat(library.getModels()).hasSize(1);
		assertThat(added.getOriginalFileName()).isEqualTo("cube.stl");
		assertThat(added.getFormat()).isEqualTo("stl");
		assertThat(added.getDescription()).isEqualTo("My cube");
		assertThat(added.getCategories()).containsExactly("Prototype");

		ModelLibrary reopened = ModelLibrary.openUser(libraryFile);
		Optional<RbxModel> found = reopened.findById(added.getId());
		assertThat(found).isPresent();
		assertThat(found.get().getDescription()).isEqualTo("My cube");
	}

	@Test
	void removeModelDeletesUserModel(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		RbxModel added = library.addModel(fixtureCube(), "", List.of());

		boolean removed = library.removeModel(added.getId());

		assertThat(removed).isTrue();
		assertThat(library.getModels()).isEmpty();
		assertThat(library.findById(added.getId())).isEmpty();
	}

	@Test
	void removeModelReturnsFalseWhenAbsent(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThat(library.removeModel("NO-SUCH-ID")).isFalse();
	}

	@Test
	void updateMetadataEditsUserModelInPlace(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		RbxModel added = library.addModel(fixtureCube(), "Original", List.of());

		RbxModel updated = library.updateMetadata(added.getId(), "New Name", "New description", List.of("Custom"));

		assertThat(updated.getDisplayName()).isEqualTo("New Name");
		assertThat(library.findById(added.getId()).orElseThrow().getDescription()).isEqualTo("New description");
		assertThat(library.findById(added.getId()).orElseThrow().getCategories()).containsExactly("Custom");
	}

	@Test
	void saveThumbnailRoundTripsThroughUserLibrary(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		RbxModel added = library.addModel(fixtureCube(), "", List.of());
		byte[] png = {1, 2, 3};

		RbxModel updated = library.saveThumbnail(added.getId(), png);

		assertThat(updated.getThumbnailPath()).isEqualTo("models/" + added.getId() + "/thumbnail.png");
		assertThat(updated.getThumbnailUpdatedAt()).isNotNull();
		assertThat(library.findById(added.getId()).orElseThrow().getThumbnailPath()).isNotNull();
		try (var in = library.openThumbnail(added.getId()).orElseThrow())
		{
			assertThat(in.readAllBytes()).isEqualTo(png);
		}
	}

	@Test
	void saveThumbnailUnknownIdThrows(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThatThrownBy(() -> library.saveThumbnail("NO-SUCH-ID", new byte[] {1}))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void updateMetadataUnknownIdThrows(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThatThrownBy(() -> library.updateMetadata("NO-SUCH-ID", "x", "x", List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void openModelDataReadsUserModelBytes(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		RbxModel added = library.addModel(fixtureCube(), "", List.of());

		byte[] data;
		try (var in = library.openModelData(added.getId()))
		{
			data = in.readAllBytes();
		}

		assertThat(data).isEqualTo(Files.readAllBytes(fixtureCube()));
	}

	@Test
	void addModelWithObjImportsCompanionMtl(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		RbxModel added = library.addModel(fixtureObjWithMtl(), "", List.of());

		assertThat(added.getFormat()).isEqualTo("obj");
		assertThat(added.getCompanionFileName()).isEqualTo("cube.mtl");

		byte[] mtlData;
		try (var in = library.openCompanionData(added.getId()).orElseThrow())
		{
			mtlData = in.readAllBytes();
		}
		assertThat(mtlData).isEqualTo(Files.readAllBytes(fixtureObjWithMtl().resolveSibling("cube.mtl")));
	}

	@Test
	void addModelWithObjWithoutMtlLeavesCompanionUnset(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		RbxModel added = library.addModel(fixtureObjWithoutMtl(), "", List.of());

		assertThat(added.getCompanionFileName()).isNull();
		assertThat(library.openCompanionData(added.getId())).isEmpty();
	}

	@Test
	void aStepModelKeepsAPreviewBesideItsOwnFile(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		RbxModel added = library.addModel(Files.writeString(tempDir.resolve("part.step"), "ISO-10303-21;"), "", List.of());
		assertThat(library.openPreview(added.getId())).isEmpty();

		library.savePreview(added.getId(), new byte[] {1, 2, 3});

		ModelLibrary reopened = ModelLibrary.openUser(libraryFile);
		try (var preview = reopened.openPreview(added.getId()).orElseThrow();
				var original = reopened.openModelData(added.getId()))
		{
			assertThat(preview.readAllBytes()).containsExactly(1, 2, 3);
			assertThat(original.readAllBytes()).asString().isEqualTo("ISO-10303-21;");
		}
		reopened.removeModel(added.getId());
		assertThat(RbxmlibArchive.readPreview(libraryFile, added.getId())).isEmpty();
	}

	@Test
	void onlyAStepModelTakesAPreviewSoNoModelFileCanBeOverwritten(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		// An STL that happens to be named like the preview entry.
		RbxModel added = library.addModel(Files.writeString(tempDir.resolve("preview.stl"), "solid x"), "", List.of());

		assertThatThrownBy(() -> library.savePreview(added.getId(), new byte[] {1}))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(library.openPreview(added.getId())).isEmpty();
		try (var in = library.openModelData(added.getId()))
		{
			assertThat(in.readAllBytes()).asString().isEqualTo("solid x");
		}
	}

	@Test
	void addModelAcceptsStepUnderEitherExtensionAndKeepsItAsTheFormat(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		// The library never parses geometry, so a header is all a fixture needs.
		Path step = Files.writeString(tempDir.resolve("part.step"), "ISO-10303-21;");
		Path stp = Files.writeString(tempDir.resolve("PART.STP"), "ISO-10303-21;");

		assertThat(library.addModel(step, "", List.of()).getFormat()).isEqualTo("step");
		assertThat(library.addModel(stp, "", List.of()).getFormat()).isEqualTo("stp");
	}

	@Test
	void addModelRejectsUnsupportedFormat(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThatThrownBy(() -> library.addModel(fixtureUnsupported(), "", List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void reloadPicksUpExternalChanges(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary reader = ModelLibrary.openUser(libraryFile);
		ModelLibrary writer = ModelLibrary.openUser(libraryFile);
		writer.addModel(fixtureCube(), "External add", List.of());

		assertThat(reader.getModels()).isEmpty();
		reader.reload();

		assertThat(reader.getModels()).hasSize(1);
	}

	@Test
	void openingReadOnlyArchiveMakesItWritable(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		assertThat(libraryFile.toFile().setReadOnly()).isTrue();
		assertThat(libraryFile.toFile().canWrite()).isFalse();

		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThat(library.isWritable()).isTrue();
		assertThat(libraryFile.toFile().canWrite()).isTrue();
		library.addModel(fixtureCube(), "", List.of());
		assertThat(library.getModels()).hasSize(1);
	}

	@Test
	void getModelsIsSortedByDisplayName(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);
		library.addModel(fixtureCube(), "", List.of());
		RbxModel obj = library.addModel(fixtureObjWithoutMtl(), "", List.of());
		library.updateMetadata(obj.getId(), "Aardvark", "", List.of());

		assertThat(library.getModels()).extracting(RbxModel::getDisplayName).containsExactly("Aardvark", "cube");
	}

	@Test
	void readOnlyUserLibraryRejectsWritesAndReportsImmutableEntries(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		RbxmlibArchive.addModel(libraryFile,
				new RbxModel("M000000000000001", "cube.stl", "Cube", "", List.of(), "stl", 1L, "1970-01-01T00:00:00Z", null, null, null),
				fixtureCube());
		ModelLibrary library = ModelLibrary.forTesting(libraryFile, false);

		assertThat(library.isWritable()).isFalse();
		assertThat(library.getEntries()).allSatisfy(entry -> assertThat(entry.isMutable()).isFalse());
		assertThatThrownBy(() -> library.addModel(fixtureCube(), "", List.of())).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> library.removeModel("M000000000000001")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> library.updateMetadata("M000000000000001", "x", "x", List.of()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void getDisplayNameFallsBackToArchiveFileBaseName(@TempDir Path tempDir)
	{
		Path libraryFile = tempDir.resolve("My Cool Library.rbxmlib");
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThat(library.getDisplayName()).isEqualTo("My Cool Library");
	}

	// --- library-level name/description metadata ---

	@Test
	void updateLibraryMetadataOverridesDisplayNameAndSetsDescription(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		library.updateLibraryMetadata("Workshop Parts", "Parts for the workshop project");

		assertThat(library.getDisplayName()).isEqualTo("Workshop Parts");
		assertThat(library.getDescription()).isEqualTo("Parts for the workshop project");

		ModelLibrary reopened = ModelLibrary.openUser(libraryFile);
		assertThat(reopened.getDisplayName()).isEqualTo("Workshop Parts");
		assertThat(reopened.getDescription()).isEqualTo("Parts for the workshop project");
	}

	@Test
	void bundledLibraryMetadataMutatorThrows()
	{
		ModelLibrary bundled = ModelLibrary.openBundled();

		assertThatThrownBy(() -> bundled.updateLibraryMetadata("x", "x"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void readOnlyUserLibraryRejectsLibraryMetadataEdit(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.forTesting(libraryFile, false);

		assertThatThrownBy(() -> library.updateLibraryMetadata("x", "x"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void updateLibraryMetadataWithColourOverridesNameDescriptionAndColour(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		library.updateLibraryMetadata("Workshop Parts", "Parts for the workshop project", "#185FA5");

		assertThat(library.getDisplayName()).isEqualTo("Workshop Parts");
		assertThat(library.getDescription()).isEqualTo("Parts for the workshop project");
		assertThat(library.getColour()).isEqualTo("#185FA5");

		ModelLibrary reopened = ModelLibrary.openUser(libraryFile);
		assertThat(reopened.getColour()).isEqualTo("#185FA5");
	}

	@Test
	void updateLibraryMetadataWithoutColourPreservesExistingColour(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		RbxmlibArchive.setColour(libraryFile, "#639922");
		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		library.updateLibraryMetadata("Workshop Parts", "Parts for the workshop project");

		assertThat(library.getColour()).isEqualTo("#639922");
	}

	@Test
	void readOnlyUserLibraryRejectsLibraryMetadataEditWithColour(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = ModelLibrary.forTesting(libraryFile, false);

		assertThatThrownBy(() -> library.updateLibraryMetadata("x", "x", "#185FA5"))
				.isInstanceOf(IllegalStateException.class);
	}

	// --- library identity (libraryId, not path) ---

	@Test
	void openUserOnAnArchiveWithNoLibraryIdBackfillsOne(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		// simulate a version-1 archive predating the libraryId field
		RbxmlibArchive.setLibraryId(libraryFile, null);

		ModelLibrary library = ModelLibrary.openUser(libraryFile);

		assertThat(library.getId()).isNotBlank();
		assertThat(library.getId()).isNotEqualTo(libraryFile.toAbsolutePath().normalize().toString());
		assertThat(RbxmlibArchive.readManifest(libraryFile).getLibraryId()).isEqualTo(library.getId());
	}

	@Test
	void idSurvivesTheArchiveBeingMoved(@TempDir Path tempDir) throws Exception
	{
		Path original = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(original);
		String id = ModelLibrary.openUser(original).getId();

		Path moved = tempDir.resolve("moved.rbxmlib");
		Files.move(original, moved);

		assertThat(ModelLibrary.openUser(moved).getId()).isEqualTo(id);
	}

	@Test
	void forTestingOnAReadOnlyArchiveWithNoLibraryIdFallsBackToPathId(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = userLibraryFile(tempDir);
		RbxmlibArchive.create(libraryFile);
		RbxmlibArchive.setLibraryId(libraryFile, null);

		ModelLibrary library = ModelLibrary.forTesting(libraryFile, false);

		assertThat(library.getId()).isEqualTo(libraryFile.toAbsolutePath().normalize().toString());
	}
}
