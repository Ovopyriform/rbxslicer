package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Multi-library behaviour of {@link ModelLibraryManager}: the open set, active-library switching,
 * and registry persistence via a fake {@link ModelLibraryRegistryStore}. Per-archive behaviour
 * (add/remove/edit, companion {@code .mtl}, read-only guards) lives in {@link ModelLibraryTest}.
 */
class ModelLibraryManagerTest
{
	/** Number of bundled libraries open by default — main sample library plus the curated
	 *  sunglasses/packing-clips/money-box/cookie-cutter libraries (see {@link ModelLibrary#openAllBundled(java.util.function.Predicate)}). */
	private static final int BUNDLED_COUNT = 5;

	private static Path fixtureCube() throws URISyntaxException
	{
		return Path.of(ModelLibraryManagerTest.class.getResource("/cube.stl").toURI());
	}

	private static RbxModel modelWithId(String id) throws IOException, URISyntaxException
	{
		Path cube = fixtureCube();
		return new RbxModel(id, "cube.stl", "Cube " + id, "", List.of(), "stl",
				Files.size(cube), Instant.now().toString(), null, null, null);
	}

	// --- open set ---

	@Test
	void bundledLibraryIsAlwaysPresentAndFirst()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT);
		assertThat(manager.getLibraries().get(0).getId()).isEqualTo(ModelLibrary.BUNDLED_ID);
		assertThat(manager.getBundledLibrary().getOrigin()).isEqualTo(ModelOrigin.BUNDLED);
	}

	@Test
	void allCuratedBundledLibrariesAreOpenAndReadOnly()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.getBundledLibraries()).extracting(ModelLibrary::getId).containsExactly(
				ModelLibrary.BUNDLED_ID, ModelLibrary.SUNGLASSES_BUNDLED_ID, ModelLibrary.PACKING_CLIPS_BUNDLED_ID,
				ModelLibrary.MONEY_BOX_BUNDLED_ID, ModelLibrary.COOKIE_CUTTER_BUNDLED_ID);
		assertThat(manager.getBundledLibraries()).allSatisfy(library ->
		{
			assertThat(library.getOrigin()).isEqualTo(ModelOrigin.BUNDLED);
			assertThat(library.isWritable()).isFalse();
			assertThat(library.getModels()).isNotEmpty();
		});

		assertThat(manager.findLibrary(ModelLibrary.SUNGLASSES_BUNDLED_ID)).isPresent();
	}

	@Test
	void openLibraryAddsToGetLibraries(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);

		ModelLibrary opened = manager.openLibrary(libraryFile);

		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT + 1);
		assertThat(manager.findLibrary(opened.getId())).contains(opened);
	}

	@Test
	void openLibraryTwiceReturnsSameHandle(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);

		ModelLibrary first = manager.openLibrary(libraryFile);
		ModelLibrary second = manager.openLibrary(libraryFile);

		assertThat(second).isSameAs(first);
		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT + 1);
	}

	@Test
	void openLibraryRejectsMissingFile(@TempDir Path tempDir)
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThatThrownBy(() -> manager.openLibrary(tempDir.resolve("nope.rbxmlib")))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void createLibraryWritesEmptyArchiveAndOpensIt(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve(ModelLibraryManager.DEFAULT_LIBRARY_FILENAME);

		ModelLibrary created = manager.createLibrary(libraryFile);

		assertThat(created.getModels()).isEmpty();
		assertThat(Files.exists(libraryFile)).isTrue();
		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT + 1);
	}

	@Test
	void createLibraryRejectsExistingFile(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);

		assertThatThrownBy(() -> manager.createLibrary(libraryFile))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// --- default user library ---

	@Test
	void bootstrapCreatesDefaultLibraryWhenAbsent(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir, new FakeStore(), null);

		Path defaultLibrary = tempDir.resolve(ModelLibraryManager.DEFAULT_USER_LIBRARY_FILENAME);
		assertThat(Files.exists(defaultLibrary)).isTrue();
		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT + 1);
		assertThat(manager.getActiveLibrary()).isPresent();
		assertThat(manager.getActiveLibrary().get().getDisplayName()).isEqualTo(ModelLibraryManager.DEFAULT_USER_LIBRARY_NAME);

		// addModel now has somewhere to land, instead of throwing IllegalStateException.
		manager.addModel(fixtureCube(), "", List.of());
		assertThat(manager.getActiveLibrary().get().getModels()).hasSize(1);
	}

	@Test
	void bootstrapSkipsWhenTheFileAlreadyExists(@TempDir Path tempDir) throws Exception
	{
		Path defaultLibrary = tempDir.resolve(ModelLibraryManager.DEFAULT_USER_LIBRARY_FILENAME);
		RbxmlibArchive.create(defaultLibrary, ModelLibraryManager.DEFAULT_USER_LIBRARY_NAME, null);
		String libraryIdBefore = RbxmlibArchive.readManifest(defaultLibrary).getLibraryId();

		// An empty store simulates the user having closed the default library previously.
		ModelLibraryManager manager = new ModelLibraryManager(tempDir, new FakeStore(), null);

		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT);
		assertThat(RbxmlibArchive.readManifest(defaultLibrary).getLibraryId()).isEqualTo(libraryIdBefore);
	}

	@Test
	void defaultLibraryIsReopenedFromTheRegistryOnRelaunch(@TempDir Path tempDir) throws Exception
	{
		FakeStore store = new FakeStore();
		new ModelLibraryManager(tempDir, store, null);

		ModelLibraryManager relaunched = new ModelLibraryManager(tempDir, store, null);

		assertThat(relaunched.getLibraries()).hasSize(BUNDLED_COUNT + 1);
		assertThat(relaunched.getActiveLibrary()).isPresent();
		assertThat(relaunched.getActiveLibrary().get().getDisplayName()).isEqualTo(ModelLibraryManager.DEFAULT_USER_LIBRARY_NAME);
	}

	@Test
	void noUserDirectorySkipsBootstrap()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT);
		assertThat(manager.getActiveLibrary()).isEmpty();
	}

	@Test
	void defaultLibraryIsRecreatedAfterItsFileIsDeleted(@TempDir Path tempDir) throws Exception
	{
		FakeStore store = new FakeStore();
		new ModelLibraryManager(tempDir, store, null);
		Files.delete(tempDir.resolve(ModelLibraryManager.DEFAULT_USER_LIBRARY_FILENAME));

		ModelLibraryManager relaunched = new ModelLibraryManager(tempDir, store, null);

		assertThat(Files.exists(tempDir.resolve(ModelLibraryManager.DEFAULT_USER_LIBRARY_FILENAME))).isTrue();
		assertThat(relaunched.getActiveLibrary()).isPresent();
	}

	@Test
	void closeLibraryRemovesFromGetLibraries(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary opened = manager.openLibrary(libraryFile);

		boolean closed = manager.closeLibrary(opened.getId());

		assertThat(closed).isTrue();
		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT);
		assertThat(manager.findLibrary(opened.getId())).isEmpty();
	}

	@Test
	void closeLibraryEjectsABundledLibrary()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.closeLibrary(ModelLibrary.BUNDLED_ID)).isTrue();

		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT - 1);
		assertThat(manager.getBundledLibraries()).hasSize(BUNDLED_COUNT - 1);
		assertThat(manager.findLibrary(ModelLibrary.BUNDLED_ID)).isEmpty();
		assertThat(manager.getBundledLibrary()).isNull();
	}

	@Test
	void closeLibraryOnAnAlreadyEjectedBundledLibraryIsANoOp()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		manager.closeLibrary(ModelLibrary.SUNGLASSES_BUNDLED_ID);

		assertThat(manager.closeLibrary(ModelLibrary.SUNGLASSES_BUNDLED_ID)).isFalse();
	}

	@Test
	void closeLibraryOnABundledLibraryDoesNotTouchTheUserLibraryRegistryOrActiveSelection(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary opened = manager.openLibrary(libraryFile);

		manager.closeLibrary(ModelLibrary.BUNDLED_ID);

		assertThat(manager.getActiveLibrary()).contains(opened);
	}

	@Test
	void closeLibraryOnABundledLibraryPersistsAnEjectedPreference()
	{
		FakeStore store = new FakeStore();
		ModelLibraryManager manager = new ModelLibraryManager(store, null);

		manager.closeLibrary(ModelLibrary.BUNDLED_ID);

		assertThat(store.isBundledLibraryEnabled(ModelLibrary.BUNDLED_ID)).isFalse();
	}

	@Test
	void anEjectedBundledLibraryIsNotReopenedOnTheNextRestart()
	{
		FakeStore store = new FakeStore();
		ModelLibraryManager first = new ModelLibraryManager(store, null);
		first.closeLibrary(ModelLibrary.BUNDLED_ID);

		ModelLibraryManager second = new ModelLibraryManager(store, null);

		assertThat(second.getLibraries()).hasSize(BUNDLED_COUNT - 1);
		assertThat(second.findLibrary(ModelLibrary.BUNDLED_ID)).isEmpty();
	}

	@Test
	void aBundledLibraryLoadsByDefaultWhenNoPreferenceIsPersisted()
	{
		FakeStore store = new FakeStore();

		ModelLibraryManager manager = new ModelLibraryManager(store, null);

		assertThat(manager.getLibraries()).hasSize(BUNDLED_COUNT);
	}

	@Test
	void closeLibraryDoesNotDeleteFileOnDisk(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary opened = manager.openLibrary(libraryFile);

		manager.closeLibrary(opened.getId());

		assertThat(Files.exists(libraryFile)).isTrue();
	}

	@Test
	void getLibrariesReportsOrigins(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		manager.openLibrary(libraryFile);

		List<ModelOrigin> origins = manager.getLibraries().stream().map(ModelLibrary::getOrigin).toList();
		assertThat(origins.subList(0, BUNDLED_COUNT)).containsOnly(ModelOrigin.BUNDLED);
		assertThat(origins.get(BUNDLED_COUNT)).isEqualTo(ModelOrigin.USER);
	}

	// --- active library ---

	@Test
	void setActiveLibrarySwitchesAddTarget(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path fileA = tempDir.resolve("a.rbxmlib");
		Path fileB = tempDir.resolve("b.rbxmlib");
		RbxmlibArchive.create(fileA);
		RbxmlibArchive.create(fileB);
		ModelLibrary a = manager.openLibrary(fileA);
		ModelLibrary b = manager.openLibrary(fileB);

		// a opened first, so it's active by default
		manager.addModel(fixtureCube(), "In A", List.of());
		assertThat(manager.setActiveLibrary(b.getId())).isTrue();
		manager.addModel(fixtureCube(), "In B", List.of());

		assertThat(a.getModels()).hasSize(1);
		assertThat(b.getModels()).hasSize(1);
		assertThat(a.getModels().get(0).getDescription()).isEqualTo("In A");
		assertThat(b.getModels().get(0).getDescription()).isEqualTo("In B");
	}

	@Test
	void setActiveLibraryRejectsBundled()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.setActiveLibrary(ModelLibrary.BUNDLED_ID)).isFalse();
	}

	@Test
	void setActiveLibraryRejectsUnknownId()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.setActiveLibrary("no-such-library")).isFalse();
	}

	@Test
	void closeActiveLibraryFallsBackToAnotherOpenLibrary(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path fileA = tempDir.resolve("a.rbxmlib");
		Path fileB = tempDir.resolve("b.rbxmlib");
		RbxmlibArchive.create(fileA);
		RbxmlibArchive.create(fileB);
		ModelLibrary a = manager.openLibrary(fileA);
		ModelLibrary b = manager.openLibrary(fileB);
		assertThat(manager.getActiveLibrary()).contains(a);

		manager.closeLibrary(a.getId());

		assertThat(manager.getActiveLibrary()).contains(b);
	}

	@Test
	void closeLastLibraryLeavesActiveEmptyAndAddThrows(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path fileA = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(fileA);
		ModelLibrary a = manager.openLibrary(fileA);

		manager.closeLibrary(a.getId());

		assertThat(manager.getActiveLibrary()).isEmpty();
		assertThatThrownBy(() -> manager.addModel(fixtureCube(), "", List.of()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void nullStoreDisablesPersistenceAndAddModelWithNoLibraryThrows()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThatThrownBy(() -> manager.addModel(fixtureCube(), "", List.of()))
				.isInstanceOf(IllegalStateException.class);
	}

	// --- id qualification per library ---

	@Test
	void findByIdIsQualifiedPerLibrary(@TempDir Path tempDir) throws Exception
	{
		Path fileA = tempDir.resolve("a.rbxmlib");
		Path fileB = tempDir.resolve("b.rbxmlib");
		RbxmlibArchive.create(fileA);
		RbxmlibArchive.create(fileB);
		// Deliberately force the same model id into two different archives — minted ids are
		// random, so a real collision has to be constructed by hand via the archive layer.
		RbxmlibArchive.addModel(fileA, modelWithId("M_COLLIDE"), fixtureCube());
		RbxmlibArchive.addModel(fileB, modelWithId("M_COLLIDE"), fixtureCube());

		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary a = manager.openLibrary(fileA);
		ModelLibrary b = manager.openLibrary(fileB);

		assertThat(manager.findById(a.getId(), "M_COLLIDE")).isPresent();
		assertThat(manager.findById(b.getId(), "M_COLLIDE")).isPresent();
		assertThat(a.openModelData("M_COLLIDE")).isNotNull();
		assertThat(b.openModelData("M_COLLIDE")).isNotNull();
	}

	@Test
	void findByIdUnknownLibraryIsEmpty()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.findById("no-such-library", "SAMPLE-CUBE")).isEmpty();
	}

	// --- persistence ---

	@Test
	void restoreReopensPersistedLibraries(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		FakeStore store = new FakeStore();
		ModelLibraryManager first = new ModelLibraryManager(store, null);
		String openedId = first.openLibrary(libraryFile).getId();

		ModelLibraryManager second = new ModelLibraryManager(store, null);

		assertThat(second.getLibraries()).hasSize(BUNDLED_COUNT + 1);
		assertThat(second.findLibrary(openedId)).isPresent();
	}

	@Test
	void idSurvivesTheArchiveBeingMovedAcrossARelaunch(@TempDir Path tempDir) throws Exception
	{
		Path original = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(original);
		FakeStore store = new FakeStore();
		ModelLibrary opened = new ModelLibraryManager(store, null).openLibrary(original);
		String id = opened.getId();

		Path moved = tempDir.resolve("moved.rbxmlib");
		Files.move(original, moved);
		// simulate the user reopening the moved file after a relaunch that dropped the stale entry
		ModelLibraryManager relaunched = new ModelLibraryManager(store, null);
		assertThat(relaunched.getLibraries()).hasSize(BUNDLED_COUNT); // the stale path entry was dropped

		ModelLibrary reopened = relaunched.openLibrary(moved);

		assertThat(reopened.getId()).isEqualTo(id);
	}

	@Test
	void openingACopiedArchiveReMintsAFreshIdOnCollision(@TempDir Path tempDir) throws Exception
	{
		Path original = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(original);
		Path copy = tempDir.resolve("a-copy.rbxmlib");
		Files.copy(original, copy); // carries the same libraryId as `original`

		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary first = manager.openLibrary(original);
		ModelLibrary second = manager.openLibrary(copy);

		assertThat(second.getId()).isNotEqualTo(first.getId());
		assertThat(manager.getLibraries()).extracting(ModelLibrary::getId).doesNotHaveDuplicates();
	}

	@Test
	void restoreDropsLibraryWhoseFileIsGone(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		FakeStore store = new FakeStore();
		new ModelLibraryManager(store, null).openLibrary(libraryFile);
		Files.delete(libraryFile);

		ModelLibraryManager reopened = new ModelLibraryManager(store, null);

		assertThat(reopened.getLibraries()).hasSize(BUNDLED_COUNT);
		assertThat(store.refs).isEmpty();
	}

	@Test
	void restoreRestoresActiveLibrarySelection(@TempDir Path tempDir) throws Exception
	{
		Path fileA = tempDir.resolve("a.rbxmlib");
		Path fileB = tempDir.resolve("b.rbxmlib");
		RbxmlibArchive.create(fileA);
		RbxmlibArchive.create(fileB);
		FakeStore store = new FakeStore();
		ModelLibraryManager first = new ModelLibraryManager(store, null);
		first.openLibrary(fileA);
		ModelLibrary b = first.openLibrary(fileB);
		first.setActiveLibrary(b.getId());

		ModelLibraryManager second = new ModelLibraryManager(store, null);

		assertThat(second.getActiveLibrary().map(ModelLibrary::getId)).contains(b.getId());
	}

	@Test
	void restoreFallsBackWhenActiveLibraryFileIsGone(@TempDir Path tempDir) throws Exception
	{
		Path fileA = tempDir.resolve("a.rbxmlib");
		Path fileB = tempDir.resolve("b.rbxmlib");
		RbxmlibArchive.create(fileA);
		RbxmlibArchive.create(fileB);
		FakeStore store = new FakeStore();
		ModelLibraryManager first = new ModelLibraryManager(store, null);
		first.openLibrary(fileA);
		ModelLibrary b = first.openLibrary(fileB);
		first.setActiveLibrary(b.getId());
		Files.delete(fileB);

		ModelLibraryManager second = new ModelLibraryManager(store, null);

		assertThat(second.getActiveLibrary()).isPresent();
		assertThat(second.getActiveLibrary().orElseThrow().getId()).isNotEqualTo(b.getId());
	}

	// --- favourites ---

	@Test
	void setFavouriteMarksAKnownModelFavourited(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary library = manager.openLibrary(libraryFile);
		RbxModel model = library.addModel(fixtureCube(), "", List.of());

		boolean changed = manager.setFavourite(library.getId(), model.getId(), true);

		assertThat(changed).isTrue();
		assertThat(manager.isFavourite(library.getId(), model.getId())).isTrue();
		assertThat(manager.getFavourites()).containsExactly(new FavouriteRef(library.getId(), model.getId()));
		assertThat(manager.getFavouriteModels()).extracting(RbxModel::getId).containsExactly(model.getId());
	}

	@Test
	void setFavouriteRejectsAnUnknownModel()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		boolean changed = manager.setFavourite(ModelLibrary.BUNDLED_ID, "NO-SUCH-MODEL", true);

		assertThat(changed).isFalse();
		assertThat(manager.isFavourite(ModelLibrary.BUNDLED_ID, "NO-SUCH-MODEL")).isFalse();
	}

	@Test
	void setFavouriteFalseUnfavourites()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		manager.setFavourite(ModelLibrary.BUNDLED_ID, "SAMPLE-CUBE", true);

		boolean changed = manager.setFavourite(ModelLibrary.BUNDLED_ID, "SAMPLE-CUBE", false);

		assertThat(changed).isTrue();
		assertThat(manager.isFavourite(ModelLibrary.BUNDLED_ID, "SAMPLE-CUBE")).isFalse();
	}

	@Test
	void setFavouriteIsANoOpWhenStateAlreadyMatches()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		assertThat(manager.setFavourite(ModelLibrary.BUNDLED_ID, "SAMPLE-CUBE", false)).isFalse();
	}

	@Test
	void favouriteSurvivesLibraryCloseAndReopen(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		FakeFavouritesStore favouritesStore = new FakeFavouritesStore();
		ModelLibraryManager manager = new ModelLibraryManager(null, favouritesStore);
		ModelLibrary library = manager.openLibrary(libraryFile);
		RbxModel model = library.addModel(fixtureCube(), "", List.of());
		manager.setFavourite(library.getId(), model.getId(), true);

		manager.closeLibrary(library.getId());
		manager.openLibrary(libraryFile);

		assertThat(manager.isFavourite(library.getId(), model.getId())).isTrue();
	}

	@Test
	void favouritePrunedWhenItsLibraryFileIsGoneAtRestore(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		FakeStore store = new FakeStore();
		FakeFavouritesStore favouritesStore = new FakeFavouritesStore();
		ModelLibraryManager first = new ModelLibraryManager(store, favouritesStore);
		ModelLibrary library = first.openLibrary(libraryFile);
		RbxModel model = library.addModel(fixtureCube(), "", List.of());
		first.setFavourite(library.getId(), model.getId(), true);
		Files.delete(libraryFile);

		ModelLibraryManager second = new ModelLibraryManager(store, favouritesStore);

		assertThat(second.getFavourites()).isEmpty();
		assertThat(favouritesStore.refs).isEmpty();
	}

	/** In-memory {@link ModelLibraryRegistryStore}, so manager tests never touch real {@link java.util.prefs.Preferences}. */
	private static final class FakeStore implements ModelLibraryRegistryStore
	{
		private List<PersistedLibraryRef> refs = new ArrayList<>();
		private String activeLibraryId;
		private final java.util.Set<String> disabledBundledIds = new java.util.HashSet<>();

		@Override
		public List<PersistedLibraryRef> load()
		{
			return List.copyOf(refs);
		}

		@Override
		public void save(List<PersistedLibraryRef> refs)
		{
			this.refs = new ArrayList<>(refs);
		}

		@Override
		public String loadActiveLibraryId()
		{
			return activeLibraryId;
		}

		@Override
		public void saveActiveLibraryId(String libraryId)
		{
			this.activeLibraryId = libraryId;
		}

		@Override
		public boolean isBundledLibraryEnabled(String bundledId)
		{
			return !disabledBundledIds.contains(bundledId);
		}

		@Override
		public void setBundledLibraryEnabled(String bundledId, boolean enabled)
		{
			if (enabled)
				disabledBundledIds.remove(bundledId);
			else
				disabledBundledIds.add(bundledId);
		}
	}

	/** In-memory {@link ModelFavouritesStore}, so manager tests never touch real {@link java.util.prefs.Preferences}. */
	private static final class FakeFavouritesStore implements ModelFavouritesStore
	{
		private List<FavouriteRef> refs = new ArrayList<>();

		@Override
		public List<FavouriteRef> load()
		{
			return List.copyOf(refs);
		}

		@Override
		public void save(List<FavouriteRef> refs)
		{
			this.refs = new ArrayList<>(refs);
		}
	}
}
