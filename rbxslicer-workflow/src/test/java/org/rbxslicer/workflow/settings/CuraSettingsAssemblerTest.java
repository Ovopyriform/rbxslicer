package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.curaengine.arcus.ArcusExtruderSettings;
import org.rbxslicer.curaengine.arcus.ArcusMesh;
import org.rbxslicer.curaengine.arcus.SliceRequest;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.mesh.ProjectMeshLoader;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.ProfileResolver;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.workflow.PrintContext;

class CuraSettingsAssemblerTest
{
	private final PrintProfileLibraryManager profileLibrary = new PrintProfileLibraryManager(null);
	private final RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
	private final RbxPrintHead head = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();
	private final RbxMaterial material = new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow();

	@Test
	void everySchemaSettingWithALiteralDefaultLandsInTheGlobalMap(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		// Every schema id with a literal default (all but reset_flow_duration) must be resolvable
		// somewhere in the global map — connect mode has no fallback (see CuraValueFormatter's javadoc).
		for (String id : CuraSettingSchema.allSettingIds())
		{
			if (CuraSettingSchema.get(id).orElseThrow().defaultValue() == null)
				continue;
			assertThat(request.globalSettings()).as("missing global default for %s", id).containsKey(id);
		}
	}

	@Test
	void profileDensityAndWallWidthReachTheEngineSettingsItActuallyReads(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest draft = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes),
				profileLibrary.resolveEffective("RBX01-SM", "draft").orElseThrow(), context, "test");
		SliceRequest fine = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes),
				profileLibrary.resolveEffective("RBX01-SM", "fine").orElseThrow(), context, "test");

		// draft is 20% density at 0.8 mm lines, fine is 40% at the base's infill width — they must differ
		assertThat(Double.parseDouble(draft.globalSettings().get("infill_line_distance"))).isEqualTo(4.0, org.assertj.core.api.Assertions.within(1e-9));
		assertThat(draft.globalSettings().get("infill_line_distance")).isNotEqualTo(fine.globalSettings().get("infill_line_distance"));
		assertThat(draft.globalSettings().get("wall_line_width_0")).isEqualTo(draft.globalSettings().get("wall_line_width")).isEqualTo("0.8");
		assertThat(draft.globalSettings().get("wall_line_width_x")).isEqualTo("0.8");
	}

	/**
	 * The bundled profiles set the parent keys (speeds, support pattern, skin expansion) and Cura's
	 * formulas hand them down to the children CuraEngine reads; left at their schema defaults the
	 * children silently ignored the profile.
	 */
	@Test
	void parentSettingsOfTheBundledProfileReachTheChildrenTheEngineReads(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();

		Map<String, String> global = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test").globalSettings();

		Map<String, Object> profile = resolved.getSettings();
		for (String[] childAndParent : new String[][] {
				{"speed_support_infill", "speed_support"},
				{"speed_wall_0_roofing", "speed_wall_0"},
				{"support_roof_pattern", "support_interface_pattern"},
				{"top_skin_expand_distance", "expand_skins_expand_distance"},
				{"top_skin_preshrink", "skin_preshrink"}})
			assertThat(global.get(childAndParent[0])).as(childAndParent[0])
					.isEqualTo(CuraValueFormatter.format(childAndParent[1], profile.get(childAndParent[1])));
		// and they really are not the schema's own defaults
		assertThat(global.get("speed_support_infill")).isNotEqualTo("60");
		assertThat(global.get("top_skin_expand_distance")).isNotEqualTo("1");
	}

	/**
	 * Robox's {@code before_print}/{@code after_print} macros own heating and homing, and its
	 * firmware and the post-processor read E/D as per-move amounts — CuraEngine's own defaults
	 * (Ultimaker start/end gcode, M109/M190, absolute E) would corrupt a print.
	 */
	@Test
	void bundledPrinterDefinitionOverridesCuraMachineDefaultsThatWouldCorruptARoboxPrint(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		Map<String, String> global = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test").globalSettings();

		assertThat(global).containsEntry("relative_extrusion", "true");
		assertThat(global).containsEntry("machine_start_gcode", "").containsEntry("machine_end_gcode", "");
		assertThat(global).containsEntry("material_print_temp_prepend", "false")
				.containsEntry("material_print_temp_wait", "false")
				.containsEntry("material_bed_temp_wait", "false")
				.containsEntry("machine_nozzle_temp_enabled", "false");
		assertThat(global).containsEntry("machine_max_feedrate_x", "500").containsEntry("machine_max_feedrate_z", "90");
		assertThat(global).containsEntry("meshfix_maximum_resolution", "0.01");
	}

	@Test
	void printProfileOverridesThePrinterDefinitionsCuraSettings(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		RbxPrinter withClashingLayerHeight = new RbxPrinter(printer.getId(), printer.getName(), printer.getEditions(),
				printer.getCompatibleHeads(), printer.getPrintVolumeWidthMm(), printer.getPrintVolumeDepthMm(),
				printer.getPrintVolumeHeightMm(), Map.of("layer_height", 0.99));
		PrintContext context = new PrintContext("RBX01", withClashingLayerHeight, head, java.util.Arrays.asList(material, null), true, false, false);

		Map<String, String> global = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test").globalSettings();

		// the profile is the more specific layer: a later draft profile can coarsen meshfix etc. this way
		assertThat(global.get("layer_height")).isNotEqualTo("0.99").isEqualTo(String.valueOf(resolved.getSettings().get("layer_height")));
	}

	@Test
	void everyCuraSettingInTheBundledPrinterDefinitionsIsKnownToTheSchema()
	{
		for (RbxPrinter bundled : new PrinterDefinitionLibrary().getAll())
			for (String key : bundled.getCuraSettings().keySet())
				assertThat(CuraSettingSchema.get(key)).as("%s.curaSettings key %s", bundled.getId(), key).isPresent();
	}

	/**
	 * CuraEngine shifts every mesh by (machine_width/2, machine_depth/2) unless the machine is
	 * centre-origin, but this reactor's meshes are in bed-corner coordinates — so the shift is
	 * cancelled, or a model prints half a bed away from where it was placed.
	 */
	@Test
	void meshPositionCancelsCuraEnginesBedCentreShift(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		Map<String, String> global = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test").globalSettings();

		assertThat(global).containsEntry("machine_center_is_zero", "false");
		assertThat(Double.parseDouble(global.get("mesh_position_x"))).isEqualTo(-printer.getPrintVolumeWidthMm() / 2.0);
		assertThat(Double.parseDouble(global.get("mesh_position_y"))).isEqualTo(-printer.getPrintVolumeDepthMm() / 2.0);
	}

	/** Robox applies its calibrated nozzle offsets in firmware; Cura baking them in shifts the print. */
	@Test
	void nozzleOffsetsAreNotSentToCuraEngine(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(head.getNozzles().get(0).getDefaultXOffsetMm()).as("fixture: this head really has an offset").isNotZero();
		for (ArcusExtruderSettings extruder : request.extruders())
		{
			assertThat(extruder.settings()).doesNotContainKeys("machine_nozzle_offset_x", "machine_nozzle_offset_y");
			assertThat(request.globalSettings().get("machine_nozzle_offset_x")).isEqualTo("0");
		}
	}

	@Test
	void machineExtruderCountLandsInGlobalNotPerExtruder(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.globalSettings().get("machine_extruder_count")).isEqualTo(String.valueOf(head.getNozzles().size()));
		assertThat(request.extruders()).hasSize(head.getNozzles().size());
	}

	@Test
	void eachExtruderCarriesItsOwnNozzleGeometry(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		for (ArcusExtruderSettings extruder : request.extruders())
		{
			String expectedSize = CuraValueFormatter.format("machine_nozzle_size",
					(double) head.getNozzles().get(extruder.id()).getDiameterMm());
			assertThat(extruder.settings().get("machine_nozzle_size")).isEqualTo(expectedSize);
		}
	}

	@Test
	void meshCarriesItsExtruderAssignmentAsAPerObjectSetting(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.meshes()).hasSize(1);
		ArcusMesh mesh = request.meshes().get(0);
		assertThat(mesh.settings()).containsEntry("extruder_nr", "0");
		assertThat(mesh.vertices()).hasSize(9);
	}

	@Test
	void nestedGroupTransformComposesOntoTheLeafsOwnTransform(@TempDir Path tempDir) throws Exception
	{
		RbxProjectFactory factory = new RbxProjectFactory();

		Path stl = tempDir.resolve("tri.stl");
		Files.write(stl, binaryStlTriangle());

		IProjectModel leaf = factory.createModel(stl, "tri");
		leaf.setExtruder(0);
		leaf.applyTransform(new ModelTransformData(1, 0, 0, 1, 1, 1, 0, 0, 0)); // +1 on local X

		IProjectModel group = factory.createGroup(List.of(leaf), new ModelTransformData(10, 0, 0, 1, 1, 1, 0, 0, 0)); // +10 on local X

		IProject project = factory.create();
		project.addModel(group);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);

		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.meshes()).hasSize(1);
		float[] vertices = request.meshes().get(0).vertices();
		// original vertex (0,0,0) -> +1 (leaf transform) -> +10 (group transform) = 11
		assertThat(vertices[0]).isEqualTo(11f);
	}

	@Test
	void gcodeFlavorIsVolumetricToMatchRoboxFirmwareAndThePostprocessor(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.globalSettings().get("machine_gcode_flavor")).isEqualTo("RepRap (Volumetric)");
	}

	@Test
	void perExtruderCalibrationScalarsAreIndependentPerExtruder(@TempDir Path tempDir) throws Exception
	{
		// RLH-PVA-NT001 is the one bundled material exercising both non-unity scalars
		// (filamentMultiplier=1.05, feedRateMultiplier=1.2) — see rbxslicer-material's bundled set.
		// RBX-PLA-BK001 has both scalars at 1.0, so whichever train it feeds must come out unscaled.
		// PLA is loaded on E and PVA on D; on RBX01-DM nozzle 0 is D and nozzle 1 is E, so PVA's scalars
		// belong to Cura extruder 0.
		MaterialLibraryManager materialLibrary = new MaterialLibraryManager(null);
		RbxMaterial pla = materialLibrary.findById("RBX-PLA-BK001").orElseThrow();
		RbxMaterial pva = materialLibrary.findById("RLH-PVA-NT001").orElseThrow();
		RbxPrintHead dualMaterialHead = new PrintHeadLibraryManager(null).findById("RBX01-DM").orElseThrow();

		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-DM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, dualMaterialHead, java.util.Arrays.asList(pla, pva), true, true, false); // index 0 = E, 1 = D

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		String plaTrainFlow = request.extruders().get(1).settings().get("wall_0_material_flow");
		String pvaTrainFlow = request.extruders().get(0).settings().get("wall_0_material_flow");
		String pvaTrainSpeed = request.extruders().get(0).settings().get("speed_infill");
		double baselineFlow = Double.parseDouble(request.globalSettings().get("wall_0_material_flow"));
		double baselineSpeed = Double.parseDouble(request.globalSettings().get("speed_infill"));

		assertThat(plaTrainFlow).as("the E nozzle's own material scalar (1.0) is a no-op").isNull();
		assertThat(pvaTrainFlow).isEqualTo(CuraValueFormatter.format("wall_0_material_flow", baselineFlow * pva.getFilamentMultiplier()));
		assertThat(pvaTrainSpeed).isEqualTo(CuraValueFormatter.format("speed_infill", baselineSpeed * pva.getFeedRateMultiplier()));
	}

	@Test
	void partCoolingFollowsEachExtrudersMaterialNotTheHeadProfile(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager materialLibrary = new MaterialLibraryManager(null);
		RbxMaterial pla = materialLibrary.findById("RBX-PLA-BK001").orElseThrow();
		RbxMaterial abs = materialLibrary.findById("RBX-ABS-BK091").orElseThrow();
		RbxPrintHead dualMaterialHead = new PrintHeadLibraryManager(null).findById("RBX01-DM").orElseThrow();

		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-DM", "normal").orElseThrow();
		// index 0 = E, 1 = D; on RBX01-DM nozzle 0 is D and nozzle 1 is E
		PrintContext context = new PrintContext("RBX01", printer, dualMaterialHead, java.util.Arrays.asList(pla, abs), true, true, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		Map<String, String> absTrain = request.extruders().get(0).settings(); // D = ABS
		Map<String, String> plaTrain = request.extruders().get(1).settings(); // E = PLA
		assertThat(plaTrain.get("cool_fan_speed_max")).isEqualTo(CuraValueFormatter.format("cool_fan_speed_max", 100.0));
		assertThat(absTrain.get("cool_fan_speed_max")).isEqualTo(CuraValueFormatter.format("cool_fan_speed_max", 40.0));
		assertThat(absTrain.get("cool_fan_full_layer")).isEqualTo(CuraValueFormatter.format("cool_fan_full_layer", 3));
		// bridge_fan_speed is global in Cura: the highest of the two reels (PLA 100, ABS 60)
		assertThat(request.globalSettings().get("bridge_fan_speed")).isEqualTo(CuraValueFormatter.format("bridge_fan_speed", 100.0));
	}

	@Test
	void anExplicitProfileFanValueBeatsTheMaterialEndToEnd(@TempDir Path tempDir) throws Exception
	{
		RbxMaterial pla = new MaterialLibraryManager(null).findById("RBX-PLA-BK001").orElseThrow();
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile base = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		// what a project's settingOverrides / a user profile layers on top of the resolved profile
		RbxPrintProfile withUserFan = ProfileResolver.resolve(base, new RbxPrintProfile("user", "user", "RBX01-SM",
				Map.of("cool_fan_speed_max", 20.0, "bridge_fan_speed", 30.0), null, null));
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(pla, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), withUserFan, context, "test");

		// the profile's value reaches the engine through the global map; the material must not shadow it
		// with a per-extruder one (CuraEngine reads an extruder's own value before falling back to global)
		assertThat(request.globalSettings().get("cool_fan_speed_max")).isEqualTo(CuraValueFormatter.format("cool_fan_speed_max", 20.0));
		assertThat(request.globalSettings().get("bridge_fan_speed")).isEqualTo(CuraValueFormatter.format("bridge_fan_speed", 30.0));
		assertThat(request.extruders().get(0).settings()).doesNotContainKeys("cool_fan_speed_max");
		// an unset key still comes from the material
		assertThat(request.extruders().get(0).settings().get("cool_fan_speed_min"))
				.isEqualTo(CuraValueFormatter.format("cool_fan_speed_min", 100.0));
	}

	@Test
	void meshVerticesReachArcusMeshUnmodifiedInTheSameZUpFrame(@TempDir Path tempDir) throws Exception
	{
		// rbxslicer-mesh's local frame already is CuraEngine's own frame (both right-handed,
		// Z-up) — pins that no axis swap is ever reintroduced between the two.
		RbxProjectFactory factory = new RbxProjectFactory();
		Path stl = tempDir.resolve("distinct-axes.stl");
		Files.write(stl, binaryStlTriangleWithDistinctAxes());

		IProjectModel model = factory.createModel(stl, "tri");
		model.setExtruder(0);
		IProject project = factory.create();
		project.addModel(model);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		TriangleMesh loaded = meshes.values().iterator().next();

		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.meshes().get(0).vertices()).containsExactly(loaded.vertices());
	}

	@Test
	void leafModelsInGcodeOrderSkipsLeavesWithNoResolvableMesh(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);

		List<IProjectModel> ordered = CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes);

		assertThat(ordered).hasSize(1);
	}

	/**
	 * A spiralised print on the single-material head can be sent through its coarse nozzle: every
	 * feature and the mesh itself must name train 1, or CuraEngine pins the bottom layers, skirt or
	 * the mesh's own extruder back on the fine nozzle.
	 */
	@Test
	void spiralisedPrintOnTheCoarseNozzleRoutesEveryFeatureAndTheMeshToThatTrain(@TempDir Path tempDir) throws Exception
	{
		IProject project = oneModelProject(tempDir);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile coarse = org.rbxslicer.project.ProjectProfileCatalog.applyOverrides(
				profileLibrary.resolveEffective("RBX01-SM", "normal").orElseThrow(),
				Map.of("magic_spiralize", true, "wall_extruder_nr", 1));
		PrintContext context = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes,
				CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), coarse, context, "test");

		assertThat(request.meshes().get(0).settings()).containsEntry("extruder_nr", "1");
		for (String key : List.of("wall_extruder_nr", "wall_0_extruder_nr", "wall_x_extruder_nr", "infill_extruder_nr",
				"top_bottom_extruder_nr", "roofing_extruder_nr", "support_extruder_nr", "adhesion_extruder_nr"))
			assertThat(request.globalSettings()).as(key).containsEntry(key, "1");
		// train 1 is the head's 0.8 mm nozzle
		assertThat(Double.parseDouble(request.extruders().get(1).settings().get("machine_nozzle_size")))
				.isEqualTo(0.8, org.assertj.core.api.Assertions.within(1e-6));
	}

	/**
	 * Dual extruder, dual nozzle: nozzle 0 is D and nozzle 1 is E, and a nozzle index is the Cura
	 * extruder train — so a model on extruder 0 (E) must slice as train 1 and one on extruder 1 (D) as
	 * train 0, with walls/skin/infill following each mesh rather than pinned to one nozzle.
	 */
	@Test
	void dualMaterialHeadSlicesEachModelOnItsExtrudersNozzleAndLetsFeaturesFollowTheMesh(@TempDir Path tempDir) throws Exception
	{
		RbxPrintHead dm = new PrintHeadLibraryManager(null).findById("RBX01-DM").orElseThrow();
		IProject project = twoModelProject(tempDir, 0, 1);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-DM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, dm, java.util.Arrays.asList(material, material), true, true, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.globalSettings().get("machine_extruder_count")).isEqualTo("2");
		assertThat(request.meshes().get(0).settings()).containsEntry("extruder_nr", "1");
		assertThat(request.meshes().get(1).settings()).containsEntry("extruder_nr", "0");
		for (String key : List.of("wall_extruder_nr", "wall_0_extruder_nr", "wall_x_extruder_nr", "top_bottom_extruder_nr",
				"roofing_extruder_nr", "infill_extruder_nr"))
			assertThat(request.globalSettings().get(key)).as(key).isEqualTo("-1");
	}

	/** Both models on the same extruder of a dual head is a single-material print: every feature pins to that nozzle. */
	@Test
	void dualMaterialHeadWithOneExtruderInUsePinsEveryFeatureToItsNozzle(@TempDir Path tempDir) throws Exception
	{
		RbxPrintHead dm = new PrintHeadLibraryManager(null).findById("RBX01-DM").orElseThrow();
		IProject project = twoModelProject(tempDir, 1, 1);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBX01-DM", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, dm, java.util.Arrays.asList(material, material), true, true, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		for (String key : List.of("wall_extruder_nr", "infill_extruder_nr", "support_extruder_nr", "adhesion_extruder_nr"))
			assertThat(request.globalSettings().get(key)).as(key).isEqualTo("0"); // D is nozzle 0
	}

	/** Dual extruder, single nozzle: a model assigned to D has no nozzle of its own, so it must still land on train 0. */
	@Test
	void singleNozzleHeadSlicesAModelAssignedToTheAbsentExtruderOnTheOnlyTrain(@TempDir Path tempDir) throws Exception
	{
		RbxPrintHead single = new PrintHeadLibraryManager(null).findById("RBXDV-S3").orElseThrow();
		IProject project = twoModelProject(tempDir, 1, 1);
		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);
		RbxPrintProfile resolved = profileLibrary.resolveEffective("RBXDV-S3", "normal").orElseThrow();
		PrintContext context = new PrintContext("RBX01", printer, single, java.util.Arrays.asList(material, material), true, true, false);

		SliceRequest request = CuraSettingsAssembler.assemble(project, meshes, CuraSettingsAssembler.leafModelsInGcodeOrder(project, meshes), resolved, context, "test");

		assertThat(request.extruders()).hasSize(1);
		for (ArcusMesh mesh : request.meshes())
			assertThat(mesh.settings()).containsEntry("extruder_nr", "0");
	}

	private IProject twoModelProject(Path tempDir, int firstExtruder, int secondExtruder) throws Exception
	{
		RbxProjectFactory factory = new RbxProjectFactory();
		Path stl = tempDir.resolve("tri-" + System.nanoTime() + ".stl");
		Files.write(stl, binaryStlTriangle());

		IProject project = factory.create();
		int[] extruders = { firstExtruder, secondExtruder };
		for (int i = 0; i < extruders.length; i++)
		{
			IProjectModel model = factory.createModel(stl, "tri" + i);
			model.setExtruder(extruders[i]);
			project.addModel(model);
		}
		return project;
	}

	private IProject oneModelProject(Path tempDir) throws Exception
	{
		RbxProjectFactory factory = new RbxProjectFactory();
		Path stl = tempDir.resolve("tri-" + System.nanoTime() + ".stl");
		Files.write(stl, binaryStlTriangle());

		IProject project = factory.create();
		IProjectModel model = factory.createModel(stl, "tri");
		model.setExtruder(0);
		project.addModel(model);
		return project;
	}

	private static byte[] binaryStlTriangle()
	{
		java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(80 + 4 + 50).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		buffer.position(80);
		buffer.putInt(1);
		buffer.putFloat(0f).putFloat(0f).putFloat(0f);
		for (float v : new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 })
			buffer.putFloat(v);
		buffer.putShort((short) 0);
		return buffer.array();
	}

	private static byte[] binaryStlTriangleWithDistinctAxes()
	{
		// every coordinate distinct so an X/Y or Y/Z swap anywhere in the pipeline is detectable
		java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(80 + 4 + 50).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		buffer.position(80);
		buffer.putInt(1);
		buffer.putFloat(0f).putFloat(0f).putFloat(0f);
		for (float v : new float[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 })
			buffer.putFloat(v);
		buffer.putShort((short) 0);
		return buffer.array();
	}
}
