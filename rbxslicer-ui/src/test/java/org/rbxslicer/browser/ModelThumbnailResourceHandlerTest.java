package org.rbxslicer.browser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests {@link ModelThumbnailResourceHandler#readThumbnail()} directly — no real CEF
 * request/callback needed (Rule TE-2's pattern, same as {@link ModelMeshResourceHandlerTest}).
 */
class ModelThumbnailResourceHandlerTest
{
	private static ModelThumbnailResourceHandler handlerFor(ModelLibraryManager manager, String url)
	{
		return new ModelThumbnailResourceHandler(manager, null, url);
	}

	@Test
	void readsAKnownThumbnail(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary library = openUserLibraryWithOneModel(manager, tempDir);
		RbxModel model = library.getModels().get(0);
		byte[] png = {1, 2, 3, 4};
		library.saveThumbnail(model.getId(), png);

		byte[] bytes = handlerFor(manager, "app://model-thumbnail/" + library.getId() + "/" + model.getId())
			.readThumbnail();

		assertThat(bytes).isEqualTo(png);
	}

	@Test
	void returnsNullWhenNoThumbnailHasBeenSaved(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary library = openUserLibraryWithOneModel(manager, tempDir);
		RbxModel model = library.getModels().get(0);

		assertThat(handlerFor(manager, "app://model-thumbnail/" + library.getId() + "/" + model.getId())
			.readThumbnail()).isNull();
	}

	@Test
	void returnsNullForAMalformedPath() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		assertThat(handlerFor(manager, "app://model-thumbnail/onlyOneSegment").readThumbnail()).isNull();
	}

	@Test
	void returnsNullForAnUnknownLibrary() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		assertThat(handlerFor(manager, "app://model-thumbnail/no-such-library/SAMPLE-CUBE").readThumbnail())
			.isNull();
	}

	@Test
	void returnsNullForAnUnsafeModelIdWithoutEverTouchingTheArchive() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		String libraryId = manager.getBundledLibrary().getId();
		assertThat(handlerFor(manager, "app://model-thumbnail/" + libraryId + "/../../etc/passwd")
			.readThumbnail()).isNull();
	}

	private static ModelLibrary openUserLibraryWithOneModel(ModelLibraryManager manager, Path tempDir) throws Exception
	{
		Path objFile = tempDir.resolve("triangle.obj");
		Files.writeString(objFile, "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");

		Path libraryFile = tempDir.resolve("user.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = manager.openLibrary(libraryFile);
		library.addModel(objFile, "", List.of());
		return library;
	}
}
