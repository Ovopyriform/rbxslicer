package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModelLibraryManagerTest
{
	private static Path fixtureCube() throws URISyntaxException
	{
		return Path.of(ModelLibraryManagerTest.class.getResource("/cube.stl").toURI());
	}

	@Test
	void loadsBundledSampleSet()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.getModels()).hasSize(16);
	}

	@Test
	void bundledSamplesClassifyAsBundledAndCarryCategory()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		RbxModel cube = manager.findById("SAMPLE-CUBE").orElseThrow();

		assertThat(manager.classify("SAMPLE-CUBE")).isEqualTo(ModelOrigin.BUNDLED);
		assertThat(cube.getCategories()).containsExactly(ModelLibraryManager.BUNDLED_CATEGORY);
		assertThat(manager.findEntryById("SAMPLE-CUBE").orElseThrow().isMutable()).isFalse();
		assertThat(manager.findEntryById("SAMPLE-CUBE").orElseThrow().isDeletable()).isFalse();
	}

	@Test
	void addModelRoundTripsThroughUserDirectory(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);

		RbxModel added = manager.addModel(fixtureCube(), "My cube", List.of("Prototype"));

		assertThat(manager.getModels()).hasSize(17);
		assertThat(manager.classify(added.getId())).isEqualTo(ModelOrigin.USER);
		assertThat(added.getOriginalFileName()).isEqualTo("cube.stl");
		assertThat(added.getFormat()).isEqualTo("stl");
		assertThat(added.getDescription()).isEqualTo("My cube");
		assertThat(added.getCategories()).containsExactly("Prototype");

		ModelLibraryManager reloaded = new ModelLibraryManager(tempDir);
		Optional<RbxModel> found = reloaded.findById(added.getId());
		assertThat(found).isPresent();
		assertThat(found.get().getDescription()).isEqualTo("My cube");
	}

	@Test
	void removeModelDeletesUserModel(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);
		RbxModel added = manager.addModel(fixtureCube(), "", List.of());

		boolean removed = manager.removeModel(added.getId());

		assertThat(removed).isTrue();
		assertThat(manager.getModels()).hasSize(16);
		assertThat(manager.findById(added.getId())).isEmpty();
	}

	@Test
	void removeModelCannotDeleteBundledSample(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);

		boolean removed = manager.removeModel("SAMPLE-CUBE");

		assertThat(removed).isFalse();
		assertThat(manager.getModels()).hasSize(16);
	}

	@Test
	void removeModelReturnsFalseWhenAbsent(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);

		assertThat(manager.removeModel("NO-SUCH-ID")).isFalse();
	}

	@Test
	void updateMetadataEditsUserModelInPlace(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);
		RbxModel added = manager.addModel(fixtureCube(), "Original", List.of());

		RbxModel updated = manager.updateMetadata(added.getId(), "New Name", "New description", List.of("Custom"));

		assertThat(updated.getDisplayName()).isEqualTo("New Name");
		assertThat(manager.findById(added.getId()).orElseThrow().getDescription()).isEqualTo("New description");
		assertThat(manager.findById(added.getId()).orElseThrow().getCategories()).containsExactly("Custom");
	}

	@Test
	void updateMetadataCannotEditBundledSample(@TempDir Path tempDir)
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);

		assertThatThrownBy(() -> manager.updateMetadata("SAMPLE-CUBE", "x", "x", List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void openModelDataReadsBundledSampleBytes() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		byte[] data;
		try (var in = manager.openModelData("SAMPLE-CUBE"))
		{
			data = in.readAllBytes();
		}

		assertThat(data).isNotEmpty();
	}

	@Test
	void openModelDataReadsUserModelBytes(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);
		RbxModel added = manager.addModel(fixtureCube(), "", List.of());

		byte[] data;
		try (var in = manager.openModelData(added.getId()))
		{
			data = in.readAllBytes();
		}

		assertThat(data).isEqualTo(java.nio.file.Files.readAllBytes(fixtureCube()));
	}

	@Test
	void openThumbnailIsEmptyWhenNoneGenerated() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThat(manager.openThumbnail("SAMPLE-CUBE")).isEmpty();
	}

	@Test
	void addWithoutUserDirThrows()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThatThrownBy(() -> manager.addModel(fixtureCube(), "", List.of()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void removeWithoutUserDirThrows()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThatThrownBy(() -> manager.removeModel("SAMPLE-CUBE"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void updateMetadataWithoutUserDirThrows()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null);

		assertThatThrownBy(() -> manager.updateMetadata("SAMPLE-CUBE", "x", "x", List.of()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void reloadPicksUpExternalChanges(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);
		ModelLibraryManager writer = new ModelLibraryManager(tempDir);
		writer.addModel(fixtureCube(), "External add", List.of());

		assertThat(manager.getModels()).hasSize(16);
		manager.reload();

		assertThat(manager.getModels()).hasSize(17);
	}

	@Test
	void getEntriesReportsOrigins(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(tempDir);
		manager.addModel(fixtureCube(), "", List.of());

		var entries = manager.getEntries();

		assertThat(entries).hasSize(17);
		assertThat(entries.stream().filter(e -> e.getOrigin() == ModelOrigin.BUNDLED).count()).isEqualTo(16);
		assertThat(entries.stream().filter(e -> e.getOrigin() == ModelOrigin.USER).count()).isEqualTo(1);
	}
}
