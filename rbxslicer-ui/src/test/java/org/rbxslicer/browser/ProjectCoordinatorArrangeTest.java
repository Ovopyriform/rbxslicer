package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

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
import org.rbxslicer.mesh.arrange.ArrangeItem;
import org.rbxslicer.mesh.arrange.ArrangeOptions.Anchor;
import org.rbxslicer.mesh.arrange.ArrangeOptions.RotationMode;
import org.rbxslicer.mesh.arrange.ArrangeResult;
import org.rbxslicer.mesh.arrange.BedArranger;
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
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSession;
import org.rbxslicer.project.manager.ProjectSummary;
import org.rbxslicer.settings.ArrangePreferences;
import org.rbxslicer.workflow.SliceWorkflow;

/**
 * {@link ProjectCoordinator#arrange()} against a real {@code RbxProject} saved through a real
 * {@code RbxprojWriter} (so every model's mesh resolves through {@code openContent()} as in the app)
 * on a 210 × 150 × 140 bed, judged by where the models' meshes actually end up in the world.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectCoordinatorArrangeTest
{
	private static final double TOLERANCE = 1e-3;
	private static final double SPACING = 2.5;
	private static final double BED_WIDTH = 210, BED_DEPTH = 150;

	@Mock private ProjectManager projectManager;
	@Mock private PrinterPanelCoordinator panelCoordinator;
	@Mock private PrinterSubsystem subsystem;
	@Mock private RegisteredPrinter printer;
	@Mock private PrinterState printerState;
	@Mock private SliceWorkflow sliceWorkflow;
	@Mock private MaterialLibraryManager materialLibrary;
	@Mock private PrintingPreferences printingPreferences;
	@Mock private IProjectReader projectReader;

	private final RbxProjectFactory factory = new RbxProjectFactory();
	private final String prefsPath = "/org/rbxslicer/test/arrange-" + UUID.randomUUID();
	private ArrangePreferences arrangePreferences;
	private ProjectCoordinator coordinator;
	private ProjectSession session;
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
		session = new ProjectSession(new ProjectSummary("printer-a", Path.of("/tmp/a.rbxproj"), "name", null), project);

		ReelState reel0 = mock(ReelState.class);
		when(reel0.getEepromState()).thenReturn(EEPROMState.PROGRAMMED);
		when(printerState.getReel0()).thenReturn(reel0);
		when(printer.getState()).thenReturn(printerState);
		when(printerState.getHead()).thenReturn(new HeadState(EEPROMState.NOT_PRESENT, null, null, false, null));
		when(printer.getIdentity()).thenReturn("printer-a");
		RbxPrinter definition = mock(RbxPrinter.class);
		when(definition.getPrintVolumeWidthMm()).thenReturn((int) BED_WIDTH);
		when(definition.getPrintVolumeDepthMm()).thenReturn((int) BED_DEPTH);
		when(definition.getPrintVolumeHeightMm()).thenReturn(140);
		when(printer.getDefinition()).thenReturn(Optional.of(definition));
		when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));
		when(projectManager.getActiveSession(printer)).thenReturn(session);
		doAnswer(i -> {
			new RbxprojWriter().write(project, projectPath);
			return null;
		}).when(projectManager).saveProject(any());

		arrangePreferences = new ArrangePreferences(Preferences.userRoot().node(prefsPath));
		coordinator = new ProjectCoordinator(projectManager, panelCoordinator, subsystem,
				new PrintProfileLibraryManager(null), factory, sliceWorkflow, materialLibrary, printingPreferences,
				arrangePreferences, projectReader, mock(NotificationCoordinator.class));
		coordinator.setStateSink(json -> {});
	}

	@AfterEach
	void tearDown() throws BackingStoreException
	{
		Preferences.userRoot().node(prefsPath).removeNode();
	}

	/** A closed 12-triangle box from {@code (0, 0, 0)}, {@code width × depth × 10}. */
	private static float[] box(float width, float depth)
	{
		float[][] c = { { 0, 0, 0 }, { width, 0, 0 }, { width, depth, 0 }, { 0, depth, 0 },
				{ 0, 0, 10 }, { width, 0, 10 }, { width, depth, 10 }, { 0, depth, 10 } };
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

	private Path stl(Path dir, String name, float width, float depth) throws IOException
	{
		Path file = dir.resolve(name + ".stl");
		StlMeshWriter.writeBinary(new TriangleMesh(box(width, depth)), file);
		return file;
	}

	/** An STL of two boxes {@code size} wide, 30 mm apart along X — splits into a two-part group. */
	private Path twoBoxes(Path dir, String name, float size) throws IOException
	{
		float[] a = box(size, size);
		float[] all = new float[a.length * 2];
		System.arraycopy(a, 0, all, 0, a.length);
		for (int i = 0; i < a.length; i += 3)
		{
			all[a.length + i] = a[i] + 30f;
			all[a.length + i + 1] = a[i + 1];
			all[a.length + i + 2] = a[i + 2];
		}
		Path file = dir.resolve(name + ".stl");
		StlMeshWriter.writeBinary(new TriangleMesh(all), file);
		return file;
	}

	private int add(Path file, String name) throws IOException
	{
		return coordinator.addModelFromFile(file, name);
	}

	/** The world mesh of {@code leaf}: its own transform, then (for a part) {@code frame}'s. */
	private static TriangleMesh worldMesh(IProjectModel leaf, ModelTransformData frame) throws IOException
	{
		try (InputStream in = leaf.openContent())
		{
			TriangleMesh placed = MeshTransform.apply(StlMeshReader.read(in), leaf.getTransform());
			return frame == null ? placed : MeshTransform.apply(placed, frame);
		}
	}

	/** World bounds of a top-level node as the slicer would place it. */
	private static MeshBounds world(IProjectModel node) throws IOException
	{
		if (node.getChildren().isEmpty())
			return worldMesh(node, null).bounds();
		return union(node.getChildren().stream().map(part -> {
			try
			{
				return worldMesh(part, node.getTransform()).bounds();
			}
			catch (IOException e)
			{
				throw new java.io.UncheckedIOException(e);
			}
		}).toList());
	}

	private static MeshBounds union(List<MeshBounds> boxes)
	{
		float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
		for (MeshBounds b : boxes)
		{
			minX = Math.min(minX, b.minX());
			minY = Math.min(minY, b.minY());
			minZ = Math.min(minZ, b.minZ());
			maxX = Math.max(maxX, b.maxX());
			maxY = Math.max(maxY, b.maxY());
			maxZ = Math.max(maxZ, b.maxZ());
		}
		return new MeshBounds(minX, minY, minZ, maxX, maxY, maxZ);
	}

	private List<MeshBounds> worlds() throws IOException
	{
		List<MeshBounds> out = new ArrayList<>();
		for (IProjectModel m : project.getTopLevelModels())
			out.add(world(m));
		return out;
	}

	private static void assertInsideBed(MeshBounds b)
	{
		assertThat((double) b.minX()).isGreaterThanOrEqualTo(-TOLERANCE);
		assertThat((double) b.minY()).isGreaterThanOrEqualTo(-TOLERANCE);
		assertThat((double) b.maxX()).isLessThanOrEqualTo(BED_WIDTH + TOLERANCE);
		assertThat((double) b.maxY()).isLessThanOrEqualTo(BED_DEPTH + TOLERANCE);
	}

	/** Axis-aligned boxes are at least {@code gap} apart if separated by that much along X or Y. */
	private static void assertApart(MeshBounds a, MeshBounds b, double gap)
	{
		double dx = Math.max(a.minX() - b.maxX(), b.minX() - a.maxX());
		double dy = Math.max(a.minY() - b.maxY(), b.minY() - a.maxY());
		assertThat(Math.max(dx, dy)).as("gap between %s and %s", a, b).isGreaterThanOrEqualTo(gap - TOLERANCE);
	}

	private static double distance(TriangleMesh a, TriangleMesh b)
	{
		double best = Double.POSITIVE_INFINITY;
		float[] va = a.vertices(), vb = b.vertices();
		for (int i = 0; i < va.length; i += 3)
			for (int j = 0; j < vb.length; j += 3)
				best = Math.min(best, Math.hypot(va[i] - vb[j], va[i + 1] - vb[j + 1]));
		return best;
	}

	@Test
	void modelsPiledOnTheSameSpot_endUpApartAndInsideTheBed_changingOnlyXYAndTurn(@TempDir Path dir) throws IOException
	{
		add(stl(dir, "a", 40, 25), "a");
		add(stl(dir, "b", 30, 30), "b");
		add(stl(dir, "c", 55, 12), "c");
		add(stl(dir, "d", 18, 44), "d");
		List<ModelTransformData> before = project.getTopLevelModels().stream().map(IProjectModel::getTransform).toList();

		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.placed()).isEqualTo(4);
		assertThat(outcome.unplaced()).isEmpty();
		List<MeshBounds> boxes = worlds();
		for (int i = 0; i < boxes.size(); i++)
		{
			assertInsideBed(boxes.get(i));
			assertThat((double) boxes.get(i).minZ()).as("still resting on the bed").isCloseTo(0.0, within(TOLERANCE));
			for (int j = i + 1; j < boxes.size(); j++)
				assertApart(boxes.get(i), boxes.get(j), SPACING);
			ModelTransformData was = before.get(i), now = project.getTopLevelModels().get(i).getTransform();
			assertThat(now.z).isEqualTo(was.z);
			assertThat(new double[] { now.xScale, now.yScale, now.zScale, now.rotationLean, now.rotationTwist })
					.containsExactly(was.xScale, was.yScale, was.zScale, was.rotationLean, was.rotationTwist);
			assertThat(now.rotationTurn).isIn(0.0, 90.0);
		}
		verify(projectManager, atLeastOnce()).saveProject(any());
	}

	@Test
	void aGroupSplitFromOneModel_movesAsOneBlock_itsPartsNeverTouched(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRotation(RotationMode.NONE);
		add(twoBoxes(dir, "pair", 10), "pair");
		add(stl(dir, "cube", 20, 20), "cube");
		IProjectModel group = project.getTopLevelModels().get(0);
		assertThat(group.getChildren()).hasSize(2);
		TriangleMesh p0 = worldMesh(group.getChildren().get(0), group.getTransform());
		TriangleMesh p1 = worldMesh(group.getChildren().get(1), group.getTransform());
		double offsetBefore = p1.bounds().minX() - p0.bounds().minX();

		coordinator.arrange();

		TriangleMesh q0 = worldMesh(group.getChildren().get(0), group.getTransform());
		TriangleMesh q1 = worldMesh(group.getChildren().get(1), group.getTransform());
		assertThat((double) (q1.bounds().minX() - q0.bounds().minX())).isCloseTo(offsetBefore, within(TOLERANCE));
		assertThat((double) (q1.bounds().minY() - q0.bounds().minY())).isCloseTo(0.0, within(TOLERANCE));
		assertThat(group.getChildren()).allSatisfy(part -> assertThat(part.getTransform().x).isZero());
		assertApart(world(group), world(project.getTopLevelModels().get(1)), SPACING);
		assertInsideBed(world(group));
	}

	@Test
	void anElementTooBigForTheBed_isReportedByName_andLeftWhereItWas(@TempDir Path dir) throws IOException
	{
		add(stl(dir, "huge", 400, 400), "huge");
		add(stl(dir, "small", 20, 20), "small");
		add(stl(dir, "other", 30, 10), "other");
		ModelTransformData huge = project.getTopLevelModels().get(0).getTransform();

		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.unplaced()).containsExactly("huge");
		assertThat(outcome.placed()).isEqualTo(2);
		ModelTransformData now = project.getTopLevelModels().get(0).getTransform();
		assertThat(new double[] { now.x, now.y, now.z, now.rotationTurn }).containsExactly(huge.x, huge.y, huge.z, huge.rotationTurn);
		assertInsideBed(world(project.getTopLevelModels().get(1)));
		assertInsideBed(world(project.getTopLevelModels().get(2)));
	}

	@Test
	void theAnchorPreference_decidesWhereTheClusterSits(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setAnchor(Anchor.FRONT_LEFT);
		add(stl(dir, "a", 40, 25), "a");
		add(stl(dir, "b", 30, 30), "b");

		coordinator.arrange();

		MeshBounds cluster = union(worlds());
		assertThat((double) cluster.minX()).isCloseTo(0.0, within(TOLERANCE));
		assertThat((double) cluster.minY()).isCloseTo(0.0, within(TOLERANCE));

		arrangePreferences.setAnchor(Anchor.BACK_RIGHT);
		coordinator.arrange();

		cluster = union(worlds());
		assertThat((double) cluster.maxX()).isCloseTo(BED_WIDTH, within(TOLERANCE));
		assertThat((double) cluster.maxY()).isCloseTo(BED_DEPTH, within(TOLERANCE));
	}

	@Test
	void theSpacingPreference_isTheGapBetweenModels(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setSpacingMm(12);
		add(stl(dir, "a", 40, 25), "a");
		add(stl(dir, "b", 30, 30), "b");
		add(stl(dir, "c", 55, 12), "c");

		coordinator.arrange();

		List<MeshBounds> boxes = worlds();
		for (int i = 0; i < boxes.size(); i++)
			for (int j = i + 1; j < boxes.size(); j++)
				assertApart(boxes.get(i), boxes.get(j), 12);
	}

	private IProjectModel addUserGroup(Path dir, ModelTransformData groupTransform, double... memberX) throws IOException
	{
		List<IProjectModel> members = new ArrayList<>();
		for (int i = 0; i < memberX.length; i++)
		{
			IProjectModel member = factory.createModel(stl(dir, "m" + i, 10, 10), "m" + i);
			member.applyTransform(new ModelTransformData(memberX[i], 0, 0, 1, 1, 1, 0, 0, 0));
			members.add(member);
		}
		IProjectModel group = factory.createGroup(members, groupTransform, GroupOrigin.USER);
		group.setModelName("Pair");
		project.addModel(group);
		new RbxprojWriter().write(project, projectPath); // stores each member, so openContent() resolves
		return group;
	}

	@Test
	void aUserGroup_withRegroupOff_movesAsOneBlock(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(false);
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 1, 1, 1, 0, 0, 0);
		IProjectModel group = addUserGroup(dir, frame, 0, 4);
		List<ModelTransformData> members = group.getChildren().stream().map(IProjectModel::getTransform).toList();
		add(stl(dir, "cube", 25, 25), "cube");

		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.placed()).isEqualTo(2);
		assertThat(group.getChildren()).extracting(IProjectModel::getTransform).containsExactlyElementsOf(members);
		assertThat(group.getTransform()).isNotEqualTo(frame);
	}

	@Test
	void aUserGroup_withRegroupOn_hasItsMembersPackedSeparately_andTheyStayInTheGroup(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(true);
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 2, 2, 2, 0, 0, 0);
		IProjectModel group = addUserGroup(dir, frame, 0, 4); // two overlapping 10 mm boxes, doubled in the world

		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.placed()).isEqualTo(2);
		assertThat(project.getTopLevelModels()).containsExactly(group);
		assertThat(group.getChildren()).hasSize(2);
		assertThat(group.getTransform()).as("the group itself is never moved").isEqualTo(frame);
		MeshBounds a = worldMesh(group.getChildren().get(0), frame).bounds();
		MeshBounds b = worldMesh(group.getChildren().get(1), frame).bounds();
		assertApart(a, b, SPACING);
		assertInsideBed(a);
		assertInsideBed(b);
		assertThat((double) a.minZ()).isCloseTo(0.0, within(TOLERANCE));
		// Two 20 mm boxes in the world, centred as a pair: the first, then the second 3 mm (the
		// 2.5 mm gap rounded up to a whole 1 mm cell) beyond it — so the group's 2x scale was
		// undone when carrying each world move back into the group.
		double left = (BED_WIDTH - (20 + 3 + 20)) / 2, front = (BED_DEPTH - 20) / 2;
		assertThat(new double[] { a.minX(), a.minY(), a.maxX(), a.maxY() })
				.containsExactly(new double[] { left, front, left + 20, front + 20 }, within(TOLERANCE));
		assertThat(new double[] { b.minX(), b.minY(), b.maxX(), b.maxY() })
				.containsExactly(new double[] { left + 23, front, left + 43, front + 20 }, within(TOLERANCE));
	}

	@Test
	void aLockedUserGroup_withRegroupOn_movesAsOneBlockLikeASplitGroup(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(true);
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 1, 1, 1, 0, 0, 0);
		IProjectModel group = addUserGroup(dir, frame, 0, 4);
		group.setLocked(true);
		List<ModelTransformData> members = group.getChildren().stream().map(IProjectModel::getTransform).toList();
		add(stl(dir, "cube", 25, 25), "cube");

		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.placed()).as("the group and the cube: two blocks").isEqualTo(2);
		assertThat(group.getChildren()).as("members stay put inside the group").extracting(IProjectModel::getTransform)
				.containsExactlyElementsOf(members);
		assertThat(group.getTransform()).as("the group itself moved").isNotEqualTo(frame);
	}

	@Test
	void anUnlockedUserGroup_withRegroupOn_stillHasItsMembersPackedSeparately_afterUnlocking(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(true);
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 1, 1, 1, 0, 0, 0);
		IProjectModel group = addUserGroup(dir, frame, 0, 4);
		group.setLocked(true);
		group.setLocked(false);

		coordinator.arrange();

		assertThat(group.getTransform()).as("the group is never moved when its members are packed on their own").isEqualTo(frame);
	}

	@Test
	void aUserGroupHoldingAGroup_withRegroupOn_packsTheInnerGroupAsOneBlock(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(true);
		IProjectModel p0 = factory.createModel(stl(dir, "p0", 10, 10), "p0");
		IProjectModel p1 = factory.createModel(stl(dir, "p1", 10, 10), "p1");
		ModelTransformData p1Place = new ModelTransformData(30, 0, 0, 1, 1, 1, 0, 0, 0);
		p1.applyTransform(p1Place);
		ModelTransformData pairPlace = new ModelTransformData(5, 5, 0, 1, 1, 1, 0, 0, 0);
		IProjectModel pair = factory.createGroup(List.of(p0, p1), pairPlace, GroupOrigin.SPLIT);
		pair.setModelName("pair");
		IProjectModel cube = factory.createModel(stl(dir, "cube", 10, 10), "cube");
		cube.applyTransform(new ModelTransformData(0, 40, 0, 1, 1, 1, 0, 0, 0));
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 1, 1, 1, 0, 0, 0);
		IProjectModel group = factory.createGroup(List.of(pair, cube), frame, GroupOrigin.USER);
		group.setModelName("All");
		project.addModel(group);
		new RbxprojWriter().write(project, projectPath); // stores each leaf, so openContent() resolves

		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.placed()).isEqualTo(2); // the inner group and the cube
		assertThat(project.getTopLevelModels()).containsExactly(group);
		assertThat(group.getChildren()).containsExactly(pair, cube);
		assertThat(group.getTransform()).as("the outer group is never moved").isEqualTo(frame);
		assertThat(p1.getTransform()).as("the inner group's pieces never come apart").isSameAs(p1Place);
		MeshBounds first = innerWorld(p0, pair, frame);
		MeshBounds second = innerWorld(p1, pair, frame);
		MeshBounds cubeBox = worldMesh(cube, frame).bounds();
		assertThat((double) (second.minX() - first.minX())).isCloseTo(30.0, within(TOLERANCE)); // still 30 mm along X
		assertThat((double) (second.minY() - first.minY())).isCloseTo(0.0, within(TOLERANCE));
		// The packer works on real shadows, so the cube may sit in the gap between the two pieces —
		// but never nearer either than the spacing, and everything stays on the bed.
		assertApart(first, cubeBox, SPACING);
		assertApart(second, cubeBox, SPACING);
		assertInsideBed(union(List.of(first, second)));
		assertInsideBed(cubeBox);
	}

	/** A leaf of {@code inner} placed under its own transform, then {@code inner}'s, then {@code frame}'s. */
	private static MeshBounds innerWorld(IProjectModel leaf, IProjectModel inner, ModelTransformData frame) throws IOException
	{
		return MeshTransform.apply(worldMesh(leaf, inner.getTransform()), frame).bounds();
	}

	@Test
	void aUserGroupMemberCarriedThroughATurnedAndScaledGroup_endsUpSeparatedAndInside(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(true);
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 1.5, 1.5, 1.5, 30, 0, 0);
		IProjectModel group = addUserGroup(dir, frame, 0, 4);

		List<ArrangeItem> items = new ArrayList<>();
		for (IProjectModel member : group.getChildren())
			items.add(ArrangeItem.of(member.getModelName(), true, List.of(worldMesh(member, frame))));
		ArrangeResult expected = BedArranger.arrange(items, BED_WIDTH, BED_DEPTH, arrangePreferences.options());

		coordinator.arrange();

		TriangleMesh a = worldMesh(group.getChildren().get(0), frame);
		TriangleMesh b = worldMesh(group.getChildren().get(1), frame);
		// Each member's world box is centred where the packer put it, whatever turn it was given.
		for (int i = 0; i < 2; i++)
		{
			MeshBounds actual = (i == 0 ? a : b).bounds();
			assertThat((actual.minX() + actual.maxX()) / 2.0).isCloseTo(expected.placements().get(i).centreX(), within(1e-2));
			assertThat((actual.minY() + actual.maxY()) / 2.0).isCloseTo(expected.placements().get(i).centreY(), within(1e-2));
		}
		assertThat(group.getTransform()).isEqualTo(frame);
		assertThat(distance(a, b)).as("no corner of one is nearer the other than the spacing")
				.isGreaterThanOrEqualTo(SPACING - TOLERANCE);
		assertInsideBed(a.bounds());
		assertInsideBed(b.bounds());
		assertThat((double) union(List.of(a.bounds(), b.bounds())).minZ()).isCloseTo(0.0, within(TOLERANCE));
	}

	@Test
	void aUserGroupInALeaningGroup_isNeverTurned_butStillPackedApart(@TempDir Path dir) throws IOException
	{
		arrangePreferences.setRegroupUserGroups(true);
		arrangePreferences.setRotation(RotationMode.FINE_15);
		ModelTransformData frame = new ModelTransformData(100, 75, 0, 1, 1, 1, 0, 20, 0);
		IProjectModel group = addUserGroup(dir, frame, 0, 4);
		double zBefore = world(group).minZ();

		coordinator.arrange();

		assertThat(group.getChildren()).allSatisfy(m -> assertThat(m.getTransform().rotationTurn).isZero());
		assertThat((double) world(group).minZ()).as("the world height of the lowest point is kept").isCloseTo(zBefore, within(TOLERANCE));
		assertApart(worldMesh(group.getChildren().get(0), frame).bounds(), worldMesh(group.getChildren().get(1), frame).bounds(), 0);
	}

	@Test
	void withNoActiveProject_arrangeIsNotFound()
	{
		when(projectManager.getActiveSession(printer)).thenReturn(null);

		assertThatThrownBy(() -> coordinator.arrange()).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void withNoKnownBuildVolume_arrangeIsAConflict()
	{
		when(printer.getDefinition()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.arrange()).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("build volume");
	}

	@Test
	void aProjectBeingSliced_refusesToBeArranged(@TempDir Path dir) throws IOException
	{
		add(stl(dir, "a", 20, 20), "a");
		session.beginSlice();

		assertThatThrownBy(() -> coordinator.arrange()).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void anEmptyProject_arrangesNothingAndSavesNothing()
	{
		ProjectCoordinator.ArrangeOutcome outcome = coordinator.arrange();

		assertThat(outcome.placed()).isZero();
		assertThat(outcome.unplaced()).isEmpty();
	}

	@Test
	void arrangePreferences_roundTripAsTheWireCarriesThem()
	{
		var json = coordinator.setArrangePreferences(7.5, "fine", "backLeft", true);

		assertThat(json.path("spacingMm").asDouble()).isEqualTo(7.5);
		assertThat(json.path("rotation").asText()).isEqualTo("fine");
		assertThat(json.path("anchor").asText()).isEqualTo("backLeft");
		assertThat(json.path("regroupUserGroups").asBoolean()).isTrue();
		assertThat(coordinator.arrangePreferencesJson()).isEqualTo(json);
	}

	@Test
	void aBadArrangePreference_changesNothing()
	{
		coordinator.setArrangePreferences(5.0, null, null, null);

		assertThatThrownBy(() -> coordinator.setArrangePreferences(9.0, "sideways", null, true))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.setArrangePreferences(25.0, null, null, null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.setArrangePreferences(null, null, "middle", null))
				.isInstanceOf(IllegalArgumentException.class);

		assertThat(arrangePreferences.getSpacingMm()).isEqualTo(5.0);
		assertThat(arrangePreferences.isRegroupUserGroups()).isFalse();
	}

	@Test
	void defaults_matchTheLegacyLayout()
	{
		assertThat(arrangePreferences.getSpacingMm()).isEqualTo(2.5);
		assertThat(arrangePreferences.getRotation()).isEqualTo(RotationMode.QUARTER);
		assertThat(arrangePreferences.getAnchor()).isEqualTo(Anchor.CENTRE);
		assertThat(arrangePreferences.isRegroupUserGroups()).isFalse();
	}
}
