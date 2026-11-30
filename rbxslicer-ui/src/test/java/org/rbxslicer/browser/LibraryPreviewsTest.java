package org.rbxslicer.browser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;

import static org.assertj.core.api.Assertions.assertThat;

/** A STEP library model is shown from a stored STL, made in the background. */
class LibraryPreviewsTest
{
	private static final int BOX_BYTES = 12 * 9 * Float.BYTES;

	/** Background tessellations, run when the test says so. */
	private final Queue<Runnable> background = new ArrayDeque<>();

	@TempDir
	Path tempDir;

	private ModelLibraryManager manager;
	private ModelLibrary library;
	private LibraryPreviews previews;

	@BeforeEach
	void openALibrary() throws Exception
	{
		FakeStep2MeshMain.install(tempDir);
		manager = new ModelLibraryManager(null, null);
		Path file = tempDir.resolve("user.rbxmlib");
		RbxmlibArchive.create(file);
		library = manager.openLibrary(file);
		previews = new LibraryPreviews(manager, Runnable::run, background::add);
	}

	@AfterEach
	void restoreTheHelper()
	{
		FakeStep2MeshMain.uninstall();
	}

	private RbxModel add(String name, String content) throws IOException
	{
		return library.addModel(Files.writeString(tempDir.resolve(name), content), "", List.of());
	}

	private ModelMeshResourceHandler ask(RbxModel model)
	{
		return new ModelMeshResourceHandler(manager, null,
				"app://model-mesh/" + library.getId() + "/" + model.getId(), previews);
	}

	private void runBackground()
	{
		while (!background.isEmpty())
			background.remove().run();
	}

	@Test
	void anImportedStepModelIsShownFromItsStoredPreviewWithoutTessellatingAgain() throws Exception
	{
		for (String name : List.of("box.step", "box.stp"))
		{
			FakeStep2MeshMain.install(tempDir);
			RbxModel model = add(name, "part - 0\n");
			previews.generate(library.getId(), model.getId());
			runBackground();
			FakeStep2MeshMain.uninstall();
			System.setProperty("rbxslicer.step2mesh.executable", tempDir.resolve("gone").toString());

			assertThat(ask(model).readMesh()).as(name).hasSize(BOX_BYTES);
			assertThat(background).isEmpty();
		}
	}

	@Test
	void thePreviewSurvivesReopeningTheLibrary() throws Exception
	{
		RbxModel model = add("box.step", "part - 0\n");
		previews.generate(library.getId(), model.getId());
		runBackground();

		assertThat(new ModelLibraryManager(null, null).openLibrary(library.getPath()).openPreview(model.getId())).isPresent();
	}

	@Test
	void aPreviewStillBeingMadeIsReportedPendingAndStartedOnce() throws Exception
	{
		RbxModel model = add("box.step", "part - 0\n");
		previews.generate(library.getId(), model.getId());

		ModelMeshResourceHandler early = ask(model);
		assertThat(early.readMesh()).isNull();
		assertThat(early.isPending()).isTrue();
		assertThat(background).hasSize(1);

		runBackground();
		assertThat(ask(model).readMesh()).hasSize(BOX_BYTES);
	}

	@Test
	void aModelWithNoPreviewGetsOneWhenFirstLookedAt() throws Exception
	{
		RbxModel model = add("box.step", "part - 0\n"); // imported before previews were kept

		ModelMeshResourceHandler first = ask(model);
		assertThat(first.readMesh()).isNull();
		assertThat(first.isPending()).isTrue();
		runBackground();

		assertThat(ask(model).readMesh()).hasSize(BOX_BYTES);
	}

	@Test
	void aFailureEndsTheWaitAndALaterLookTriesAgain() throws Exception
	{
		RbxModel model = add("bad.step", "fail broken surfaces\n");
		previews.generate(library.getId(), model.getId());
		runBackground();

		ModelMeshResourceHandler after = ask(model);
		assertThat(after.readMesh()).isNull();
		assertThat(after.isPending()).isFalse();
		assertThat(background).isEmpty();

		ModelMeshResourceHandler later = ask(model);
		later.readMesh();
		assertThat(later.isPending()).isTrue();
	}

	@Test
	void aModelRemovedMeanwhileIsLeftAlone() throws Exception
	{
		RbxModel model = add("box.step", "part - 0\n");
		previews.generate(library.getId(), model.getId());
		library.removeModel(model.getId());

		runBackground();

		assertThat(library.getModels()).isEmpty();
		assertThat(RbxmlibArchive.readPreview(library.getPath(), model.getId())).isEmpty();
	}

	@Test
	void otherFormatsNeedNoPreview() throws Exception
	{
		RbxModel model = add("triangle.obj", "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");

		previews.generate(library.getId(), model.getId());

		assertThat(background).isEmpty();
	}
}
