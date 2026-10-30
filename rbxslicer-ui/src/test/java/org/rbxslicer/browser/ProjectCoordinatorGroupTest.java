package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.mesh.MeshBounds;
import org.rbxslicer.mesh.MeshTransform;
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
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSession;
import org.rbxslicer.project.manager.ProjectSummary;
import org.rbxslicer.workflow.SliceWorkflow;
import org.rbxslicer.settings.ArrangePreferences;

/**
 * {@link ProjectCoordinator}'s handling of a multi-part import — a group of rigid parts — against a
 * real {@code RbxProject} saved through a real {@code RbxprojWriter}, so each part's archive entry
 * and {@code openContent()} behave as they do in the app. (The sibling {@code ProjectCoordinatorTest}
 * mocks every model, which can't express a group's parts staying put while the group moves.)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectCoordinatorGroupTest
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

	/** One real session (so one real project thread) per project the test makes active. */
	private final java.util.Map<IProject, ProjectSession> sessions = new java.util.IdentityHashMap<>();

	private ProjectSession sessionOf(IProject p)
	{
		return sessions.computeIfAbsent(p, key ->
				new ProjectSession(new ProjectSummary("printer-a", Path.of("/tmp/a.rbxproj"), "name", null), key));
	}

	/** Makes {@code p} the active printer's active project. */
	private void activate(IProject p)
	{
		when(projectManager.getActiveSession(printer)).thenReturn(sessionOf(p));
	}
	private IProject project;
	private Path projectPath;

	@BeforeEach
	void setUp(@TempDir Path dir) throws IOException
	{
		projectPath = dir.resolve("p.rbxproj");
		project = factory.create();
		project.setProjectName("p");
		project.setPrinterModelId("RBX01");
		project.setProjectPath(projectPath);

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
			new RbxprojWriter().write(project, projectPath);
			return null;
		}).when(projectManager).saveProject(any());

		coordinator = new ProjectCoordinator(projectManager, panelCoordinator, subsystem,
				new PrintProfileLibraryManager(null), factory, sliceWorkflow, materialLibrary, printingPreferences, arrangePreferences, projectReader);
		coordinator.setStateSink(json -> {});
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

	/** An STL of {@code count} boxes, each of side 10, spaced 30 apart along X — x spans {@code 0..(count-1)*30+10}. */
	private Path boxesStl(Path dir, String name, int count) throws IOException
	{
		float[][] boxes = new float[count][];
		int length = 0;
		for (int i = 0; i < count; i++)
		{
			boxes[i] = box(i * 30f, 10f);
			length += boxes[i].length;
		}
		float[] all = new float[length];
		int at = 0;
		for (float[] b : boxes)
		{
			System.arraycopy(b, 0, all, at, b.length);
			at += b.length;
		}
		Path file = dir.resolve(name);
		StlMeshWriter.writeBinary(new TriangleMesh(all), file);
		return file;
	}

	/** The world bounds of {@code node} as the slicer would place it — every part under its own then the group's transform. */
	private static MeshBounds world(IProjectModel node) throws IOException
	{
		List<IProjectModel> leaves = node.getChildren().isEmpty() ? List.of(node) : node.getChildren();
		float[] all = new float[0];
		for (IProjectModel leaf : leaves)
		{
			TriangleMesh mesh = mesh(leaf);
			TriangleMesh placed = MeshTransform.apply(mesh, leaf.getTransform());
			if (leaf != node)
				placed = MeshTransform.apply(placed, node.getTransform());
			float[] joined = new float[all.length + placed.vertices().length];
			System.arraycopy(all, 0, joined, 0, all.length);
			System.arraycopy(placed.vertices(), 0, joined, all.length, placed.vertices().length);
			all = joined;
		}
		return MeshBounds.of(all);
	}

	private static TriangleMesh mesh(IProjectModel leaf) throws IOException
	{
		try (InputStream in = leaf.openContent())
		{
			return StlMeshReader.read(in);
		}
	}

	private static double centreX(MeshBounds b)
	{
		return (b.minX() + b.maxX()) / 2.0;
	}

	private static double centreY(MeshBounds b)
	{
		return (b.minY() + b.maxY()) / 2.0;
	}

	private static boolean isIdentity(ModelTransformData t)
	{
		return t.x == 0 && t.y == 0 && t.z == 0 && t.xScale == 1 && t.yScale == 1 && t.zScale == 1
				&& t.rotationTurn == 0 && t.rotationLean == 0 && t.rotationTwist == 0;
	}

	private IProjectModel top(int index)
	{
		return project.getTopLevelModels().get(index);
	}

	@Test
	void importingAMeshOfTwoSeparatePiecesAddsOneGroupOfTwoParts(@TempDir Path dir) throws IOException
	{
		int index = coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");

		assertThat(index).isZero();
		assertThat(project.getTopLevelModels()).hasSize(1);
		IProjectModel group = top(0);
		assertThat(group.getModelName()).isEqualTo("Bracket");
		assertThat(group.getChildren()).hasSize(2);
		assertThat(group.getChildren()).extracting(IProjectModel::getModelName).containsExactly("Bracket 1", "Bracket 2");
		assertThat(group.getChildren()).allSatisfy(part -> {
			assertThat(isIdentity(part.getTransform())).isTrue(); // parts never carry a placement of their own
			assertThat(part.getRbxprojEntryPath()).isNotNull();
			assertThat(part.getExtruder()).isZero();
		});
		// The group sits where the single model would have: centred on the 210x150 bed, resting on it.
		MeshBounds placed = world(group);
		assertThat(centreX(placed)).isCloseTo(105.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat(centreY(placed)).isCloseTo(75.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) placed.minZ()).isCloseTo(0.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) placed.width()).isEqualTo(40.0);
	}

	@Test
	void aMeshOfOnePieceStaysASingleModel(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "one.stl", 1), "Cube");

		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(top(0).getChildren()).isEmpty();
		assertThat(top(0).getModelName()).isEqualTo("Cube");
	}

	@Test
	void aMeshOfMoreThanTheCapStaysASingleModel(@TempDir Path dir) throws IOException
	{
		float[] loose = new float[(ProjectCoordinator.MAX_GROUP_PARTS + 1) * 9];
		for (int t = 0; t <= ProjectCoordinator.MAX_GROUP_PARTS; t++)
		{
			float x = t * 5f;
			System.arraycopy(new float[] { x, 0, 0, x + 1, 0, 0, x, 1, 0 }, 0, loose, t * 9, 9);
		}
		Path file = dir.resolve("loose.stl");
		StlMeshWriter.writeBinary(new TriangleMesh(loose), file);

		coordinator.addModelFromFile(file, "Loose");

		assertThat(top(0).getChildren()).isEmpty();
	}

	@Test
	void theGroupSurvivesSavingAndReopening(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		coordinator.setModelExtruder(0, 1, 1);

		IProject reopened = new RbxprojReader(factory, dir).read(projectPath);

		IProjectModel group = reopened.getTopLevelModels().get(0);
		assertThat(group.getModelName()).isEqualTo("Bracket");
		assertThat(group.getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 1);
	}

	@Test
	void movingAGroupMovesEveryPartTogetherAndNeverEditsAPart(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		MeshBounds before = world(top(0));

		coordinator.setModelPlacement(0, 60, 40, 0, 0, 0, 0);

		MeshBounds after = world(top(0));
		assertThat(centreX(after)).isCloseTo(60.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat(centreY(after)).isCloseTo(40.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) after.width()).isEqualTo((double) before.width());
		assertThat(top(0).getChildren()).allSatisfy(part -> assertThat(isIdentity(part.getTransform())).isTrue());
		// Part 2 is still exactly 30 mm along X from part 1, wherever the group went.
		MeshBounds first = MeshBounds.of(MeshTransform.apply(mesh(top(0).getChildren().get(0)), top(0).getTransform()).vertices());
		MeshBounds second = MeshBounds.of(MeshTransform.apply(mesh(top(0).getChildren().get(1)), top(0).getTransform()).vertices());
		assertThat((double) (second.minX() - first.minX())).isCloseTo(30.0, org.assertj.core.data.Offset.offset(1e-3));
	}

	@Test
	void aGroupIsClampedToThePrintVolumeByItsWholeExtent(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket"); // 40 mm wide

		coordinator.setModelPlacement(0, 5, 75, 0, 0, 0, 0); // asks for the centre 5 mm from the left wall

		MeshBounds placed = world(top(0));
		assertThat((double) placed.minX()).isCloseTo(0.0, org.assertj.core.data.Offset.offset(1e-3)); // the group's left edge, not a part's, meets the wall
		assertThat((double) placed.maxX()).isCloseTo(40.0, org.assertj.core.data.Offset.offset(1e-3));
	}

	@Test
	void scalingAGroupKeepsItsBottomCentreAndScalesTheGapsBetweenParts(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		MeshBounds before = world(top(0));

		coordinator.setModelScale(0, 2.0);

		MeshBounds after = world(top(0));
		assertThat((double) after.width()).isCloseTo(2.0 * before.width(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat(centreX(after)).isCloseTo(centreX(before), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) after.minZ()).isCloseTo((double) before.minZ(), org.assertj.core.data.Offset.offset(1e-3));
	}

	@Test
	void anExtruderCanBeSetOnOnePartOrOnTheWholeGroup(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "three.stl", 3), "Trio");

		coordinator.setModelExtruder(0, 2, 1);
		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 0, 1);

		coordinator.setModelExtruder(0, 1);
		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(1, 1, 1);

		assertThatThrownBy(() -> coordinator.setModelExtruder(0, 3, 0)).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void removingAPartKeepsTheRestAGroup_untilOnlyOneIsLeftAndItBecomesAPlainModel(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "three.stl", 3), "Trio");
		coordinator.setModelPlacement(0, 100, 60, 0, 30, 0, 0); // turned, so the group transform is not trivial
		IProjectModel middle = top(0).getChildren().get(1);
		IProjectModel last = top(0).getChildren().get(2);
		MeshBounds middleBefore = singlePartWorld(top(0), 1);

		coordinator.removeModel(0, 0);

		assertThat(top(0).getChildren()).containsExactly(middle, last); // still a group of the other two

		coordinator.removeModel(0, 1);

		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(top(0)).isSameAs(middle);
		assertThat(top(0).getChildren()).isEmpty();
		MeshBounds middleAfter = world(top(0));
		assertThat((double) middleAfter.minX()).isCloseTo((double) middleBefore.minX(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) middleAfter.maxX()).isCloseTo((double) middleBefore.maxX(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) middleAfter.minY()).isCloseTo((double) middleBefore.minY(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) middleAfter.maxY()).isCloseTo((double) middleBefore.maxY(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) middleAfter.minZ()).isCloseTo((double) middleBefore.minZ(), org.assertj.core.data.Offset.offset(1e-3));
	}

	/** One part of {@code group} placed under its own transform and then the group's. */
	private static MeshBounds singlePartWorld(IProjectModel group, int part) throws IOException
	{
		IProjectModel leaf = group.getChildren().get(part);
		TriangleMesh inGroup = MeshTransform.apply(mesh(leaf), leaf.getTransform());
		return MeshBounds.of(MeshTransform.apply(inGroup, group.getTransform()).vertices());
	}

	@Test
	void aSurvivorKeepsItsWorldPlacementWhenItsGroupDissolves(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Pair");
		coordinator.setModelPlacement(0, 90, 50, 0, 40, 0, 0);
		MeshBounds secondBefore = singlePartWorld(top(0), 1);

		coordinator.removeModel(0, 0);

		assertThat(top(0).getChildren()).isEmpty();
		MeshBounds secondAfter = world(top(0));
		assertThat((double) secondAfter.minX()).isCloseTo((double) secondBefore.minX(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) secondAfter.maxY()).isCloseTo((double) secondBefore.maxY(), org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) secondAfter.minZ()).isCloseTo((double) secondBefore.minZ(), org.assertj.core.data.Offset.offset(1e-3));
	}

	@Test
	void removingTheOnlyPartRemovesTheGroupAndAnUnknownPartIsRefused(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Pair");

		assertThatThrownBy(() -> coordinator.removeModel(0, 5)).isInstanceOf(NoSuchElementException.class);
		assertThat(top(0).getChildren()).hasSize(2);

		coordinator.removeModel(0);

		assertThat(project.getTopLevelModels()).isEmpty();
	}

	@Test
	void exportingAGroupMergesItsPartsIntoOneTemporaryStl(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Pair");

		ProjectCoordinator.ExportedSource exported = coordinator.exportModelSource(0);

		assertThat(exported.temporary()).isTrue();
		assertThat(exported.path().getFileName().toString()).isEqualTo("Pair.stl");
		TriangleMesh merged = StlMeshReader.read(exported.path());
		assertThat(merged.triangleCount()).isEqualTo(24);
		assertThat((double) merged.bounds().width()).isEqualTo(40.0);
		try (Stream<Path> files = Files.walk(exported.path().getParent()))
		{
			files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
	}

	@Test
	void theTemporaryPartFilesAreGoneOnceTheImportIsSaved(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Pair");

		List<Path> sources = new ArrayList<>();
		for (IProjectModel part : top(0).getChildren())
			sources.add(part.getSourcePath());

		assertThat(sources).allSatisfy(p -> assertThat(p).doesNotExist());
		// ...and the parts still read, from the archive.
		assertThat(mesh(top(0).getChildren().get(0)).triangleCount()).isEqualTo(12);
	}
}
