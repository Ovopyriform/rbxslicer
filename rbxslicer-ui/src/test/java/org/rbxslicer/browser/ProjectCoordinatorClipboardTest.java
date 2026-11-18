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
 * {@link ProjectCoordinator}'s model copy and paste against real {@code RbxProject}s saved through a
 * real {@code RbxprojWriter}: a pasted model or group is an independent, readable copy offset from
 * the original, kept on the bed, and is one undo step; copying changes nothing.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectCoordinatorClipboardTest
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
		return p.getTopLevelModels().stream().map(ProjectCoordinatorClipboardTest::signature).collect(Collectors.joining(" ; "));
	}

	private static String signature(IProjectModel n)
	{
		var t = n.getTransform();
		return String.format("%s{pos=%.3f,%.3f,%.3f scale=%.3f,%.3f,%.3f rot=%.3f,%.3f,%.3f ext=%d origin=%s locked=%b}[%s]",
				n.getModelName(), t.x, t.y, t.z, t.xScale, t.yScale, t.zScale, t.rotationTurn, t.rotationLean,
				t.rotationTwist, n.getExtruder(), n.getGroupOrigin(), n.isLocked(),
				n.getChildren().stream().map(ProjectCoordinatorClipboardTest::signature).collect(Collectors.joining(", ")));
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

	@Test
	void aPastedModelIsAnOffsetCopyThatStillReadsItsMesh() throws IOException
	{
		addCube();
		coordinator.setModelExtruder(0, 1);
		coordinator.copyModel(0);

		int index = coordinator.pasteModel();

		assertThat(index).isEqualTo(1);
		IProjectModel original = project.getTopLevelModels().get(0);
		IProjectModel pasted = project.getTopLevelModels().get(1);
		assertThat(pasted).isNotSameAs(original);
		assertThat(pasted.getModelName()).isEqualTo(original.getModelName());
		assertThat(pasted.getExtruder()).isEqualTo(1);
		assertThat(pasted.getTransform().x).isEqualTo(original.getTransform().x + ProjectCoordinator.PASTE_OFFSET_MM);
		assertThat(pasted.getTransform().y).isEqualTo(original.getTransform().y + ProjectCoordinator.PASTE_OFFSET_MM);
		assertThat(pasted.getTransform().z).isEqualTo(original.getTransform().z);
		assertThat(pasted.getRbxprojEntryPath()).as("stored in the archive").isNotNull();
		try (InputStream in = pasted.openContent())
		{
			assertThat(StlMeshReader.read(in).vertices()).hasSize(box(0, 10).length);
		}
	}

	@Test
	void theCopyHoldsTheModelAsItWasWhenCopied() throws IOException
	{
		addCube();
		coordinator.copyModel(0);
		coordinator.setModelScale(0, 2.0);
		coordinator.removeModel(0);

		coordinator.pasteModel();

		IProjectModel pasted = project.getTopLevelModels().get(0);
		assertThat(pasted.getTransform().xScale).isEqualTo(1.0);
	}

	@Test
	void aPasteIsOneUndoStepAndACopyIsNone() throws IOException
	{
		addCube();
		String before = now();
		coordinator.copyModel(0);
		assertThat(now()).as("copy changes nothing").isEqualTo(before);

		coordinator.pasteModel();
		String pasted = now();
		assertThat(pasted).isNotEqualTo(before);

		assertThat(coordinator.undo()).isTrue();
		assertThat(now()).as("one undo takes the paste back").isEqualTo(before);
		assertThat(coordinator.redo()).isTrue();
		assertThat(now()).isEqualTo(pasted);
		assertThat(project.getTopLevelModels().get(1).openContent().readAllBytes()).isNotEmpty();
	}

	@Test
	void aPastedGroupKeepsItsMembersKindAndLock() throws IOException
	{
		addCube();
		addCube();
		coordinator.groupModels(List.of(0, 1), "Pair");
		coordinator.setGroupLocked(0, true);
		coordinator.setModelExtruder(0, 1);
		coordinator.copyModel(0);

		coordinator.pasteModel();

		IProjectModel original = project.getTopLevelModels().get(0);
		IProjectModel pasted = project.getTopLevelModels().get(1);
		assertThat(pasted.getModelName()).isEqualTo("Pair");
		assertThat(pasted.getGroupOrigin()).isEqualTo(original.getGroupOrigin());
		assertThat(pasted.isLocked()).isTrue();
		assertThat(pasted.getChildren()).hasSize(2);
		assertThat(pasted.getLeafModels()).allSatisfy(leaf -> assertThat(leaf.getRbxprojEntryPath()).isNotNull());
		assertThat(pasted.getLeafModels()).allSatisfy(leaf -> assertThat(leaf.getExtruder()).isEqualTo(1));
		assertThat(pasted.getLeafModels()).doesNotContainAnyElementsOf(original.getLeafModels());
	}

	@Test
	void aPasteIsKeptInsideTheBuildVolume() throws IOException
	{
		addCube();
		coordinator.setModelPlacement(0, 205, 145, 0, 0, 0, 0); // the far corner of the 210 x 150 bed
		coordinator.copyModel(0);

		coordinator.pasteModel();

		var original = project.getTopLevelModels().get(0).getTransform();
		var pasted = project.getTopLevelModels().get(1).getTransform();
		assertThat(pasted.x).isEqualTo(original.x);
		assertThat(pasted.y).isEqualTo(original.y);
	}

	@Test
	void aRepeatedPasteStepsOnFromTheLastOne() throws IOException
	{
		addCube();
		coordinator.copyModel(0);

		coordinator.pasteModel();
		coordinator.pasteModel();

		double x0 = project.getTopLevelModels().get(0).getTransform().x;
		assertThat(project.getTopLevelModels().get(1).getTransform().x).isEqualTo(x0 + ProjectCoordinator.PASTE_OFFSET_MM);
		assertThat(project.getTopLevelModels().get(2).getTransform().x).isEqualTo(x0 + 2 * ProjectCoordinator.PASTE_OFFSET_MM);
	}

	@Test
	void theCopyCanBePastedIntoAnotherProject(@TempDir Path other) throws IOException
	{
		addCube();
		coordinator.copyModel(0);
		IProject second = newProject(other.resolve("second.rbxproj"));
		activate(second);

		coordinator.pasteModel();

		assertThat(second.getTopLevelModels()).hasSize(1);
		assertThat(project.getTopLevelModels()).hasSize(1);
		try (InputStream in = second.getTopLevelModels().get(0).openContent())
		{
			assertThat(StlMeshReader.read(in).vertices()).hasSize(box(0, 10).length);
		}
	}

	@Test
	void pastingWithNothingCopiedIsRefusedAndLeavesNoUndoStep() throws IOException
	{
		addCube();
		assertThat(canUndo()).isTrue();
		coordinator.undo();
		assertThat(canUndo()).isFalse();

		assertThatThrownBy(() -> coordinator.pasteModel()).isInstanceOf(IllegalStateException.class);

		assertThat(project.getTopLevelModels()).isEmpty();
		assertThat(canUndo()).isFalse();
	}

	@Test
	void copyingAnUnknownModelIsRefused() throws IOException
	{
		addCube();
		assertThatThrownBy(() -> coordinator.copyModel(5)).isInstanceOf(NoSuchElementException.class);
	}
}
