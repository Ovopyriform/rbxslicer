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
	private static Path fixtureCube() throws URISyntaxException
	{
		return Path.of(ModelLibraryManagerTest.class.getResource("/cube.stl").toURI());
	}

	private static RbxModel modelWithId(String id) throws IOException, URISyntaxException
	{
		Path cube = fixtureCube();
		return new RbxModel(id, "cube.stl", "Cube " + id, "", List.of(), "stl",
				Files.size(cube), Instant.now().toString(), null, null);
	}

	// --- open set ---

	@Test
	void bundledLibraryIsAlwaysPresentAndFirst()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.getLibraries()).hasSize(1);
		assertThat(manager.getLibraries().get(0).getId()).isEqualTo(ModelLibrary.BUNDLED_ID);
		assertThat(manager.getBundledLibrary().getOrigin()).isEqualTo(ModelOrigin.BUNDLED);
	}

	@Test
	void openLibraryAddsToGetLibraries(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);

		ModelLibrary opened = manager.openLibrary(libraryFile);

		assertThat(manager.getLibraries()).hasSize(2);
		assertThat(manager.findLibrary(opened.getId())).contains(opened);
	}

	@Test
	void openLibraryTwiceReturnsSameHandle(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);

		ModelLibrary first = manager.openLibrary(libraryFile);
		ModelLibrary second = manager.openLibrary(libraryFile);

		assertThat(second).isSameAs(first);
		assertThat(manager.getLibraries()).hasSize(2);
	}

	@Test
	void openLibraryRejectsMissingFile(@TempDir Path tempDir)
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThatThrownBy(() -> manager.openLibrary(tempDir.resolve("nope.rbxmlib")))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void createLibraryWritesEmptyArchiveAndOpensIt(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve(ModelLibraryManager.DEFAULT_LIBRARY_FILENAME);

		ModelLibrary created = manager.createLibrary(libraryFile);

		assertThat(created.getModels()).isEmpty();
		assertThat(Files.exists(libraryFile)).isTrue();
		assertThat(manager.getLibraries()).hasSize(2);
	}

	@Test
	void createLibraryRejectsExistingFile(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);

		assertThatThrownBy(() -> manager.createLibrary(libraryFile))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void closeLibraryRemovesFromGetLibraries(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary opened = manager.openLibrary(libraryFile);

		boolean closed = manager.closeLibrary(opened.getId());

		assertThat(closed).isTrue();
		assertThat(manager.getLibraries()).hasSize(1);
		assertThat(manager.findLibrary(opened.getId())).isEmpty();
	}

	@Test
	void closeLibraryCannotCloseBundled()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.closeLibrary(ModelLibrary.BUNDLED_ID)).isFalse();
		assertThat(manager.getLibraries()).hasSize(1);
	}

	@Test
	void closeLibraryDoesNotDeleteFileOnDisk(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary opened = manager.openLibrary(libraryFile);

		manager.closeLibrary(opened.getId());

		assertThat(Files.exists(libraryFile)).isTrue();
	}

	@Test
	void getLibrariesReportsOrigins(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		manager.openLibrary(libraryFile);

		assertThat(manager.getLibraries()).extracting(ModelLibrary::getOrigin)
				.containsExactly(ModelOrigin.BUNDLED, ModelOrigin.USER);
	}

	// --- active library ---

	@Test
	void setActiveLibrarySwitchesAddTarget(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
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
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.setActiveLibrary(ModelLibrary.BUNDLED_ID)).isFalse();
	}

	@Test
	void setActiveLibraryRejectsUnknownId()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.setActiveLibrary("no-such-library")).isFalse();
	}

	@Test
	void closeActiveLibraryFallsBackToAnotherOpenLibrary(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);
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
		ModelLibraryManager manager = new ModelLibraryManager(null);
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
		ModelLibraryManager manager = new ModelLibraryManager(null);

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

		ModelLibraryManager manager = new ModelLibraryManager(null);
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
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.findById("no-such-library", "SAMPLE-CUBE")).isEmpty();
	}

	// --- persistence ---

	@Test
	void restoreReopensPersistedLibraries(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		FakeStore store = new FakeStore();
		ModelLibraryManager first = new ModelLibraryManager(store);
		first.openLibrary(libraryFile);

		ModelLibraryManager second = new ModelLibraryManager(store);

		assertThat(second.getLibraries()).hasSize(2);
		assertThat(second.findLibrary(libraryFile.toAbsolutePath().normalize().toString())).isPresent();
	}

	@Test
	void restoreDropsLibraryWhoseFileIsGone(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("a.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		FakeStore store = new FakeStore();
		new ModelLibraryManager(store).openLibrary(libraryFile);
		Files.delete(libraryFile);

		ModelLibraryManager reopened = new ModelLibraryManager(store);

		assertThat(reopened.getLibraries()).hasSize(1);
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
		ModelLibraryManager first = new ModelLibraryManager(store);
		first.openLibrary(fileA);
		ModelLibrary b = first.openLibrary(fileB);
		first.setActiveLibrary(b.getId());

		ModelLibraryManager second = new ModelLibraryManager(store);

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
		ModelLibraryManager first = new ModelLibraryManager(store);
		first.openLibrary(fileA);
		ModelLibrary b = first.openLibrary(fileB);
		first.setActiveLibrary(b.getId());
		Files.delete(fileB);

		ModelLibraryManager second = new ModelLibraryManager(store);

		assertThat(second.getActiveLibrary()).isPresent();
		assertThat(second.getActiveLibrary().orElseThrow().getId()).isNotEqualTo(b.getId());
	}

	/** In-memory {@link ModelLibraryRegistryStore}, so manager tests never touch real {@link java.util.prefs.Preferences}. */
	private static final class FakeStore implements ModelLibraryRegistryStore
	{
		private List<PersistedLibraryRef> refs = new ArrayList<>();
		private String activeLibraryPath;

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
		public String loadActiveLibraryPath()
		{
			return activeLibraryPath;
		}

		@Override
		public void saveActiveLibraryPath(String path)
		{
			this.activeLibraryPath = path;
		}
	}
}
