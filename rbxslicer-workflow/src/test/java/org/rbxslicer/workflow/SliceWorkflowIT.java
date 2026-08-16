package org.rbxslicer.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.curaengine.CuraEngineDistribution;
import org.rbxslicer.curaengine.CuraEngineManifest;
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.mesh.project.MeshProjectFactory;
import org.rbxslicer.mesh.project.StlModelLoader;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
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
		assertThat(CuraEngineDistribution.isAvailable())
				.as("rbxslicer-curaengine natives-<classifier> must be on the test classpath — see this module's CLAUDE.md")
				.isTrue();

		IProject project = buildProject(tempDir);
		Path rbxprojPath = tempDir.resolve("cube.rbxproj");

		RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
		RbxPrintHead head = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();
		RbxMaterial material = new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow();
		PrintContext printContext = new PrintContext("RBX01", printer, head,
				java.util.Arrays.asList(material, null), true, false, false);

		CuraEngineManifest manifest = CuraEngineDistribution.manifest();
		ISliceEngine engine = ArcusSliceEngine.resolveDefault();
		SliceWorkflow workflow = new SliceWorkflow(new PrintProfileLibraryManager(null),
				new PostProcessorFactory(new MacroLibrary()), engine, manifest);

		SliceJob job = new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false);
		SliceOutcome outcome = workflow.run(job, () -> false, percent -> { });

		assertThat(outcome.status()).as(outcome.message()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(outcome.roboxiserResult().isSuccess()).isTrue();

		RbxprojReader reader = new RbxprojReader(new MeshProjectFactory(), List.of(new StlModelLoader()), tempDir);
		Path extractedGcode = reader.readGcode(rbxprojPath).orElseThrow();
		String gcode = Files.readString(extractedGcode);

		assertThat(gcode).contains("G1");
		assertThat(gcode).contains(";#Statistics:");
	}

	private IProject buildProject(Path tempDir) throws Exception
	{
		Path stlPath = tempDir.resolve("cube.stl");
		Files.write(stlPath, binaryStlCube(20f));

		MeshProjectFactory factory = new MeshProjectFactory();
		IProject project = factory.create();
		project.setProjectName("IT Cube");
		project.setPrinterModelId("RBX01");
		project.setSelectedProfile(new ProfileRef("RBX01-SM", "draft"));

		IProjectModel model = new StlModelLoader().load(stlPath);
		model.setExtruder(0);
		model.applyTransform(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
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
