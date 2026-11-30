package org.rbxslicer.browser;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.cef.callback.CefQueryCallback;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Reading a model file (tessellating a STEP file can take minutes) must not hold the thread that
 * printer and project commands queue on.
 */
class AppBridgeImportThreadingTest
{
	@Test
	void otherCommandsAreAnsweredWhileAModelIsStillBeingRead() throws Exception
	{
		ProjectCoordinator coordinator = mock(ProjectCoordinator.class);
		ProjectCoordinator.ImportTarget target = new ProjectCoordinator.ImportTarget(null, null);
		when(coordinator.importTarget()).thenReturn(target);

		RbxModel model = mock(RbxModel.class);
		when(model.getOriginalFileName()).thenReturn("part.step");
		when(model.getDisplayName()).thenReturn("Part");
		ModelLibrary library = mock(ModelLibrary.class);
		when(library.findById("model")).thenReturn(Optional.of(model));
		when(library.openModelData("model")).thenReturn(new ByteArrayInputStream(new byte[] { 1 }));
		ModelLibraryManager libraries = mock(ModelLibraryManager.class);
		when(libraries.findLibrary("library")).thenReturn(Optional.of(library));

		CountDownLatch reading = new CountDownLatch(1);
		CountDownLatch finishReading = new CountDownLatch(1);
		ProjectCoordinator.LoadedModel loaded = new ProjectCoordinator.LoadedModel(Path.of("part.step"), List.of(), null);
		when(coordinator.loadModelFile(any())).thenAnswer(i ->
		{
			reading.countDown();
			finishReading.await(30, TimeUnit.SECONDS);
			return loaded;
		});

		AppBridge bridge = new AppBridge(null, null, null, null, null, null, libraries, null, null, null,
				coordinator, null, null, null, null);
		CefQueryCallback importCallback = mock(CefQueryCallback.class);
		CefQueryCallback pasteCallback = mock(CefQueryCallback.class);
		try
		{
			bridge.handleAddLibraryModelToProject(
					new ObjectMapper().readTree("{\"libraryId\":\"library\",\"modelId\":\"model\"}"), importCallback);
			org.assertj.core.api.Assertions.assertThat(reading.await(10, TimeUnit.SECONDS)).isTrue();

			bridge.handlePasteProjectModel(pasteCallback);

			verify(pasteCallback, timeout(10_000)).success(any());
			finishReading.countDown();
			verify(importCallback, timeout(10_000)).success("{}");
			verify(coordinator).addLoadedModel(eq(target), eq(loaded), eq("Part"));
		}
		finally
		{
			finishReading.countDown();
			bridge.dispose();
		}
	}
}
