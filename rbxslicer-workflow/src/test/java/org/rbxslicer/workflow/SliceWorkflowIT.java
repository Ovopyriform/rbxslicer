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

	/** One run of the real pipeline: the outcome, CuraEngine's raw gcode, and the final Robox gcode. */
	private record SlicedCube(SliceOutcome outcome, String rawCura, String robox)
	{
	}

	private SlicedCube slice(Path dir, String headId, String qualityId) throws Exception
	{
		return slice(dir, headId, qualityId, 95, 65); // centred on the 210x150 bed, the Prepare view's default
	}

	/** {@code (x, y)} is where the cube's local origin is placed — the cube spans {@code [x, x+20] x [y, y+20]}. */
	private SlicedCube slice(Path dir, String headId, String qualityId, double x, double y) throws Exception
	{
		assertThat(CuraEngineDistribution.isAvailable())
				.as("rbxslicer-curaengine natives-<classifier> must be on the test classpath — see this module's CLAUDE.md")
				.isTrue();

		IProject project = buildProject(dir, x, y);
		project.setSelectedProfile(new ProfileRef(headId, qualityId));
		Path rbxprojPath = dir.resolve("cube.rbxproj");

		RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
		RbxPrintHead head = new PrintHeadLibraryManager(null).findById(headId).orElseThrow();
		RbxMaterial material = new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow();
		PrintContext printContext = new PrintContext("RBX01", printer, head,
				java.util.Arrays.asList(material, null), true, false, false);

		CuraEngineManifest manifest = CuraEngineDistribution.manifest();
		ISliceEngine realEngine = ArcusSliceEngine.resolveDefault();
		// CuraEngine's own output, before post-processing — what the machine settings actually changed
		String[] rawCuraGcode = { null };
		ISliceEngine engine = (request, progress) ->
		{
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
		return new SlicedCube(outcome, rawCuraGcode[0], robox);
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
