package org.rbxslicer.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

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
		assertThat(CuraEngineDistribution.isAvailable())
				.as("rbxslicer-curaengine natives-<classifier> must be on the test classpath — see this module's CLAUDE.md")
				.isTrue();

		project.setSelectedProfile(new ProfileRef(headId, qualityId));
		project.setSettingOverrides(overrides);
		Path rbxprojPath = dir.resolve("cube.rbxproj");

		RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
		RbxPrintHead head = new PrintHeadLibraryManager(null).findById(headId).orElseThrow();
		RbxMaterial material = new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow();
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
