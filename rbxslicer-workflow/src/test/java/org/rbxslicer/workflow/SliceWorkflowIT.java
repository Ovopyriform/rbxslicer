package org.rbxslicer.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.curaengine.CuraEngineDistribution;
import org.rbxslicer.curaengine.CuraEngineManifest;
import org.rbxslicer.curaengine.arcus.SliceResult;
import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.ProfileRef;
import org.rbxslicer.workflow.postprocess.PostProcessorFactory;

/**
 * Drives a real CuraEngine binary end to end — the one proof {@code SliceWorkflowTest}'s fake
 * engine cannot offer: that {@code CuraSettingsAssembler}'s ~740-key settings map actually
 * satisfies real CuraEngine in {@code connect} mode, which (unlike the CLI's {@code -j} flag) has
 * no settings-default fallback at all (see {@code rbxslicer-curaengine}'s CLAUDE.md). Needs a
 * locally-built {@code rbxslicer-curaengine} natives jar — {@code mvn verify -Pnative} (see this
 * module's CLAUDE.md "Build wiring" note on keeping that install fresh).
 */
class SliceWorkflowIT
{
	@Test
	void realCuraEngineSlicesARealCubeIntoARealRbxproj(@TempDir Path tempDir) throws Exception
	{
		SlicedCube sliced = slice(tempDir, "RBX01-SM", "draft");

		assertThat(sliced.outcome().status()).as(sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(sliced.outcome().roboxiserResult().isSuccess()).isTrue();
		assertThat(sliced.robox()).contains("G1");
		assertThat(sliced.robox()).contains(";#Statistics:");
		assertCuraEmittedRoboxCompatibleOutput(sliced.rawCura());
	}

	/**
	 * Several projects slice at once in the app, each on its own thread, each spawning its own
	 * CuraEngine over its own loopback Arcus port. Slices of different projects must not collide on
	 * ports, temp files or shared post-processor state: each gets its own gcode, and a cube placed at
	 * a different spot per project prints where it was placed, not where a neighbour's went.
	 */
	@Test
	void differentProjectsSliceConcurrentlyWithoutInterfering(@TempDir Path tempDir) throws Exception
	{
		double[][] placements = { { 95, 65 }, { 5, 5 }, { 185, 125 } };
		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(placements.length);
		try
		{
			java.util.List<java.util.concurrent.Future<SlicedCube>> running = new java.util.ArrayList<>();
			for (double[] at : placements)
			{
				Path dir = Files.createDirectories(tempDir.resolve("at" + (int) at[0]));
				running.add(pool.submit(() -> slice(dir, "RBX01-SM", "draft", at[0], at[1])));
			}

			for (int i = 0; i < placements.length; i++)
			{
				SlicedCube sliced = running.get(i).get(5, java.util.concurrent.TimeUnit.MINUTES);
				assertThat(sliced.outcome().status()).as("project %d: %s", i, sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
				assertThat(sliced.robox()).as("project %d", i).contains(";#Statistics:");
				assertThat(curaBounds(sliced.rawCura(), "X")).as("project %d: X", i)
						.isCloseTo(placements[i][0] + 10, org.assertj.core.data.Offset.offset(1.0));
				assertThat(curaBounds(sliced.rawCura(), "Y")).as("project %d: Y", i)
						.isCloseTo(placements[i][1] + 10, org.assertj.core.data.Offset.offset(1.0));
			}
		}
		finally
		{
			pool.shutdownNow();
		}
	}

	/**
	 * Every bundled head, not just the one the test above uses: the unvalved RBXDV heads store a
	 * bare-scalar {@code ejectionVolume} that profile validation and the post-processor adapter
	 * both used to reject, so they could not slice at all — and nothing noticed, because no test
	 * sliced them.
	 */
	@Test
	void everyBundledHeadSlicesAtNormalQuality(@TempDir Path tempDir) throws Exception
	{
		for (String headId : java.util.List.of("RBX01-SM", "RBX01-DM", "RBX01-S2", "RBXDV-S1", "RBXDV-S3"))
		{
			SlicedCube sliced = slice(Files.createDirectories(tempDir.resolve(headId)), headId, "normal");

			assertThat(sliced.outcome().status()).as("%s: %s", headId, sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
			assertThat(sliced.robox()).as(headId).contains(";#Statistics:");
			assertCuraEmittedRoboxCompatibleOutput(sliced.rawCura());
		}
	}

	/**
	 * Where a model is placed in the project is where it prints. CuraEngine shifts meshes by half
	 * the bed and bakes in nozzle offsets unless told otherwise, so this places a cube centred on
	 * the bed (the Prepare view's default), and in both far corners, and checks Cura's own reported
	 * bounding box is centred on the cube — before the fix the centred cube printed ~90 mm away,
	 * off the bed, and the corner cube landed mid-bed.
	 */
	@Test
	void aModelPrintsWhereItWasPlaced(@TempDir Path tempDir) throws Exception
	{
		double[][] placements = { { 95, 65 }, { 5, 5 }, { 185, 125 } }; // cube spans [x, x+20] x [y, y+20]
		for (double[] at : placements)
		{
			SlicedCube sliced = slice(Files.createDirectories(tempDir.resolve("at" + (int) at[0])), "RBX01-SM", "normal", at[0], at[1]);

			assertThat(sliced.outcome().status()).as("cube at %s,%s: %s", at[0], at[1], sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
			assertThat(curaBounds(sliced.rawCura(), "X")).as("cube at %s,%s: X", at[0], at[1]).isCloseTo(at[0] + 10, org.assertj.core.data.Offset.offset(1.0));
			assertThat(curaBounds(sliced.rawCura(), "Y")).as("cube at %s,%s: Y", at[0], at[1]).isCloseTo(at[1] + 10, org.assertj.core.data.Offset.offset(1.0));
		}
	}

	/**
	 * Two meshes on different extruders of a dual-material head must each print on their own nozzle.
	 * The bundled {@code RBX01-DM} profile names one fixed nozzle for walls/skin/infill, which — sent to
	 * CuraEngine unchanged — pinned both meshes to it: no tool change, everything in one material.
	 * Extruder 0 is E, which on that head is nozzle 1 (nozzle 0 is D), so the E mesh must print under
	 * {@code T1} and the D mesh under {@code T0}.
	 */
	@Test
	void dualMaterialHeadPrintsEachModelOnItsOwnNozzle(@TempDir Path tempDir) throws Exception
	{
		Path stlPath = tempDir.resolve("cube.stl");
		Files.write(stlPath, binaryStlCube(20f));
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("IT Two");
		project.setPrinterModelId("RBX01");
		for (int extruder = 0; extruder < 2; extruder++)
		{
			IProjectModel model = factory.createModel(stlPath, "cube" + extruder);
			model.setExtruder(extruder);
			model.applyTransform(new ModelTransformData(40 + 80 * extruder, 65, 0, 1, 1, 1, 0, 0, 0));
			project.addModel(model);
		}

		SlicedCube sliced = slice(tempDir, "RBX01-DM", "normal", project, java.util.Map.of(), true, true);
		assertThat(sliced.outcome().status()).as(sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);

		java.util.Map<String, java.util.Set<String>> toolsPerMesh = new java.util.HashMap<>();
		String tool = null;
		for (String line : sliced.rawCura().split("\n"))
		{
			if (line.matches("T\\d+"))
				tool = line;
			else if (line.startsWith(";MESH:cube"))
				toolsPerMesh.computeIfAbsent(line.substring(6), k -> new java.util.HashSet<>()).add(tool);
		}
		assertThat(toolsPerMesh.get("cube0")).as("mesh on extruder 0 (E = nozzle 1)").containsExactly("T1");
		assertThat(toolsPerMesh.get("cube1")).as("mesh on extruder 1 (D = nozzle 0)").containsExactly("T0");
	}

	/** Midpoint of Cura's {@code ;MIN<axis>}/{@code ;MAX<axis>} header — the skirt is symmetric, so this is the model's centre. */
	private static double curaBounds(String rawCura, String axis)
	{
		double min = Double.NaN;
		double max = Double.NaN;
		for (String line : rawCura.lines().limit(40).toList())
		{
			if (line.startsWith(";MIN" + axis + ":"))
				min = Double.parseDouble(line.substring(6));
			if (line.startsWith(";MAX" + axis + ":"))
				max = Double.parseDouble(line.substring(6));
		}
		assertThat(min).as("Cura header ;MIN%s", axis).isNotNaN();
		assertThat(max).as("Cura header ;MAX%s", axis).isNotNaN();
		return (min + max) / 2;
	}

	/**
	 * The Prepare view's brim pick stores {@code adhesion_type=brim} plus a {@code brim_line_count}
	 * override; the profiles' own count is 0, which prints no brim. Pins that the engine honours the
	 * count, i.e. that the override is what puts the lines on the bed.
	 */
	/**
	 * The part-cooling fan follows the loaded reel: the same cube, head and profile cool differently
	 * for PLA (full fan) and ABS (a low ceiling, so it does not warp). Reads CuraEngine's own
	 * {@code M106} words, i.e. what the engine actually did with the per-extruder settings.
	 *
	 * <p>Compares the fan in effect at the start of each layer, which is what the cooling settings
	 * govern. It deliberately does not assert on the highest {@code M106} anywhere in the file:
	 * CuraEngine briefly runs the infill directly under the top skin at 100% fan whatever the fan
	 * settings say (observed with every fan-related setting forced to 20%), so a file-wide maximum
	 * says nothing about whether the material's settings reached the engine.
	 */
	@Test
	void thePartCoolingFanFollowsTheLoadedMaterial(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager materials = new MaterialLibraryManager(null);
		SlicedCube pla = slice(Files.createDirectories(tempDir.resolve("pla")), "RBX01-SM", "normal",
				buildProject(tempDir.resolve("pla"), 95, 65), java.util.Map.of(), true, false,
				materials.findById("RBX-PLA-BK001").orElseThrow());
		SlicedCube abs = slice(Files.createDirectories(tempDir.resolve("abs")), "RBX01-SM", "normal",
				buildProject(tempDir.resolve("abs"), 95, 65), java.util.Map.of(), true, false,
				materials.findById("RBX-ABS-BK091").orElseThrow());

		assertThat(pla.outcome().status()).as(pla.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(abs.outcome().status()).as(abs.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);

		java.util.Map<Integer, Double> plaFan = layerStartFan(pla.rawCura());
		java.util.Map<Integer, Double> absFan = layerStartFan(abs.rawCura());
		assertThat(plaFan).as("layers with a fan reading").hasSizeGreaterThan(10);

		// both ramp up from off on layer 0; PLA reaches full fan (255) by its full-speed layer (2) and stays there
		assertThat(plaFan.get(0)).as("PLA layer 0").isZero();
		assertThat(absFan.get(0)).as("ABS layer 0").isZero();
		plaFan.forEach((layer, fan) ->
		{
			if (layer >= 2)
				assertThat(fan).as("PLA fan at layer " + layer).isEqualTo(255.0);
		});
		// ABS never goes above its 40% ceiling (102 of 255) once it is at its own full-speed layer (3), and is not off
		absFan.forEach((layer, fan) ->
		{
			if (layer >= 3)
				assertThat(fan).as("ABS fan at layer " + layer).isBetween(1.0, 102.5);
		});
	}

	/** The fan speed ({@code M106 S}, 0 for {@code M107}) in effect at each layer's first {@code ;TYPE:} line. */
	private static java.util.Map<Integer, Double> layerStartFan(String rawCura)
	{
		java.util.Map<Integer, Double> fans = new java.util.TreeMap<>();
		double current = 0;
		int layer = -1;
		boolean recorded = false;
		for (String line : rawCura.lines().toList())
		{
			if (line.startsWith(";LAYER:"))
			{
				layer = Integer.parseInt(line.substring(";LAYER:".length()).strip());
				recorded = false;
			}
			else if (line.startsWith("M106 S"))
				current = Double.parseDouble(line.substring("M106 S".length()).strip());
			else if (line.startsWith("M107"))
				current = 0;
			else if (line.startsWith(";TYPE:") && layer >= 0 && !recorded)
			{
				fans.put(layer, current);
				recorded = true;
			}
		}
		return fans;
	}

	@Test
	void aBrimOverrideAddsBrimLines(@TempDir Path tempDir) throws Exception
	{
		SlicedCube noLines = slice(Files.createDirectories(tempDir.resolve("none")), "RBX01-SM", "normal", 95, 65,
				java.util.Map.of("adhesion_type", "brim"));
		SlicedCube fiveLines = slice(Files.createDirectories(tempDir.resolve("five")), "RBX01-SM", "normal", 95, 65,
				java.util.Map.of("adhesion_type", "brim", "brim_line_count", 5));

		assertThat(noLines.outcome().status()).as(noLines.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(fiveLines.outcome().status()).as(fiveLines.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(extrusionMovesIn(fiveLines.rawCura(), "SKIRT"))
				.as("skirt/brim extrusion moves with 5 brim lines vs. none")
				.isGreaterThan(extrusionMovesIn(noLines.rawCura(), "SKIRT"));
	}

	/**
	 * A spiralised print on the single-material head prints entirely with the nozzle the project
	 * chose: CuraEngine's own output selects only that train, and the post-processor's tool changes
	 * (which for this head come from the profile, not from Cura) never touch the other nozzle. Pins
	 * the whole route — bottom layers, wall and skirt, plus the first layer.
	 */
	@Test
	void aSpiralisedPrintOnTheSingleMaterialHeadUsesOnlyTheChosenNozzle(@TempDir Path tempDir) throws Exception
	{
		for (int nozzle = 0; nozzle < 2; nozzle++)
		{
			SlicedCube sliced = slice(Files.createDirectories(tempDir.resolve("nozzle" + nozzle)), "RBX01-SM", "normal", 95, 65,
					java.util.Map.of("magic_spiralize", true, "wall_extruder_nr", nozzle));
			assertThat(sliced.outcome().status()).as(sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);

			// CuraEngine only emits a T word when it leaves its default extruder, so train 0 shows no T0 at all
			assertThat(toolSelects(sliced.rawCura())).as("tools CuraEngine selected, nozzle " + nozzle)
					.doesNotContain("T" + (1 - nozzle));
			if (nozzle == 1)
				assertThat(toolSelects(sliced.rawCura())).containsExactly("T1");
			// from the first layer on: the before_print macro purges both nozzles whatever the print uses
			String printBody = sliced.robox().substring(sliced.robox().indexOf(";LAYER:0"));
			assertThat(extrudingMovesUnderTool(printBody, "T" + (1 - nozzle))).as("extruding moves on the other nozzle, nozzle " + nozzle)
					.isZero();
			assertThat(extrudingMovesUnderTool(printBody, "T" + nozzle)).as("extruding moves on the chosen nozzle")
					.isGreaterThan(100);
		}
	}

	/**
	 * There is no camera support yet, so nothing may pause the print for one: no selfie pause
	 * ({@code M1 C}) or camera-trigger block at a layer change (W-29).
	 */
	@Test
	void aPrintCarriesNoCameraPauses(@TempDir Path tempDir) throws Exception
	{
		SlicedCube sliced = slice(tempDir, "RBX01-SM", "normal");

		assertThat(sliced.outcome().status()).as(sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(sliced.robox()).doesNotContain("camera trigger");
		assertThat(sliced.robox().lines().map(SliceWorkflowIT::code)).doesNotContain("M1 C");
	}

	/**
	 * A spiral is one unbroken extrusion, so on a valved head its wall runs on a single open: the valve
	 * opens once when the wall starts and closes once at the end, not once per layer (W-29). Without
	 * camera support nothing at a layer boundary may close it.
	 */
	@Test
	void aSpiralisedWallRunsOnOneValveOpen(@TempDir Path tempDir) throws Exception
	{
		SlicedCube sliced = slice(tempDir, "RBX01-SM", "normal", 95, 65,
				java.util.Map.of("magic_spiralize", true, "wall_extruder_nr", 0));
		assertThat(sliced.outcome().status()).as(sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);

		// the first few layers are ordinary solid bottom; by layer 6 the wall is well under way, so the
		// valve is already open: no further open, and exactly one close — the one that ends the print
		java.util.List<String> lines = sliced.robox().lines().toList();
		int wall = IntStream.range(0, lines.size()).filter(i -> lines.get(i).startsWith(";LAYER:6 ")).findFirst().orElseThrow();
		int end = lines.indexOf(";End of Gcode"); // the after_print macro closes the valve again, outside the wall
		java.util.List<String> spiral = lines.subList(wall, end);

		assertThat(spiral.stream().map(SliceWorkflowIT::code).filter(l -> l.matches("G1 B1 F150\\b.*")).count())
				.as("valve opens once the wall is under way").isZero();
		assertThat(spiral.stream().map(SliceWorkflowIT::code).filter(l -> l.matches(".* B0\\b.*")).count())
				.as("valve closes before the wall ends").isEqualTo(1);
	}

	/**
	 * CuraEngine emits ironing as plain {@code ;TYPE:SKIN} at the end of the top layer, so to the
	 * post-processor it is just more skin extrusion: no new valve open, the extruder keeps metering the
	 * (tiny) ironing flow with the valve fully open, and the closing ramp, which spans the last
	 * {@code ejectionVolume} of extrusion, now falls on the tail of the ironing pass. The layers below are
	 * untouched. See {@code GCODE_POSTPROCESSING.md} "Ironing on valved heads".
	 */
	@Test
	void ironingOnAValvedHeadExtendsTheTopLayersRunAndClosesOverItsTail(@TempDir Path tempDir) throws Exception
	{
		SlicedCube off = slice(Files.createDirectories(tempDir.resolve("off")), "RBX01-SM", "normal", 95, 65,
				java.util.Map.of("ironing_enabled", false));
		SlicedCube on = slice(Files.createDirectories(tempDir.resolve("on")), "RBX01-SM", "normal", 95, 65,
				java.util.Map.of("ironing_enabled", true));
		assertThat(off.outcome().status()).as(off.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(on.outcome().status()).as(on.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(extrusionMovesIn(on.rawCura(), "SKIN")).as("engine really ironed").isGreaterThan(extrusionMovesIn(off.rawCura(), "SKIN"));

		java.util.List<String> offLines = off.robox().lines().toList();
		java.util.List<String> onLines = on.robox().lines().toList();

		// ironing is the top layer's business alone: every layer below prints exactly as without it
		assertThat(codeBeforeLastLayer(onLines)).as("gcode below the top layer").isEqualTo(codeBeforeLastLayer(offLines));

		// no retract separates the skin from the ironing pass, so it rides the run the layer already opened
		java.util.function.Predicate<String> isOpen = line -> code(line).matches("G1 B[\\d.]+ F150\\b.*");
		assertThat(onLines.stream().filter(isOpen).count()).as("valve opens with ironing")
				.isEqualTo(offLines.stream().filter(isOpen).count());

		java.util.List<String> offTop = topLayer(offLines);
		java.util.List<String> onTop = topLayer(onLines);
		java.util.function.Predicate<String> meteredByExtruder = line -> code(line).matches("G1 .*\\bE-?\\d.*");
		assertThat(onTop.stream().filter(meteredByExtruder).count()).as("extruder-metered moves in the top layer")
				.isGreaterThan(offTop.stream().filter(meteredByExtruder).count() + 100);

		// one closing ramp, from fully open to shut, which now runs along the ironing pass instead of the last few skin lines
		java.util.List<Double> ramp = valveWords(onTop);
		assertThat(ramp.get(0)).as("top layer opens fully").isEqualTo(1.0);
		for (int i = 1; i < ramp.size(); i++)
			assertThat(ramp.get(i)).as("B at valve word %d", i).isLessThanOrEqualTo(ramp.get(i - 1));
		assertThat(ramp.get(ramp.size() - 1)).as("valve left shut after the last ironing move").isZero();
		assertThat(ramp.size()).as("valve words in the closing ramp").isGreaterThan(valveWords(offTop).size() + 50);
	}

	/**
	 * Ironing has to slice and post-process on every bundled head, valved or not, single or dual
	 * material: it is a one-line change to the engine's settings, but the extra top-layer moves are the
	 * sort of input the nozzle close/open logic has been tripped up by before.
	 */
	@Test
	void ironingSlicesOnEveryBundledHead(@TempDir Path tempDir) throws Exception
	{
		for (String headId : java.util.List.of("RBX01-SM", "RBX01-DM", "RBX01-S2", "RBXDV-S1", "RBXDV-S3"))
		{
			SlicedCube sliced = slice(Files.createDirectories(tempDir.resolve(headId)), headId, "normal", 95, 65,
					java.util.Map.of("ironing_enabled", true));

			assertThat(sliced.outcome().status()).as("%s: %s", headId, sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
			assertThat(sliced.robox()).as(headId).contains(";#Statistics:");
		}
	}

	/**
	 * {@code RBXDV-S1}/{@code S3} have no valves, so there is nothing for a {@code B} word to act on:
	 * the print keeps Cura's retract/unretract moves, rewritten to exactly the profile's ejection
	 * volume, instead of the valved heads' open/close ramps. (The head used to be post-processed as if
	 * valved.)
	 */
	@Test
	void aValvelessHeadPrintsWithPlainRetractsAndNoValveWords(@TempDir Path tempDir) throws Exception
	{
		for (String headId : java.util.List.of("RBXDV-S1", "RBXDV-S3"))
		{
			SlicedCube sliced = slice(Files.createDirectories(tempDir.resolve(headId)), headId, "normal", 95, 65,
					java.util.Map.of("ironing_enabled", true));
			assertThat(sliced.outcome().status()).as("%s: %s", headId, sliced.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);

			java.util.List<String> all = sliced.robox().lines().toList();
			int firstLayer = IntStream.range(0, all.size()).filter(i -> all.get(i).startsWith(";LAYER:0")).findFirst().orElseThrow();
			java.util.List<String> print = topLayerEnd(all.subList(firstLayer, all.size()));
			assertThat(valveWords(print)).as("%s: valve words in the print itself (the macros still park the valve)", headId).isEmpty();

			// a standalone E move (no X/Y) is a retract or unretract; they come in matching +/- pairs of one fixed volume
			java.util.Set<Double> retractVolumes = new java.util.TreeSet<>();
			java.util.regex.Pattern lone = java.util.regex.Pattern.compile("G1 (?:F[\\d.]+ )?E(-?\\d+(?:\\.\\d+)?)");
			for (String line : print)
			{
				java.util.regex.Matcher m = lone.matcher(code(line));
				if (m.matches())
					retractVolumes.add(Double.parseDouble(m.group(1)));
			}
			assertThat(retractVolumes).as("%s: standalone E moves", headId).hasSize(2);
			assertThat(retractVolumes.iterator().next()).as("%s: retract", headId).isNegative();
			assertThat(retractVolumes.stream().mapToDouble(Double::doubleValue).sum()).as("%s: unretract undoes retract", headId).isZero();
		}
	}

	/** {@code lines} up to the start of the {@code after_print} macro. */
	private static java.util.List<String> topLayerEnd(java.util.List<String> lines)
	{
		return lines.subList(0, IntStream.range(0, lines.size()).filter(i -> lines.get(i).contains("Macro Start - after_print")).findFirst().orElseThrow());
	}

	/** The gcode on a line, its {@code ;} comment and surrounding whitespace dropped. */
	private static String code(String line)
	{
		return line.split(";", 2)[0].strip();
	}

	/** The top layer's gcode, from the last {@code ;LAYER:} marker to the start of the {@code after_print} macro. */
	private static java.util.List<String> topLayer(java.util.List<String> lines)
	{
		int lastLayer = IntStream.range(0, lines.size()).filter(i -> lines.get(i).startsWith(";LAYER:")).max().orElseThrow();
		int end = IntStream.range(lastLayer, lines.size()).filter(i -> lines.get(i).contains("Macro Start - after_print")).findFirst().orElseThrow();
		return lines.subList(lastLayer, end);
	}

	/** The value of every {@code B} word in {@code lines}, in order. */
	private static java.util.List<Double> valveWords(java.util.List<String> lines)
	{
		java.util.regex.Pattern bWord = java.util.regex.Pattern.compile("\\bB(\\d+(?:\\.\\d+)?)");
		java.util.List<Double> words = new java.util.ArrayList<>();
		for (String line : lines)
		{
			java.util.regex.Matcher b = bWord.matcher(code(line));
			if (b.find())
				words.add(Double.parseDouble(b.group(1)));
		}
		return words;
	}

	/** Every non-blank, non-comment line before the last {@code ;LAYER:} marker. */
	private static java.util.List<String> codeBeforeLastLayer(java.util.List<String> lines)
	{
		int lastLayer = IntStream.range(0, lines.size()).filter(i -> lines.get(i).startsWith(";LAYER:")).max().orElseThrow();
		return lines.subList(0, lastLayer).stream().map(SliceWorkflowIT::code).filter(l -> !l.isEmpty()).toList();
	}

	/** Extruding moves ({@code E} or {@code D} word) made while {@code tool} is the selected tool. */
	private static long extrudingMovesUnderTool(String gcode, String tool)
	{
		long moves = 0;
		String current = null;
		for (String line : gcode.split("\n"))
		{
			String code = line.split(";", 2)[0].strip();
			if (code.matches("T\\d+"))
				current = code;
			else if (tool.equals(current) && code.matches("G1 .*\\b[ED]-?\\d.*"))
				moves++;
		}
		return moves;
	}

	/** The distinct tool-select words ({@code T0}, {@code T1}) in {@code gcode}, comments stripped. */
	private static java.util.Set<String> toolSelects(String gcode)
	{
		return gcode.lines().map(l -> l.split(";", 2)[0].strip()).filter(l -> l.matches("T\\d+"))
				.collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
	}

	/**
	 * {@code SliceValidator} reserves height for a raft, so that must be how far the engine really
	 * lifts the print: the raw gcode's top has to land within a layer of the cube's top plus the
	 * allowance computed from the very settings that were sent.
	 */
	@Test
	void aRaftLiftsThePrintByTheValidatorsAllowance(@TempDir Path tempDir) throws Exception
	{
		for (String quality : new String[] { "draft", "normal", "fine" })
		{
			SlicedCube raft = slice(Files.createDirectories(tempDir.resolve(quality)), "RBX01-SM", quality, 95, 65,
					java.util.Map.of("adhesion_type", "raft"));
			assertThat(raft.outcome().status()).as(raft.outcome().message()).isEqualTo(SliceStatus.SUCCEEDED);
			double allowance = SliceValidator.heightAllowance(raft.settings());
			double layer = Double.parseDouble(raft.settings().get("layer_height")); // the engine rounds the top to a whole layer

			assertThat(allowance).as(quality + " allowance").isGreaterThan(0.5);
			assertThat(maxZ(raft.rawCura())).as(quality + " top of the raft print")
					.isCloseTo(20 + allowance, org.assertj.core.api.Assertions.within(layer + 0.01));
		}
	}

	private static double maxZ(String raw)
	{
		return raw.lines().filter(l -> l.startsWith(";MAXZ:")).mapToDouble(l -> Double.parseDouble(l.substring(6))).findFirst().orElseThrow();
	}

	/** Extruding moves between {@code ;TYPE:<type>} and the next {@code ;TYPE:} marker, over the whole job. */
	private static long extrusionMovesIn(String raw, String type)
	{
		long moves = 0;
		boolean inType = false;
		for (String line : raw.split("\n"))
		{
			if (line.startsWith(";TYPE:"))
				inType = line.equals(";TYPE:" + type);
			else if (inType && line.matches("G1 .*\\bE-?\\d.*"))
				moves++;
		}
		return moves;
	}

	/** One run of the real pipeline: the outcome, CuraEngine's raw gcode, and the final Robox gcode. */
	private record SlicedCube(SliceOutcome outcome, String rawCura, String robox, java.util.Map<String, String> settings)
	{
	}

	private SlicedCube slice(Path dir, String headId, String qualityId) throws Exception
	{
		return slice(dir, headId, qualityId, 95, 65); // centred on the 210x150 bed, the Prepare view's default
	}

	/** {@code (x, y)} is where the cube's local origin is placed — the cube spans {@code [x, x+20] x [y, y+20]}. */
	private SlicedCube slice(Path dir, String headId, String qualityId, double x, double y) throws Exception
	{
		return slice(dir, headId, qualityId, x, y, java.util.Map.of());
	}

	private SlicedCube slice(Path dir, String headId, String qualityId, double x, double y,
			java.util.Map<String, Object> overrides) throws Exception
	{
		return slice(dir, headId, qualityId, buildProject(dir, x, y), overrides, true, false);
	}

	private SlicedCube slice(Path dir, String headId, String qualityId, IProject project,
			java.util.Map<String, Object> overrides, boolean eFitted, boolean dFitted) throws Exception
	{
		return slice(dir, headId, qualityId, project, overrides, eFitted, dFitted,
				new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow());
	}

	private SlicedCube slice(Path dir, String headId, String qualityId, IProject project,
			java.util.Map<String, Object> overrides, boolean eFitted, boolean dFitted, RbxMaterial material) throws Exception
	{
		assertThat(CuraEngineDistribution.isAvailable())
				.as("rbxslicer-curaengine natives-<classifier> must be on the test classpath — see this module's CLAUDE.md")
				.isTrue();

		project.setSelectedProfile(new ProfileRef(headId, qualityId));
		project.setSettingOverrides(overrides);
		Path rbxprojPath = dir.resolve("cube.rbxproj");

		RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
		RbxPrintHead head = new PrintHeadLibraryManager(null).findById(headId).orElseThrow();
		PrintContext printContext = new PrintContext("RBX01", printer, head,
				java.util.Arrays.asList(material, dFitted ? material : null), eFitted, dFitted, false);

		CuraEngineManifest manifest = CuraEngineDistribution.manifest();
		ISliceEngine realEngine = ArcusSliceEngine.resolveDefault();
		// CuraEngine's own output, before post-processing — what the machine settings actually changed
		String[] rawCuraGcode = { null };
		java.util.Map<String, String> sentSettings = new java.util.HashMap<>();
		ISliceEngine engine = (request, progress) ->
		{
			sentSettings.putAll(request.globalSettings());
			SliceResult result = realEngine.slice(request, progress);
			rawCuraGcode[0] = result.gcode();
			return result;
		};
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), dir);
		SliceWorkflow workflow = new SliceWorkflow(new PrintProfileLibraryManager(null), reader,
				new PostProcessorFactory(new MacroExpander(new MacroLibrary())), engine, manifest);

		SliceOutcome outcome = workflow.run(new SliceJob(project, rbxprojPath, printContext, dir.resolve("work"), false),
				() -> false, percent -> { });

		String robox = outcome.status() == SliceStatus.SUCCEEDED ? Files.readString(reader.readGcode(rbxprojPath).orElseThrow()) : "";
		return new SlicedCube(outcome, rawCuraGcode[0], robox, sentSettings);
	}

	/**
	 * CuraEngine's own output — before post-processing — has to be what Robox expects: the Robox
	 * {@code before_print}/{@code after_print} macros own homing and heating (so Cura must not
	 * add its own start/end gcode or M109/M190 waits), and firmware plus the post-processor read
	 * E as a per-move amount (so extrusion must be relative, not a running total).
	 */
	private static void assertCuraEmittedRoboxCompatibleOutput(String raw)
	{
		assertThat(raw).as("raw CuraEngine gcode").isNotBlank();

		assertThat(raw.lines().map(String::strip).filter(line -> line.matches("(G28|M109|M190)\\b.*|G1 Z15\\b.*")))
				.as("homing/heat-wait lines from Cura's own start/end gcode or temperature prepend")
				.isEmpty();
		assertThat(raw).as("relative extrusion mode switched on").contains("M83");

		// absolute E would climb to the job's total volume (thousands of mm^3 for this cube)
		java.util.regex.Matcher extrusion = java.util.regex.Pattern.compile("^G1 .*\\bE(-?\\d+(?:\\.\\d+)?)", java.util.regex.Pattern.MULTILINE).matcher(raw);
		double largestMove = 0;
		while (extrusion.find())
			largestMove = Math.max(largestMove, Math.abs(Double.parseDouble(extrusion.group(1))));
		assertThat(largestMove).as("largest single E word — a running total means absolute extrusion").isLessThan(100.0);
	}

	private IProject buildProject(Path tempDir, double x, double y) throws Exception
	{
		Path stlPath = tempDir.resolve("cube.stl");
		Files.write(stlPath, binaryStlCube(20f));

		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("IT Cube");
		project.setPrinterModelId("RBX01");
		project.setSelectedProfile(new ProfileRef("RBX01-SM", "draft"));

		IProjectModel model = factory.createModel(stlPath, "cube");
		model.setExtruder(0);
		model.applyTransform(new ModelTransformData(x, y, 0, 1, 1, 1, 0, 0, 0));
		project.addModel(model);

		return project;
	}

	/** A watertight, consistently-wound (outward CCW) axis-aligned cube of side {@code size} mm. */
	private static byte[] binaryStlCube(float size)
	{
		float[][] v = {
				{ 0, 0, 0 }, { size, 0, 0 }, { size, size, 0 }, { 0, size, 0 },
				{ 0, 0, size }, { size, 0, size }, { size, size, size }, { 0, size, size },
		};
		int[][] tris = {
				{ 0, 1, 5 }, { 0, 5, 4 }, // front  y=0
				{ 3, 7, 6 }, { 3, 6, 2 }, // back   y=size
				{ 0, 4, 7 }, { 0, 7, 3 }, // left   x=0
				{ 1, 2, 6 }, { 1, 6, 5 }, // right  x=size
				{ 0, 3, 2 }, { 0, 2, 1 }, // bottom z=0
				{ 4, 5, 6 }, { 4, 6, 7 }, // top    z=size
		};

		ByteBuffer buffer = ByteBuffer.allocate(80 + 4 + tris.length * 50).order(ByteOrder.LITTLE_ENDIAN);
		buffer.position(80);
		buffer.putInt(tris.length);
		for (int[] tri : tris)
		{
			buffer.putFloat(0f).putFloat(0f).putFloat(0f); // normal, unused by the reader
			for (int index : tri)
			{
				buffer.putFloat(v[index][0]);
				buffer.putFloat(v[index][1]);
				buffer.putFloat(v[index][2]);
			}
			buffer.putShort((short) 0);
		}
		return buffer.array();
	}
}
