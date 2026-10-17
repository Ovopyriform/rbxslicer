package org.rbxslicer.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.rbxslicer.curaengine.arcus.ArcusMesh;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;

class SliceValidatorTest
{
	private final RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow(); // 210 x 150 x 100
	private final RbxPrintHead head = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();
	private final PrintContext context = new PrintContext("RBX01", printer, head,
			java.util.Arrays.asList(new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow(), null),
			true, false, false);

	/** A single-triangle mesh whose bounding box is {@code [x0,x1] x [y0,y1] x [z0,z1]}. */
	private static ArcusMesh mesh(String name, float x0, float y0, float z0, float x1, float y1, float z1)
	{
		return new ArcusMesh(name, new float[] { x0, y0, z0, x1, y0, z0, x1, y1, z1, x0, y1, z1 }, Map.of());
	}

	private static IProject projectWithModel(IProjectModel[] leafOut) throws Exception
	{
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		IProjectModel leaf = factory.createModel(java.nio.file.Path.of("cube.stl"), "cube");
		project.addModel(leaf);
		leafOut[0] = leaf;
		return project;
	}

	@Test
	void aModelInsideThePrintVolumeHasNoProblems() throws Exception
	{
		IProjectModel[] leaf = new IProjectModel[1];
		IProject project = projectWithModel(leaf);
		Map<IProjectModel, TriangleMesh> loaded = new IdentityHashMap<>();
		loaded.put(leaf[0], new TriangleMesh(new float[0]));

		assertThat(SliceValidator.validate(project, loaded, List.of(mesh("cube", 95, 65, 0, 115, 85, 20)), context, Map.of())).isEmpty();
	}

	@Test
	void aModelFlushAgainstTheWallsIsStillInside() throws Exception
	{
		IProjectModel[] leaf = new IProjectModel[1];
		IProject project = projectWithModel(leaf);
		Map<IProjectModel, TriangleMesh> loaded = new IdentityHashMap<>();
		loaded.put(leaf[0], new TriangleMesh(new float[0]));

		// the Prepare view clamps a model flush to the volume; float rounding must not trip the check
		assertThat(SliceValidator.validate(project, loaded, List.of(mesh("cube", -0.0001f, 0, 0, 210.0001f, 150, 5)), context, Map.of())).isEmpty();
	}

	@Test
	void eachAxisPastTheVolumeIsNamedInTheMessage() throws Exception
	{
		IProjectModel[] leaf = new IProjectModel[1];
		IProject project = projectWithModel(leaf);
		Map<IProjectModel, TriangleMesh> loaded = new IdentityHashMap<>();
		loaded.put(leaf[0], new TriangleMesh(new float[0]));

		List<String> problems = SliceValidator.validate(project, loaded, List.of(mesh("big", -5, 100, 0, 215, 160, 20)), context, Map.of());

		assertThat(problems).hasSize(1);
		assertThat(problems.get(0)).contains("'big'").contains("X -5.0 to 215.0").contains("Y 100.0 to 160.0").doesNotContain("Z ");
	}

	@Test
	void heightIsLimitedByThePrintVolumeMinusTheHeadsZReduction() throws Exception
	{
		RbxPrintHead tallerHead = new PrintHeadLibraryManager(null).findById("RBXDV-S1").orElseThrow(); // reduces height by 4 mm
		PrintContext withHead = new PrintContext("RBX01", printer, tallerHead, java.util.Arrays.asList((org.rbxslicer.material.RbxMaterial) null, null), true, false, false);
		IProjectModel[] leaf = new IProjectModel[1];
		IProject project = projectWithModel(leaf);
		Map<IProjectModel, TriangleMesh> loaded = new IdentityHashMap<>();
		loaded.put(leaf[0], new TriangleMesh(new float[0]));
		float usable = printer.getPrintVolumeHeightMm() - tallerHead.getZReductionMm();

		assertThat(tallerHead.getZReductionMm()).as("fixture: this head really reduces height").isPositive();
		assertThat(SliceValidator.validate(project, loaded, List.of(mesh("fits", 10, 10, 0, 20, 20, usable)), withHead, Map.of())).isEmpty();
		assertThat(SliceValidator.validate(project, loaded, List.of(mesh("tall", 10, 10, 0, 20, 20, usable + 1)), withHead, Map.of()))
				.singleElement().asString().contains("Z 0.0 to").contains("'tall'");
		// the same model is fine on a head that costs no height
		assertThat(SliceValidator.validate(project, loaded, List.of(mesh("tall", 10, 10, 0, 20, 20, usable + 1)), context, Map.of())).isEmpty();
	}

	@Test
	void aModelWhoseFileCouldNotBeReadIsReportedInsteadOfSilentlyDropped() throws Exception
	{
		IProjectModel[] leaf = new IProjectModel[1];
		IProject project = projectWithModel(leaf);

		List<String> problems = SliceValidator.validate(project, new IdentityHashMap<>(), List.of(), context, Map.of());

		assertThat(problems).singleElement().asString().contains("'cube'").contains("could not be read");
	}

	private static final Map<String, String> RAFT = Map.of("adhesion_type", "raft", "raft_base_thickness", "0.3",
			"raft_interface_layers", "2", "raft_interface_thickness", "0.15", "raft_surface_layers", "1",
			"raft_surface_thickness", "0.1", "raft_airgap", "0.25"); // 0.3 + 2 x 0.15 + 0.1 + 0.25 = 0.95

	private List<String> validateTop(float top, Map<String, String> settings) throws Exception
	{
		IProjectModel[] leaf = new IProjectModel[1];
		IProject project = projectWithModel(leaf);
		Map<IProjectModel, TriangleMesh> loaded = new IdentityHashMap<>();
		loaded.put(leaf[0], new TriangleMesh(new float[0]));
		return SliceValidator.validate(project, loaded, List.of(mesh("tall", 10, 10, 0, 20, 20, top)), context, settings);
	}

	@Test
	void aRaftReservesItsThicknessAndAirGapOutOfTheHeight() throws Exception
	{
		assertThat(validateTop(99.05f, RAFT)).as("100 - 0.95 fits").isEmpty();
		assertThat(validateTop(99.2f, RAFT)).singleElement().asString().contains("'tall'").contains("raft");
		assertThat(validateTop(99.2f, Map.of())).as("the same model without a raft is fine").isEmpty();
	}

	@Test
	void theRaftAllowanceOnlyAppliesWhileTheAdhesionIsARaft() throws Exception
	{
		Map<String, String> skirt = new java.util.HashMap<>(RAFT);
		skirt.put("adhesion_type", "skirt");

		assertThat(validateTop(99.2f, skirt)).isEmpty();
	}

	@Test
	void aSpiralisedPrintReservesOneLayerHeight() throws Exception
	{
		Map<String, String> spiral = Map.of("magic_spiralize", "true", "layer_height", "0.3");

		assertThat(validateTop(99.7f, spiral)).as("100 - 0.3 fits").isEmpty();
		assertThat(validateTop(99.9f, spiral)).singleElement().asString().contains("'tall'");
	}
}
