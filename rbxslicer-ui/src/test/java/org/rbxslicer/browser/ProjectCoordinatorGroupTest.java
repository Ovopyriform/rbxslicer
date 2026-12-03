package org.rbxslicer.browser;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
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
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.GroupOrigin;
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
				new PrintProfileLibraryManager(null), factory, sliceWorkflow, materialLibrary, printingPreferences, arrangePreferences, projectReader,
				mock(NotificationCoordinator.class));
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

	/** An OBJ with one box per entry, spaced like {@link #boxesStl}, each preceded by that entry's directives. */
	private Path boxesObj(Path dir, String... directives) throws IOException
	{
		StringBuilder obj = new StringBuilder();
		for (int i = 0; i < directives.length; i++)
		{
			obj.append(directives[i]).append('\n');
			float[] vertices = box(i * 30f, 10f);
			for (int v = 0; v < vertices.length; v += 3)
				obj.append("v ").append(vertices[v]).append(' ').append(vertices[v + 1]).append(' ').append(vertices[v + 2]).append('\n');
			for (int f = 0; f < vertices.length / 9; f++)
				obj.append("f -").append(vertices.length / 3 - f * 3).append(" -").append(vertices.length / 3 - f * 3 - 1)
						.append(" -").append(vertices.length / 3 - f * 3 - 2).append('\n');
		}
		return Files.writeString(dir.resolve("part.obj"), obj);
	}

	private void fitHead(String typeCode)
	{
		when(printerState.getHead()).thenReturn(new HeadState(EEPROMState.PROGRAMMED, typeCode, "uid", true,
				new PrintHeadLibraryManager(null).findById(typeCode).orElseThrow()));
	}

	private void fitSecondReel()
	{
		ReelState reel1 = mock(ReelState.class);
		when(reel1.getEepromState()).thenReturn(EEPROMState.PROGRAMMED);
		when(printerState.getReel1()).thenReturn(reel1);
	}

	@Test
	void anObjOfTwoObjectsAndMaterialsBecomesNamedPartsOnBothExtruders(@TempDir Path dir) throws IOException
	{
		fitSecondReel();
		fitHead("RBX01-DM");

		coordinator.addModelFromFile(boxesObj(dir, "o Base\nusemtl red", "o Lid\nusemtl blue"), "Box");

		IProjectModel group = top(0);
		assertThat(group.getModelName()).isEqualTo("Box");
		assertThat(group.getChildren()).extracting(IProjectModel::getModelName).containsExactly("Base", "Lid");
		assertThat(group.getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 1);
		assertThat(group.getChildren()).allSatisfy(part -> assertThat(isIdentity(part.getTransform())).isTrue());
		MeshBounds placed = world(group);
		assertThat(centreX(placed)).isCloseTo(105.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) placed.minZ()).isCloseTo(0.0, org.assertj.core.data.Offset.offset(1e-3));
		assertThat((double) placed.width()).isEqualTo(40.0);
	}

	@Test
	void anObjOfTwoMaterialsStaysOnOneExtruderWhenOnlyOneIsFitted(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesObj(dir, "o Base\nusemtl red", "o Lid\nusemtl blue"), "Box");

		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 0);
	}

	@Test
	void anObjOfTwoMaterialsStaysOnOneExtruderWithASingleMaterialHead(@TempDir Path dir) throws IOException
	{
		fitSecondReel();
		fitHead("RBX01-SM");

		coordinator.addModelFromFile(boxesObj(dir, "o Base\nusemtl red", "o Lid\nusemtl blue"), "Box");

		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 0);
	}

	@Test
	void aSingleMaterialHeadOnlyEverUsesTheFirstReel(@TempDir Path dir) throws IOException
	{
		fitSecondReel(); // the first bay is empty, so a dual head would default to the second
		fitHead("RBX01-SM");

		coordinator.addModelFromFile(boxesObj(dir, "o Only", ""), "Pair");

		assertThat(top(0).getLeafModels()).extracting(IProjectModel::getExtruder).containsOnly(0);
		assertThatThrownBy(() -> coordinator.setModelExtruder(0, 1)).isInstanceOf(IllegalArgumentException.class);
		assertThat(top(0).getLeafModels()).extracting(IProjectModel::getExtruder).containsOnly(0);

		fitHead("RBX01-DM");
		coordinator.setModelExtruder(0, 1);

		assertThat(top(0).getLeafModels()).extracting(IProjectModel::getExtruder).containsOnly(1);
	}

	@Test
	void anObjThatPaintsOneSolidInTwoMaterialsStaysOneSolid(@TempDir Path dir) throws IOException
	{
		Path file = boxesObj(dir, "o Box\nusemtl red");
		List<String> lines = new ArrayList<>(Files.readAllLines(file));
		lines.add(lines.size() - 6, "usemtl blue"); // the last half of the box's faces
		Files.write(file, lines);

		coordinator.addModelFromFile(file, "Box");

		assertThat(top(0).getChildren()).isEmpty();
		try (InputStream in = top(0).openContent())
		{
			assertThat(org.rbxslicer.mesh.ObjMeshReader.read(in).triangleCount()).isEqualTo(12);
		}
	}

	@Test
	void anObjOfThreeMaterialsIsNotRoutedByMaterial(@TempDir Path dir) throws IOException
	{
		fitSecondReel();
		fitHead("RBX01-DM");

		coordinator.addModelFromFile(boxesObj(dir, "usemtl red", "usemtl blue", "usemtl green"), "Box");

		assertThat(top(0).getChildren()).extracting(IProjectModel::getModelName).containsExactly("red", "blue", "green");
		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 0, 0);
	}

	@Test
	void anObjectSpanningTwoMaterialsNamesEachPartForItsMaterial(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesObj(dir, "o Sign\nusemtl white", "usemtl black"), "Sign file");

		assertThat(top(0).getChildren()).extracting(IProjectModel::getModelName)
				.containsExactly("Sign (white)", "Sign (black)");
	}

	@Test
	void anObjNamingOneObjectIsStillSplitIntoItsSeparatePieces(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesObj(dir, "o Only", ""), "Pair");

		assertThat(top(0).getChildren()).extracting(IProjectModel::getModelName).containsExactly("Pair 1", "Pair 2");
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
		coordinator.setModelExtruder(0, List.of(1), 1);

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

		coordinator.setModelExtruder(0, List.of(2), 1);
		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 0, 1);

		coordinator.setModelExtruder(0, 1);
		assertThat(top(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(1, 1, 1);

		assertThatThrownBy(() -> coordinator.setModelExtruder(0, List.of(3), 0)).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void removingAPartKeepsTheRestAGroup_untilOnlyOneIsLeftAndItBecomesAPlainModel(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "three.stl", 3), "Trio");
		coordinator.setModelPlacement(0, 100, 60, 0, 30, 0, 0); // turned, so the group transform is not trivial
		IProjectModel middle = top(0).getChildren().get(1);
		IProjectModel last = top(0).getChildren().get(2);
		MeshBounds middleBefore = singlePartWorld(top(0), 1);

		coordinator.removeModel(0, List.of(0));

		assertThat(top(0).getChildren()).containsExactly(middle, last); // still a group of the other two

		coordinator.removeModel(0, List.of(1));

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

		coordinator.removeModel(0, List.of(0));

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

		assertThatThrownBy(() -> coordinator.removeModel(0, List.of(5))).isInstanceOf(NoSuchElementException.class);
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

	// ---- grouping several models into a user group ----

	/** Every leaf under {@code node} placed under its own transform, then each group's up to {@code t} — slicing's order, at any depth. */
	private static float[] deepVertices(IProjectModel node, ModelTransformData t) throws IOException
	{
		if (node.getChildren().isEmpty())
			return MeshTransform.apply(mesh(node), t).vertices();
		float[] all = new float[0];
		for (IProjectModel child : node.getChildren())
		{
			float[] v = MeshTransform.apply(new TriangleMesh(deepVertices(child, child.getTransform())), t).vertices();
			float[] joined = new float[all.length + v.length];
			System.arraycopy(all, 0, joined, 0, all.length);
			System.arraycopy(v, 0, joined, all.length, v.length);
			all = joined;
		}
		return all;
	}

	private static MeshBounds worldDeep(IProjectModel node) throws IOException
	{
		return MeshBounds.of(deepVertices(node, node.getTransform()));
	}

	private static void assertSameBounds(MeshBounds actual, MeshBounds expected)
	{
		var close = org.assertj.core.data.Offset.offset(1e-3);
		assertThat((double) actual.minX()).isCloseTo(expected.minX(), close);
		assertThat((double) actual.maxX()).isCloseTo(expected.maxX(), close);
		assertThat((double) actual.minY()).isCloseTo(expected.minY(), close);
		assertThat((double) actual.maxY()).isCloseTo(expected.maxY(), close);
		assertThat((double) actual.minZ()).isCloseTo(expected.minZ(), close);
		assertThat((double) actual.maxZ()).isCloseTo(expected.maxZ(), close);
	}

	private static MeshBounds union(MeshBounds a, MeshBounds b)
	{
		return new MeshBounds(Math.min(a.minX(), b.minX()), Math.min(a.minY(), b.minY()), Math.min(a.minZ(), b.minZ()),
				Math.max(a.maxX(), b.maxX()), Math.max(a.maxY(), b.maxY()), Math.max(a.maxZ(), b.maxZ()));
	}

	/** Adds a single box named {@code name} and puts it at {@code (x, y)} on the bed, turned by {@code turn}. */
	private int addBox(Path dir, String name, double x, double y, double turn) throws IOException
	{
		int index = coordinator.addModelFromFile(boxesStl(dir, name + ".stl", 1), name);
		coordinator.setModelPlacement(index, x, y, 0, turn, 0, 0);
		return index;
	}

	@Test
	void groupingModelsMovesNothingAndMakesOneNamedUserGroupAtTheLowestIndex(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 30);
		addBox(dir, "C", 100, 20, 0);
		MeshBounds expected = union(worldDeep(top(0)), worldDeep(top(2)));
		IProjectModel b = top(1);

		int at = coordinator.groupModels(List.of(2, 0), "  Pair  ");

		assertThat(at).isZero();
		assertThat(project.getTopLevelModels()).hasSize(2);
		IProjectModel group = top(0);
		assertThat(group.getModelName()).isEqualTo("Pair");
		assertThat(group.getGroupOrigin()).isEqualTo(org.rbxslicer.project.data.GroupOrigin.USER);
		assertThat(group.getChildren()).extracting(IProjectModel::getModelName).containsExactly("A", "C"); // ascending index
		assertThat(top(1)).isSameAs(b); // later indices shifted down
		assertSameBounds(worldDeep(group), expected);
		// The group is a pure translation to the members' bottom-centre.
		assertThat(group.getTransform().rotationTurn).isZero();
		assertThat(group.getTransform().xScale).isEqualTo(1.0);
	}

	@Test
	void aSplitGroupGoesInWholeAndStaysRigid(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		coordinator.setModelPlacement(0, 60, 50, 0, 25, 0, 0);
		addBox(dir, "Cube", 150, 90, 0);
		IProjectModel split = top(0);
		MeshBounds expected = union(worldDeep(split), worldDeep(top(1)));

		coordinator.groupModels(List.of(0, 1), "All");

		IProjectModel group = top(0);
		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(group.getChildren().get(0)).isSameAs(split);
		assertThat(split.getChildren()).hasSize(2);
		assertThat(split.getGroupOrigin()).isEqualTo(org.rbxslicer.project.data.GroupOrigin.SPLIT);
		assertSameBounds(worldDeep(group), expected);
	}

	@Test
	void aNestedGroupSurvivesSavingAndReopening(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		addBox(dir, "Cube", 150, 90, 0);
		coordinator.groupModels(List.of(0, 1), "All");
		MeshBounds expected = worldDeep(top(0));

		IProject reopened = new RbxprojReader(factory, dir).read(projectPath);

		IProjectModel group = reopened.getTopLevelModels().get(0);
		assertThat(group.getModelName()).isEqualTo("All");
		assertThat(group.getGroupOrigin()).isEqualTo(org.rbxslicer.project.data.GroupOrigin.USER);
		assertThat(group.getChildren().get(0).getChildren()).hasSize(2);
		assertSameBounds(worldDeep(group), expected);
	}

	@Test
	void groupingRefusesWhatCannotBeGrouped(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 0);

		assertThatThrownBy(() -> coordinator.groupModels(List.of(0), "One")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.groupModels(List.of(1, 1), "Twice")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.groupModels(List.of(0, 1), "  ")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.groupModels(List.of(0, 7), "Far")).isInstanceOf(NoSuchElementException.class);
		assertThat(project.getTopLevelModels()).hasSize(2); // nothing was changed
	}

	@Test
	void anExtruderCanBeSetOnANodeAtAnyDepth(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		addBox(dir, "Cube", 150, 90, 0);
		coordinator.groupModels(List.of(0, 1), "All");

		coordinator.setModelExtruder(0, List.of(0, 1), 1); // the split group's second piece
		assertThat(top(0).getChildren().get(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(0, 1);
		assertThat(top(0).getChildren().get(1).getExtruder()).isZero();

		coordinator.setModelExtruder(0, List.of(0), 1); // the whole split group
		assertThat(top(0).getChildren().get(0).getChildren()).extracting(IProjectModel::getExtruder).containsExactly(1, 1);
		assertThat(top(0).getChildren().get(1).getExtruder()).isZero();

		coordinator.setModelExtruder(0, 0); // everything
		assertThat(top(0).getLeafModels()).extracting(IProjectModel::getExtruder).containsOnly(0);
	}

	@Test
	void removingAMemberLeavesItsSiblingExactlyWhereItWas(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 30);
		IProjectModel b = top(1);
		coordinator.groupModels(List.of(0, 1), "Pair");
		MeshBounds placed = MeshBounds.of(MeshTransform.apply( // B's world: its own transform, then the group's
				MeshTransform.apply(mesh(b), b.getTransform()), top(0).getTransform()).vertices());

		coordinator.removeModel(0, List.of(0));

		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(top(0)).isSameAs(b); // a group of one is not kept
		assertSameBounds(worldDeep(top(0)), placed);
	}

	@Test
	void removingTheLastPiecesOfANestedGroupUnwindsTheGroupsAroundIt(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		addBox(dir, "Cube", 150, 90, 0);
		coordinator.groupModels(List.of(0, 1), "All");
		IProjectModel cube = top(0).getChildren().get(1);
		MeshBounds cubeWorld = MeshBounds.of(MeshTransform.apply(
				MeshTransform.apply(mesh(cube), cube.getTransform()), top(0).getTransform()).vertices());

		coordinator.removeModel(0, List.of(0, 0)); // the split group is left with one piece and becomes it
		assertThat(top(0).getChildren()).hasSize(2);
		assertThat(top(0).getChildren().get(0).getChildren()).isEmpty();
		coordinator.removeModel(0, List.of(0));

		// both pieces gone: the user group of one collapsed to the cube
		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(top(0)).isSameAs(cube);
		assertSameBounds(worldDeep(top(0)), cubeWorld);
	}

	@Test
	void exportingANestedGroupMergesEveryPiece(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		addBox(dir, "Cube", 150, 90, 0);
		coordinator.groupModels(List.of(0, 1), "All");

		ProjectCoordinator.ExportedSource exported = coordinator.exportModelSource(0);

		assertThat(StlMeshReader.read(exported.path()).triangleCount()).isEqualTo(36); // 3 boxes
	}

	@Test
	void aPlacementOfAGroupOfGroupsClampsByItsWholeExtent(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket"); // 40 wide
		addBox(dir, "Cube", 150, 90, 0);
		coordinator.groupModels(List.of(0, 1), "All");

		coordinator.setModelPlacement(0, 1, 75, 0, 0, 0, 0);

		MeshBounds placed = worldDeep(top(0));
		assertThat((double) placed.minX()).isGreaterThanOrEqualTo(-1e-3);
	}

	// ---- ungrouping a user group ----

	/** {@code child}'s vertices in the world while it sits under {@code group}: its own placement, then the group's. */
	private static float[] underGroup(IProjectModel group, IProjectModel child) throws IOException
	{
		return MeshTransform.apply(new TriangleMesh(deepVertices(child, child.getTransform())), group.getTransform()).vertices();
	}

	private static void assertSameVertices(float[] actual, float[] expected)
	{
		assertThat(actual).hasSameSizeAs(expected);
		var close = org.assertj.core.data.Offset.offset(1e-3f);
		for (int i = 0; i < expected.length; i++)
			assertThat(actual[i]).isCloseTo(expected[i], close);
	}

	@Test
	void ungroupingPutsTheChildrenBackAtTheGroupsPlaceAndMovesNothing(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 30);
		addBox(dir, "C", 100, 20, 0);
		coordinator.groupModels(List.of(2, 0), "Pair");
		IProjectModel group = top(0), b = top(1);
		IProjectModel a = group.getChildren().get(0), c = group.getChildren().get(1);
		float[] aBefore = underGroup(group, a), cBefore = underGroup(group, c);

		coordinator.ungroupModel(0, null);

		assertThat(project.getTopLevelModels()).containsExactly(a, c, b); // in the group's place, in order; later indices shifted up
		assertSameVertices(deepVertices(a, a.getTransform()), aBefore);
		assertSameVertices(deepVertices(c, c.getTransform()), cBefore);
	}

	@Test
	void ungroupingATurnedLeanedAndScaledGroupKeepsEveryChildExactlyWhereItWas(@TempDir Path dir) throws IOException
	{
		for (double[] angles : new double[][] { { 40, 25, 15 }, { 20, 10, 90 }, { -120, -35, -60 } })
		{
			project.getTopLevelModels().clear();
			addBox(dir, "A", 50, 40, 30); // a child with a turn of its own
			addBox(dir, "B", 150, 100, 0);
			coordinator.groupModels(List.of(0, 1), "Pair");
			coordinator.setModelPlacement(0, 100, 70, 0, angles[0], angles[1], angles[2]);
			coordinator.setModelScale(0, 1.7);
			IProjectModel group = top(0);
			IProjectModel a = group.getChildren().get(0), b = group.getChildren().get(1);
			float[] aBefore = underGroup(group, a), bBefore = underGroup(group, b);

			coordinator.ungroupModel(0, null);

			assertThat(project.getTopLevelModels()).containsExactly(a, b);
			assertSameVertices(deepVertices(a, a.getTransform()), aBefore);
			assertSameVertices(deepVertices(b, b.getTransform()), bBefore);
		}
	}

	@Test
	void ungroupingAGroupInsideAGroupJoinsItsChildrenToTheOuterOne(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 30);
		addBox(dir, "C", 100, 20, 0);
		coordinator.groupModels(List.of(0, 1), "Inner");
		coordinator.groupModels(List.of(0, 1), "Outer");
		coordinator.setModelPlacement(0, 100, 70, 0, 35, 0, 0);
		IProjectModel outer = top(0);
		MeshBounds expected = worldDeep(outer);
		assertThat(outer.getChildren()).extracting(IProjectModel::getModelName).containsExactly("Inner", "C");

		coordinator.ungroupModel(0, List.of(0));

		assertThat(outer.getChildren()).extracting(IProjectModel::getModelName).containsExactly("A", "B", "C");
		assertSameBounds(worldDeep(outer), expected);
	}

	@Test
	void ungroupingRefusesALeafAndAnImportedGroupAndChangesNothing(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		addBox(dir, "Cube", 150, 90, 0);
		IProjectModel split = top(0);

		assertThatThrownBy(() -> coordinator.ungroupModel(0, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.ungroupModel(1, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.ungroupModel(5, null)).isInstanceOf(NoSuchElementException.class);
		assertThatThrownBy(() -> coordinator.ungroupModel(0, List.of(9))).isInstanceOf(NoSuchElementException.class);

		assertThat(project.getTopLevelModels()).hasSize(2);
		assertThat(top(0)).isSameAs(split);
		assertThat(split.getChildren()).hasSize(2);
	}

	@Test
	void lockingAUserGroupMovesNothing_survivesAReopen_andCanBeUndone(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 0);
		coordinator.groupModels(List.of(0, 1), "Pair");
		ModelTransformData placed = top(0).getTransform();

		coordinator.setGroupLocked(0, true);

		assertThat(top(0).isLocked()).isTrue();
		assertThat(top(0).getTransform()).isEqualTo(placed);
		IProject reopened = new RbxprojReader(factory, dir).read(projectPath);
		assertThat(reopened.getTopLevelModels().get(0).isLocked()).as("saved with the project").isTrue();

		coordinator.setGroupLocked(0, false);

		assertThat(top(0).isLocked()).isFalse();
		assertThat(new RbxprojReader(factory, dir).read(projectPath).getTopLevelModels().get(0).isLocked()).isFalse();
	}

	@Test
	void onlyAUserGroupCanBeLocked(@TempDir Path dir) throws IOException
	{
		coordinator.addModelFromFile(boxesStl(dir, "two.stl", 2), "Bracket");
		addBox(dir, "Cube", 150, 90, 0);

		assertThatThrownBy(() -> coordinator.setGroupLocked(0, true)).as("imported group").isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.setGroupLocked(1, true)).as("leaf").isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.setGroupLocked(5, true)).isInstanceOf(NoSuchElementException.class);
		assertThat(top(0).isLocked()).isFalse();
	}

	@Test
	void anUngroupedProjectSavesAndReopensWithTheModelsLoose(@TempDir Path dir) throws IOException
	{
		addBox(dir, "A", 50, 40, 0);
		addBox(dir, "B", 150, 100, 0);
		coordinator.groupModels(List.of(0, 1), "Pair");

		coordinator.ungroupModel(0, null);

		IProject reopened = new RbxprojReader(factory, dir).read(projectPath);
		assertThat(reopened.getTopLevelModels()).extracting(IProjectModel::getModelName).containsExactly("A", "B");
		assertThat(reopened.getTopLevelModels()).allSatisfy(m -> assertThat(m.getChildren()).isEmpty());
	}

	// ── STEP ────────────────────────────────────────────────────────────────

	@AfterEach
	void restoreTheStepHelper()
	{
		FakeStep2MeshMain.uninstall();
	}

	private Path step(Path dir, String name, String script) throws Exception
	{
		FakeStep2MeshMain.install(dir);
		return Files.writeString(dir.resolve(name), script);
	}

	private static String originalOf(IProjectModel leaf) throws IOException
	{
		try (InputStream in = leaf.openOriginal())
		{
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	void aSingleSolidStepIsStoredAsItsTessellationWithTheStepFileKept(@TempDir Path dir) throws Exception
	{
		Path source = step(dir, "bracket.step", "part Body 0\n");

		coordinator.addModelFromFile(source, "bracket");
		Files.delete(source);

		IProjectModel model = project.getTopLevelModels().get(0);
		assertThat(model.getChildren()).isEmpty();
		assertThat(model.getModelName()).isEqualTo("bracket");
		assertThat(model.getRbxprojEntryPath()).endsWith(".stl");
		assertThat(mesh(model).triangleCount()).isEqualTo(12);
		assertThat(originalOf(model)).isEqualTo("part Body 0\n");
		assertThat(model.getOriginal().part()).isZero();
		assertThat(centreX(world(model))).isCloseTo(105, within(0.001));
	}

	@Test
	void aStepAssemblyBecomesAGroupOfNamedSolidsSharingTheStoredStepFile(@TempDir Path dir) throws Exception
	{
		Path source = step(dir, "box.STP", "part lid 0\npart peg 30\npart peg 60\n");

		coordinator.addModelFromFile(source, "box");

		IProjectModel group = project.getTopLevelModels().get(0);
		assertThat(group.getGroupOrigin()).isEqualTo(GroupOrigin.SPLIT);
		assertThat(group.getChildren()).extracting(IProjectModel::getModelName).containsExactly("lid", "peg 1", "peg 2");
		assertThat(group.getChildren()).extracting(part -> part.getOriginal().part()).containsExactly(0, 1, 2);
		assertThat(group.getChildren()).extracting(part -> part.getOriginal().entryPath()).containsOnly(
				group.getChildren().get(0).getOriginal().entryPath());

		IProject reloaded = new RbxprojReader(factory, dir).read(projectPath);
		assertThat(originalOf(reloaded.getTopLevelModels().get(0).getChildren().get(2)))
				.isEqualTo("part lid 0\npart peg 30\npart peg 60\n");
	}

	@Test
	void anUnreadableStepFileLeavesTheProjectAlone(@TempDir Path dir) throws Exception
	{
		Path source = step(dir, "broken.step", "fail not a readable STEP file\n");

		assertThatThrownBy(() -> coordinator.addModelFromFile(source, "broken"))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("not a readable STEP file");
		assertThat(project.getTopLevelModels()).isEmpty();
	}

	/** Tessellating is slow, so it must need neither the project's thread nor whatever is active by then. */
	@Test
	void anImportGoesToTheProjectItWasAskedForEvenIfTheUserMovesOnWhileItIsRead(@TempDir Path dir) throws Exception
	{
		Path source = step(dir, "bracket.step", "part Body 0\n");
		ProjectCoordinator.ImportTarget target = coordinator.importTarget();
		CountDownLatch release = new CountDownLatch(1);
		sessionOf(project).execute(p -> awaitQuietly(release));
		ProjectCoordinator.LoadedModel loaded;
		try
		{
			loaded = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> coordinator.loadModelFile(source));
		}
		finally
		{
			release.countDown();
		}
		IProject other = factory.create();
		activate(other);
		assertThat(coordinator.isActive(target)).isFalse();

		coordinator.addLoadedModel(target, loaded, "bracket");

		assertThat(project.getTopLevelModels()).hasSize(1);
		assertThat(other.getTopLevelModels()).isEmpty();
	}

	@Test
	void anImportIsRefusedBeforeReadingAnythingWhenTheProjectCannotTakeIt()
	{
		sessionOf(project).beginSlice();
		assertThatThrownBy(coordinator::importTarget).isInstanceOf(IllegalStateException.class);
		sessionOf(project).endSlice();

		project.setProjectPath(null);
		assertThatThrownBy(coordinator::importTarget)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("Save the project");
	}

	private static void awaitQuietly(CountDownLatch latch)
	{
		try
		{
			latch.await();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
	}

	@Test
	void aPastedStepModelKeepsItsStepFileUnderItsOwnName(@TempDir Path dir) throws Exception
	{
		Path source = step(dir, "box.step", "part lid 0\npart peg 30\n");
		coordinator.addModelFromFile(source, "box");
		Files.delete(source);

		coordinator.copyModel(0);
		int index = coordinator.pasteModel();

		IProjectModel pasted = project.getTopLevelModels().get(index);
		assertThat(pasted.getChildren()).extracting(part -> part.getOriginal().part()).containsExactly(0, 1);
		assertThat(originalOf(pasted.getChildren().get(1))).isEqualTo("part lid 0\npart peg 30\n");
		assertThat(pasted.getChildren().get(1).getOriginal().entryPath())
				.isEqualTo(project.getTopLevelModels().get(0).getChildren().get(1).getOriginal().entryPath())
				.endsWith("-box.step");
	}
}

