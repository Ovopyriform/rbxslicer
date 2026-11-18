package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.mesh.StlMeshReader;
import org.rbxslicer.mesh.StlMeshWriter;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSession;
import org.rbxslicer.project.manager.ProjectSummary;
import org.rbxslicer.settings.ArrangePreferences;
import org.rbxslicer.workflow.SliceWorkflow;

/**
 * {@link ProjectCoordinator}'s undo/redo against real {@code RbxProject}s saved through a real
 * {@code RbxprojWriter}: every model-tree edit is one step, the project's tree comes back exactly
 * as it was (transforms, extruders, names, locks, group membership and order), and what is saved
 * to the archive matches. Each test compares a textual signature of the whole tree rather than
 * individual fields, so a field a snapshot forgot to restore shows up as a difference.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectCoordinatorUndoTest
{
	@Mock private ProjectManager projectManager;
	@Mock private PrinterPanelCoordinator panelCoordinator;
	@Mock private PrinterSubsystem subsystem;
	@Mock private RegisteredPrinter printer;
	@Mock private PrinterState printerState;
	@Mock private SliceWorkflow sliceWorkflow;
	@Mock private MaterialLibraryManager materialLibrary;
	@Mock private PrintingPreferences printingPreferences;
	@Mock private ArrangePreferences arrangePreferences;
	@Mock private IProjectReader projectReader;

	private final RbxProjectFactory factory = new RbxProjectFactory();
	private ProjectCoordinator coordinator;
	private IProject project;
	private Path projectPath;
	private Path dir;

	/** One real session (so one real project thread) per project the test makes active. */
	private final Map<IProject, ProjectSession> sessions = new IdentityHashMap<>();

	private ProjectSession sessionOf(IProject p)
	{
		return sessions.computeIfAbsent(p, key ->
				new ProjectSession(new ProjectSummary("printer-a", key.getProjectPath(), "name", null), key));
	}

	private void activate(IProject p)
	{
		when(projectManager.getActiveSession(printer)).thenReturn(sessionOf(p));
	}

	@BeforeEach
	void setUp(@TempDir Path tempDir) throws IOException
	{
		dir = tempDir;
		projectPath = dir.resolve("p.rbxproj");
		project = newProject(projectPath);

		ReelState reel0 = mock(ReelState.class);
		when(reel0.getEepromState()).thenReturn(EEPROMState.PROGRAMMED);
		when(printerState.getReel0()).thenReturn(reel0);
		when(printer.getState()).thenReturn(printerState);
		when(printerState.getHead()).thenReturn(new HeadState(EEPROMState.NOT_PRESENT, null, null, false, null));
		when(printer.getIdentity()).thenReturn("printer-a");
		RbxPrinter definition = mock(RbxPrinter.class);
		when(definition.getPrintVolumeWidthMm()).thenReturn(210);
		when(definition.getPrintVolumeDepthMm()).thenReturn(150);
		when(definition.getPrintVolumeHeightMm()).thenReturn(140);
		when(printer.getDefinition()).thenReturn(Optional.of(definition));
		when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));
		activate(project);
		doAnswer(i -> {
			ProjectSession session = i.getArgument(0);
			session.run(p -> {
				try
				{
					new RbxprojWriter().write(p, p.getProjectPath());
				}
				catch (IOException e)
				{
					throw new java.io.UncheckedIOException(e);
				}
			});
			return null;
		}).when(projectManager).saveProject(any());

		coordinator = new ProjectCoordinator(projectManager, panelCoordinator, subsystem,
				new PrintProfileLibraryManager(null), factory, sliceWorkflow, materialLibrary, printingPreferences,
				arrangePreferences, projectReader, mock(NotificationCoordinator.class));
		coordinator.setStateSink(json -> {});
	}

	private IProject newProject(Path path)
	{
		IProject p = factory.create();
		p.setProjectName("p");
		p.setPrinterModelId("RBX01");
		p.setProjectPath(path);
		return p;
	}

	/** A closed 12-triangle box from {@code (ox, 0, 0)}, {@code size} on every side. */
	private static float[] box(float ox, float size)
	{
		float x0 = ox, x1 = ox + size, y0 = 0, y1 = size, z0 = 0, z1 = size;
		float[][] c = { { x0, y0, z0 }, { x1, y0, z0 }, { x1, y1, z0 }, { x0, y1, z0 },
				{ x0, y0, z1 }, { x1, y0, z1 }, { x1, y1, z1 }, { x0, y1, z1 } };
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

	private int cubes;

	/** Adds one single-piece cube to the active project and returns its top-level index. */
	private int addCube() throws IOException
	{
		Path file = dir.resolve("cube" + (++cubes) + ".stl");
		StlMeshWriter.writeBinary(new TriangleMesh(box(0, 10)), file);
		return coordinator.addModelFromFile(file, "Cube " + cubes);
	}

	/** Everything an edit can change about a tree, as text. */
	private static String signature(IProject p)
	{
		return p.getTopLevelModels().stream().map(ProjectCoordinatorUndoTest::signature).collect(Collectors.joining(" ; "));
	}

	private static String signature(IProjectModel n)
	{
		var t = n.getTransform();
		return String.format("%s{pos=%.3f,%.3f,%.3f scale=%.3f,%.3f,%.3f rot=%.3f,%.3f,%.3f ext=%d origin=%s locked=%b}[%s]",
				n.getModelName(), t.x, t.y, t.z, t.xScale, t.yScale, t.zScale, t.rotationTurn, t.rotationLean,
				t.rotationTwist, n.getExtruder(), n.getGroupOrigin(), n.isLocked(),
				n.getChildren().stream().map(ProjectCoordinatorUndoTest::signature).collect(Collectors.joining(", ")));
	}

	private String now()
	{
		return signature(project);
	}

	private boolean canUndo()
	{
		return coordinator.projectUndoJson().path("canUndo").asBoolean();
	}

	private boolean canRedo()
	{
		return coordinator.projectUndoJson().path("canRedo").asBoolean();
	}

	/** Runs {@code edit}, then checks that undo brings back exactly the tree from before it and redo exactly the tree after it. */
	private void assertEditIsOneUndoableStep(Runnable edit)
	{
		String before = now();
		edit.run();
		String after = now();
		assertThat(after).as("the edit changed something").isNotEqualTo(before);

		assertThat(coordinator.undo()).isTrue();
		assertThat(now()).as("after undo").isEqualTo(before);

		assertThat(coordinator.redo()).isTrue();
		assertThat(now()).as("after redo").isEqualTo(after);
	}

	@Test
	void everyKindOfModelTreeEditIsOneUndoableStep() throws IOException
	{
		addCube();
		addCube();
		addCube();

		assertEditIsOneUndoableStep(() -> coordinator.setModelPlacement(0, 60, 40, 0, 30, 0, 0));
		assertEditIsOneUndoableStep(() -> coordinator.setModelScale(1, 2.0));
		assertEditIsOneUndoableStep(() -> coordinator.setModelExtruder(2, 1));
		assertEditIsOneUndoableStep(() -> coordinator.groupModels(List.of(0, 1), "Pair"));
		assertEditIsOneUndoableStep(() -> coordinator.setGroupLocked(0, true));
		assertEditIsOneUndoableStep(() -> coordinator.ungroupModel(0, null));
		assertEditIsOneUndoableStep(() -> coordinator.removeModel(1));
	}

	@Test
	void anAddedModelCanBeUndoneAndRedoneAndStillReadsItsMesh() throws IOException
	{
		addCube();
		String one = now();
		addCube();
		String two = now();

		assertThat(coordinator.undo()).isTrue();
		assertThat(now()).isEqualTo(one);
		assertThat(project.getTopLevelModels()).hasSize(1);

		assertThat(coordinator.redo()).isTrue();
		assertThat(now()).isEqualTo(two);
		IProjectModel readded = project.getTopLevelModels().get(1);
		try (InputStream in = readded.openContent())
		{
			assertThat(StlMeshReader.read(in).vertices()).hasSize(box(0, 10).length);
		}
	}

	@Test
	void undoingAGroupPutsTheMembersBackAtTheTopLevelWhereTheyWere() throws IOException
	{
		addCube();
		addCube();
		coordinator.setModelPlacement(1, 150, 90, 0, 0, 0, 0);
		String before = now();

		coordinator.groupModels(List.of(0, 1), "Pair");
		assertThat(project.getTopLevelModels()).hasSize(1);

		coordinator.undo();

		assertThat(project.getTopLevelModels()).hasSize(2);
		assertThat(now()).isEqualTo(before);
	}

	@Test
	void undoAndRedoAreSavedToTheArchive() throws IOException
	{
		addCube();
		addCube();

		coordinator.removeModel(0);
		assertThat(reopen().getTopLevelModels()).hasSize(1);

		coordinator.undo();
		assertThat(reopen().getTopLevelModels()).hasSize(2);
		assertThat(signature(reopen())).isEqualTo(now());

		coordinator.redo();
		assertThat(reopen().getTopLevelModels()).hasSize(1);
	}

	private IProject reopen() throws IOException
	{
		return new RbxprojReader(factory, dir).read(projectPath);
	}

	@Test
	void severalStepsUndoInReverseOrderAndRedoForwardAgain() throws IOException
	{
		addCube();
		List<String> states = new java.util.ArrayList<>(List.of(now()));
		for (double x : new double[] { 40, 80, 120 })
		{
			coordinator.setModelPlacement(0, x, 70, 0, 0, 0, 0);
			states.add(now());
		}

		for (int i = states.size() - 2; i >= 0; i--)
		{
			coordinator.undo();
			assertThat(now()).isEqualTo(states.get(i));
		}
		for (int i = 1; i < states.size(); i++)
		{
			coordinator.redo();
			assertThat(now()).isEqualTo(states.get(i));
		}
	}

	@Test
	void anEditRefusedHalfwayLeavesNothingToUndo() throws IOException
	{
		addCube();
		String before = now();

		assertThatThrownBy(() -> coordinator.setModelScale(0, 99)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.removeModel(5)).isInstanceOf(NoSuchElementException.class);
		assertThatThrownBy(() -> coordinator.setGroupLocked(0, true)).isInstanceOf(IllegalArgumentException.class); // a leaf

		assertThat(now()).isEqualTo(before);
		coordinator.undo(); // the add itself: the refused edits above were not steps in between
		assertThat(project.getTopLevelModels()).isEmpty();
		assertThat(canUndo()).isFalse();
	}

	@Test
	void aNewEditAfterAnUndoDropsTheRedoHistory() throws IOException
	{
		addCube();
		coordinator.setModelPlacement(0, 40, 40, 0, 0, 0, 0);
		coordinator.undo();
		assertThat(canRedo()).isTrue();

		coordinator.setModelPlacement(0, 90, 90, 0, 0, 0, 0);

		assertThat(canRedo()).isFalse();
		assertThat(coordinator.redo()).isFalse();
	}

	@Test
	void withNothingToUndoOrRedoTheCallsReportItAndChangeNothing() throws IOException
	{
		assertThat(canUndo()).isFalse();
		assertThat(canRedo()).isFalse();
		assertThat(coordinator.undo()).isFalse();
		assertThat(coordinator.redo()).isFalse();

		addCube();
		assertThat(canUndo()).isTrue();
		assertThat(coordinator.redo()).isFalse();
		assertThat(project.getTopLevelModels()).hasSize(1);
	}

	@Test
	void anArrangeThatPlacedNothingIsNotAStep()
	{
		coordinator.arrange(); // an empty project: nothing to pack

		assertThat(canUndo()).isFalse();
	}

	@Test
	void historyIsCappedAtTheLimitDroppingTheOldest() throws IOException
	{
		addCube();
		for (int i = 0; i < UndoHistory.LIMIT + 5; i++)
			coordinator.setModelPlacement(0, 20 + (i % 150), 70, 0, 0, 0, 0);

		int undone = 0;
		while (coordinator.undo())
			undone++;

		assertThat(undone).isEqualTo(UndoHistory.LIMIT);
		assertThat(project.getTopLevelModels()).hasSize(1); // the add itself had been pushed out of reach
	}

	@Test
	void undoIsRefusedWhileTheProjectIsBeingSliced() throws IOException
	{
		addCube();
		ProjectSession session = sessionOf(project);
		assertThat(session.beginSlice()).isTrue();
		try
		{
			assertThatThrownBy(() -> coordinator.undo()).isInstanceOf(IllegalStateException.class);
			assertThat(project.getTopLevelModels()).hasSize(1);
		}
		finally
		{
			session.endSlice();
		}
		assertThat(coordinator.undo()).isTrue(); // and the history was still there
	}

	@Test
	void eachProjectHasItsOwnHistory(@TempDir Path other) throws IOException
	{
		addCube();
		coordinator.setModelPlacement(0, 40, 40, 0, 0, 0, 0);
		String first = now();

		IProject second = newProject(other.resolve("second.rbxproj"));
		activate(second);
		assertThat(canUndo()).as("a fresh project has nothing to undo").isFalse();
		assertThat(coordinator.undo()).isFalse();

		addCube();
		String secondState = signature(second);
		activate(project);
		assertThat(now()).isEqualTo(first); // switching away and back changed nothing
		assertThat(canUndo()).isTrue();

		coordinator.undo(); // undoes the placement on the first project only
		assertThat(signature(second)).isEqualTo(secondState);
		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(now()).isNotEqualTo(first);

		activate(second);
		assertThat(coordinator.undo()).isTrue();
		assertThat(second.getTopLevelModels()).isEmpty();
	}

	@Test
	void theUndoStateIsPushedWithTheProject() throws IOException
	{
		List<String> pushes = new java.util.ArrayList<>();
		coordinator.setStateSink(pushes::add);

		addCube();
		assertThat(pushes.getLast()).contains("\"projectUndo\":{\"canUndo\":true,\"canRedo\":false}");

		coordinator.undo();
		assertThat(pushes.getLast()).contains("\"projectUndo\":{\"canUndo\":false,\"canRedo\":true}");
	}
}
