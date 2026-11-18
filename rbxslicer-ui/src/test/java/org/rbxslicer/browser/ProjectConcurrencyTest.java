package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.mesh.StlMeshWriter;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSummary;
import org.rbxslicer.workflow.SliceJob;
import org.rbxslicer.workflow.SliceOutcome;
import org.rbxslicer.workflow.SlicePhase;
import org.rbxslicer.workflow.SliceStatus;
import org.rbxslicer.workflow.SliceWorkflow;
import org.rbxslicer.settings.ArrangePreferences;

/**
 * The per-project threading, end to end through a <i>real</i> {@link ProjectManager}, real
 * {@code .rbxproj} archives and the real {@link ProjectCoordinator} — only the printer and the
 * slice workflow are doubles (the workflow blocks on a latch, standing for a long slice). The
 * sibling {@code ProjectCoordinatorTest} proves the same behaviour against a mocked manager; this
 * proves the pieces actually fit together: lazy session loading, the archive locks, and no call
 * ever waiting on another project's thread.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectConcurrencyTest
{
	@Mock private PrinterPanelCoordinator panelCoordinator;
	@Mock private PrinterSubsystem subsystem;
	@Mock private RegisteredPrinter printer;
	@Mock private PrinterState printerState;
	@Mock private SliceWorkflow sliceWorkflow;
	@Mock private MaterialLibraryManager materialLibrary;
	@Mock private PrintingPreferences printingPreferences;
	@Mock private ArrangePreferences arrangePreferences;

	@TempDir Path dir;

	private final RbxProjectFactory factory = new RbxProjectFactory();
	private ProjectManager manager;
	private ProjectCoordinator coordinator;
	private Path stl;

	@BeforeEach
	void setUp() throws IOException
	{
		when(printer.getIdentity()).thenReturn("printer-a");
		ReelState reel0 = mock(ReelState.class);
		when(reel0.getEepromState()).thenReturn(EEPROMState.PROGRAMMED);
		when(reel0.getFilamentId()).thenReturn("pla");
		when(printerState.getReel0()).thenReturn(reel0);
		when(printerState.isExtruderEPresent()).thenReturn(true);
		when(materialLibrary.findById("pla")).thenReturn(Optional.of(mock(org.rbxslicer.material.RbxMaterial.class)));
		HeadState headState = mock(HeadState.class);
		when(headState.getHead()).thenReturn(Optional.of(mock(RbxPrintHead.class)));
		when(printerState.getHead()).thenReturn(headState);
		when(printer.getState()).thenReturn(printerState);
		RbxPrinter definition = mock(RbxPrinter.class);
		when(definition.getPrintVolumeWidthMm()).thenReturn(210);
		when(definition.getPrintVolumeDepthMm()).thenReturn(150);
		when(definition.getPrintVolumeHeightMm()).thenReturn(140);
		when(printer.getDefinition()).thenReturn(Optional.of(definition));
		DiscoveredPrinter discovered = mock(DiscoveredPrinter.class);
		when(discovered.getModel()).thenReturn("RBX01");
		when(printer.getDiscoveredPrinter()).thenReturn(discovered);
		when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));
		when(subsystem.registeredPrinters()).thenReturn(List.of(printer));

		RbxprojReader reader = new RbxprojReader(factory, dir.resolve("tmp"));
		manager = new ProjectManager(factory, reader, new RbxprojWriter(), null);
		coordinator = new ProjectCoordinator(manager, panelCoordinator, subsystem, new PrintProfileLibraryManager(null),
				factory, sliceWorkflow, materialLibrary, printingPreferences, arrangePreferences, reader,
				mock(NotificationCoordinator.class), 4);
		coordinator.setStateSink(json -> {});

		stl = dir.resolve("box.stl");
		StlMeshWriter.writeBinary(new TriangleMesh(box(10f)), stl);
	}

	private static float[] box(float size)
	{
		float[][] c = { { 0, 0, 0 }, { size, 0, 0 }, { size, size, 0 }, { 0, size, 0 },
				{ 0, 0, size }, { size, 0, size }, { size, size, size }, { 0, size, size } };
		int[][] faces = { { 0, 2, 1 }, { 0, 3, 2 }, { 4, 5, 6 }, { 4, 6, 7 }, { 0, 1, 5 }, { 0, 5, 4 },
				{ 1, 2, 6 }, { 1, 6, 5 }, { 2, 3, 7 }, { 2, 7, 6 }, { 3, 0, 4 }, { 3, 4, 7 } };
		float[] out = new float[faces.length * 9];
		int i = 0;
		for (int[] face : faces)
			for (int corner : face)
				for (float v : c[corner])
					out[i++] = v;
		return out;
	}

	/** Creates a saved project with one model; it is left as the printer's active project. */
	private String newProject(String name) throws IOException
	{
		coordinator.createProject(dir.resolve(name + ".rbxproj"), name);
		coordinator.addModelFromFile(stl, "box");
		return manager.getProjectsForPrinter(printer).stream()
				.filter(p -> name.equals(p.getProjectName())).findFirst().orElseThrow().getId();
	}

	private Path pathOf(String id)
	{
		return manager.getAllProjects().stream().filter(p -> p.getId().equals(id)).map(ProjectSummary::getPath).findFirst().orElseThrow();
	}

	@Test
	void slicingTwoProjects_leavesTheOthersFullyEditable_andAReadOfASlicingProjectNeverHangs() throws Exception
	{
		String a = newProject("a");
		String b = newProject("b");
		String c = newProject("c");

		CountDownLatch bothRunning = new CountDownLatch(2);
		CountDownLatch release = new CountDownLatch(1);
		Map<Path, BooleanSupplier> cancelFlags = new ConcurrentHashMap<>();
		Map<Path, IProject> sliced = new ConcurrentHashMap<>();
		when(sliceWorkflow.run(any(), any(), any())).thenAnswer(invocation ->
		{
			SliceJob job = invocation.getArgument(0);
			cancelFlags.put(job.rbxprojPath(), invocation.getArgument(1));
			sliced.put(job.rbxprojPath(), job.project());
			bothRunning.countDown();
			release.await(30, TimeUnit.SECONDS);
			return invocation.<BooleanSupplier>getArgument(1).getAsBoolean()
					? SliceOutcome.cancelled(SlicePhase.SLICE)
					: SliceOutcome.failed(SlicePhase.SLICE, "ran to the end");
		});

		var sliceA = coordinator.slice(a);
		var sliceB = coordinator.slice(b);
		assertThat(bothRunning.await(10, TimeUnit.SECONDS)).as("both slices running at once").isTrue();

		// the workflow was handed copies read from the saved archives, not the live projects
		for (Path path : List.of(pathOf(a), pathOf(b)))
			assertThat(sliced.get(path).getTopLevelModels()).hasSize(1);

		// C: switch to it and keep working while A and B slice
		coordinator.setActiveProject(pathOf(c).toString());
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> coordinator.addModelFromFile(stl, "second box"));
		assertThat(coordinator.projectModelsJson()).hasSize(2);
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> coordinator.setModelScale(1, 2.0));

		// A: it can be shown and read while slicing (not hung behind the slice) but not edited
		coordinator.setActiveProject(pathOf(a).toString());
		assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
		{
			assertThat(coordinator.projectModelsJson()).hasSize(1);
			coordinator.sliceStatusJson();
		});
		assertThatThrownBy(() -> coordinator.removeModel(0)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("being sliced");

		// cancelling A does not cancel B
		coordinator.cancelSlice(a);
		assertThat(cancelFlags.get(pathOf(a)).getAsBoolean()).isTrue();
		assertThat(cancelFlags.get(pathOf(b)).getAsBoolean()).isFalse();

		release.countDown();
		assertThat(sliceA.get(10, TimeUnit.SECONDS).status()).isEqualTo(SliceStatus.CANCELLED);
		assertThat(sliceB.get(10, TimeUnit.SECONDS).status()).isEqualTo(SliceStatus.FAILED);

		// A takes edits again once its slice is over, and its archive is intact for the next reader
		coordinator.removeModel(0);
		assertThat(coordinator.projectModelsJson()).isEmpty();
		IProject reread = new RbxprojReader(factory, dir.resolve("tmp2")).read(pathOf(a));
		assertThat(reread).isNotNull();
		assertThat(reread.getTopLevelModels()).isEmpty();
		IProject rereadC = new RbxprojReader(factory, dir.resolve("tmp2")).read(pathOf(c));
		assertThat(rereadC.getTopLevelModels()).hasSize(2);
	}

	@Test
	void closingAProjectThatIsSlicing_doesNotBlockOrFailTheOtherSlice() throws Exception
	{
		String a = newProject("a");
		String b = newProject("b");
		CountDownLatch bothRunning = new CountDownLatch(2);
		CountDownLatch release = new CountDownLatch(1);
		Map<Path, BooleanSupplier> cancelFlags = new ConcurrentHashMap<>();
		when(sliceWorkflow.run(any(), any(), any())).thenAnswer(invocation ->
		{
			SliceJob job = invocation.getArgument(0);
			cancelFlags.put(job.rbxprojPath(), invocation.getArgument(1));
			bothRunning.countDown();
			release.await(30, TimeUnit.SECONDS);
			return invocation.<BooleanSupplier>getArgument(1).getAsBoolean()
					? SliceOutcome.cancelled(SlicePhase.SLICE)
					: SliceOutcome.failed(SlicePhase.SLICE, "ran to the end");
		});
		var sliceA = coordinator.slice(a);
		var sliceB = coordinator.slice(b);
		assertThat(bothRunning.await(10, TimeUnit.SECONDS)).isTrue();

		Path pathA = pathOf(a);
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> coordinator.closeProject(pathA.toString()));

		assertThat(cancelFlags.get(pathA).getAsBoolean()).as("closing a project cancels its slice").isTrue();
		assertThat(cancelFlags.get(pathOf(b)).getAsBoolean()).as("the other slice is untouched").isFalse();
		release.countDown();
		assertThat(sliceA.get(10, TimeUnit.SECONDS).status()).isEqualTo(SliceStatus.CANCELLED);
		assertThat(sliceB.get(10, TimeUnit.SECONDS).status()).isEqualTo(SliceStatus.FAILED);
		assertThat(coordinator.slicesJson().size()).isZero();
	}
}
