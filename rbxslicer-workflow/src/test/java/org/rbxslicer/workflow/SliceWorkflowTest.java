package org.rbxslicer.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleConsumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.curaengine.arcus.SliceRequest;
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
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.ProfileRef;
import org.rbxslicer.workflow.postprocess.PostProcessorFactory;

/**
 * End-to-end pipeline test using a fake {@link ISliceEngine} (satisfying the "fake engine" test
 * requirement) whose canned {@link SliceResult#gcode()} is a real captured Cura gcode fixture
 * shared with {@code rbxslicer-postprocessor}'s own golden harness ({@code cura_2_colour_dice.gcode},
 * the {@code B_sm_valved}/RBX01-SM rung — see this module's CLAUDE.md "Testing" section for why
 * that exact combination was chosen) — proving {@link SliceWorkflow} drives a real
 * {@link org.rbxslicer.postprocessor.PostProcessor} run end to end without needing the native
 * CuraEngine binary (that's {@code SliceWorkflowIT}'s job, under the {@code native} profile).
 */
class SliceWorkflowTest
{
	private static final String GOLDEN_GCODE_RESOURCE = "/golden/cura_2_colour_dice.gcode";

	private PrintProfileLibraryManager profileLibrary;
	private PostProcessorFactory postProcessorFactory;
	private PrintContext printContext;

	@BeforeEach
	void setUp()
	{
		profileLibrary = new PrintProfileLibraryManager(null);
		postProcessorFactory = new PostProcessorFactory(new MacroExpander(new MacroLibrary()));

		RbxPrinter printer = new PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
		RbxPrintHead head = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();
		RbxMaterial material = new MaterialLibraryManager(null).getMaterials().stream().findFirst().orElseThrow();

		printContext = new PrintContext("RBX01", printer, head, java.util.Arrays.asList(material, null), true, false, false);
	}

	@Test
	void firstRunSlicesAndWritesGcodeIntoTheArchive(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		SliceJob job = new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false);

		CountingEngine engine = new CountingEngine(realGcode());
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory, engine, null);

		SliceOutcome outcome = workflow.run(job, () -> false, noopProgress());

		assertThat(outcome.status()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(outcome.roboxiserResult()).isNotNull();
		assertThat(outcome.roboxiserResult().isSuccess()).isTrue();
		assertThat(engine.callCount()).isEqualTo(1);

		assertThat(reader.readGcode(rbxprojPath)).isPresent();
		Path extractedGcode = reader.readGcode(rbxprojPath).orElseThrow();
		String written = Files.readString(extractedGcode);
		assertThat(written).contains(";#Statistics:");
	}

	/**
	 * The post processor reports gcode that leaves the bed by throwing. {@code run} promises never
	 * to throw, so the caller (the UI's Slice button) gets a message it can show instead.
	 */
	@Test
	void gcodeThatLeavesTheBedIsAFailedPostprocessOutcomeNotAThrownException(@TempDir Path tempDir) throws Exception
	{
		String offBed = realGcode().replaceFirst("(?m)^;LAYER:0$", ";LAYER:0\nG0 X999 Y999");
		IProject project = buildProject(tempDir);
		SliceJob job = new SliceJob(project, tempDir.resolve("test.rbxproj"), printContext, tempDir.resolve("work"), false);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, new RbxprojReader(new RbxProjectFactory(), tempDir),
				postProcessorFactory, new CountingEngine(offBed), null);

		SliceOutcome outcome = workflow.run(job, () -> false, noopProgress());

		assertThat(outcome.status()).isEqualTo(SliceStatus.FAILED);
		assertThat(outcome.failedPhase()).isEqualTo(SlicePhase.POSTPROCESS);
		assertThat(outcome.message()).contains("outside bed");
	}

	@Test
	void secondRunWithoutForceIsNotStaleAndDoesNotInvokeTheEngineAgain(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		SliceJob job = new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false);

		CountingEngine engine = new CountingEngine(realGcode());
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory, engine, null);

		SliceOutcome first = workflow.run(job, () -> false, noopProgress());
		assertThat(first.status()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(engine.callCount()).isEqualTo(1);

		// A fresh IProjectModel tree with identical placements — same as re-opening the project.
		IProject sameProjectAgain = buildProject(tempDir);
		SliceJob rerun = new SliceJob(sameProjectAgain, rbxprojPath, printContext, tempDir.resolve("work"), false);
		SliceOutcome second = workflow.run(rerun, () -> false, noopProgress());

		assertThat(second.status()).isEqualTo(SliceStatus.NOT_STALE);
		assertThat(engine.callCount()).isEqualTo(1); // unchanged — engine was not invoked again
	}

	@Test
	void forceReSlicesEvenWhenNotStale(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		CountingEngine engine = new CountingEngine(realGcode());
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory, engine, null);

		workflow.run(new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false), () -> false, noopProgress());
		assertThat(engine.callCount()).isEqualTo(1);

		IProject sameProjectAgain = buildProject(tempDir);
		SliceOutcome second = workflow.run(
				new SliceJob(sameProjectAgain, rbxprojPath, printContext, tempDir.resolve("work"), true), () -> false, noopProgress());

		assertThat(second.status()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(engine.callCount()).isEqualTo(2);
	}

	@Test
	void changingASettingOverrideKeepingTheSameProfileIdReSlicesWithTheNewValue(@TempDir Path tempDir) throws Exception
	{
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		CountingEngine engine = new CountingEngine(realGcode());
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory, engine, null);

		IProject project = buildProject(tempDir);
		project.setSettingOverrides(java.util.Map.of("infill_sparse_density", 35));
		SliceOutcome first = workflow.run(new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false), () -> false, noopProgress());
		assertThat(first.status()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(engine.lastRequest().globalSettings()).containsEntry("infill_sparse_density", "35");

		// same profile id ("normal"), different override: the cached slice must not be reused
		IProject edited = buildProject(tempDir);
		edited.setSettingOverrides(java.util.Map.of("infill_sparse_density", 60));
		SliceOutcome second = workflow.run(new SliceJob(edited, rbxprojPath, printContext, tempDir.resolve("work"), false), () -> false, noopProgress());

		assertThat(second.status()).isEqualTo(SliceStatus.SUCCEEDED);
		assertThat(engine.callCount()).isEqualTo(2);
		assertThat(engine.lastRequest().globalSettings()).containsEntry("infill_sparse_density", "60");
	}

	@Test
	void anUnchangedOverrideStillReportsNotStale(@TempDir Path tempDir) throws Exception
	{
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		CountingEngine engine = new CountingEngine(realGcode());
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory, engine, null);

		IProject project = buildProject(tempDir);
		project.setSettingOverrides(java.util.Map.of("infill_sparse_density", 35));
		workflow.run(new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false), () -> false, noopProgress());

		IProject sameAgain = buildProject(tempDir);
		sameAgain.setSettingOverrides(java.util.Map.of("infill_sparse_density", 35));
		SliceOutcome second = workflow.run(new SliceJob(sameAgain, rbxprojPath, printContext, tempDir.resolve("work"), false), () -> false, noopProgress());

		assertThat(second.status()).isEqualTo(SliceStatus.NOT_STALE);
		assertThat(engine.callCount()).isEqualTo(1);
	}

	@Test
	void isStaleIsTrueWhenNothingHasBeenSlicedYet(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		new RbxprojWriter(profileLibrary).write(project, rbxprojPath);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, new RbxprojReader(new RbxProjectFactory(), tempDir),
				postProcessorFactory, new CountingEngine(realGcode()), null);

		assertThat(workflow.isStale(project, rbxprojPath, printContext)).isTrue();
	}

	@Test
	void isStaleIsFalseRightAfterASliceAndFlipsOnceAnOverrideOrPlacementChanges(@TempDir Path tempDir) throws Exception
	{
		Path rbxprojPath = tempDir.resolve("test.rbxproj");
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory,
				new CountingEngine(realGcode()), null);

		IProject project = buildProject(tempDir);
		workflow.run(new SliceJob(project, rbxprojPath, printContext, tempDir.resolve("work"), false), () -> false, noopProgress());
		assertThat(workflow.isStale(project, rbxprojPath, printContext)).isFalse();

		// an unsaved override change is judged against the live project, like run() does
		IProject overridden = buildProject(tempDir);
		overridden.setSettingOverrides(java.util.Map.of("infill_sparse_density", 60));
		assertThat(workflow.isStale(overridden, rbxprojPath, printContext)).isTrue();

		// a moved model is only visible once the edit is saved, because the geometry hash is read from the archive
		IProject moved = buildProject(tempDir);
		moved.getTopLevelModels().get(0).applyTransform(new ModelTransformData(25, 10, 0, 1, 1, 1, 0, 0, 0));
		new RbxprojWriter(profileLibrary).write(moved, rbxprojPath);
		assertThat(workflow.isStale(moved, rbxprojPath, printContext)).isTrue();
	}

	@Test
	void aProjectWithNoModelsFailsPrepareWithoutInvokingTheEngine(@TempDir Path tempDir)
	{
		IProject project = new RbxProjectFactory().create();
		project.setProjectName("Empty");
		project.setPrinterModelId("RBX01");
		project.setSelectedProfile(new ProfileRef("RBX01-SM", "normal"));

		CountingEngine engine = new CountingEngine(realGcode());
		RbxprojReader reader = new RbxprojReader(new RbxProjectFactory(), tempDir);
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, reader, postProcessorFactory, engine, null);
		SliceJob job = new SliceJob(project, tempDir.resolve("empty.rbxproj"), printContext, tempDir.resolve("work"), false);

		SliceOutcome outcome = workflow.run(job, () -> false, noopProgress());

		assertThat(outcome.status()).isEqualTo(SliceStatus.FAILED);
		assertThat(outcome.failedPhase()).isEqualTo(SlicePhase.PREPARE);
		assertThat(engine.callCount()).isZero();
	}

	/** Found only after a full slice before: the post processor threw on gcode off the 210 x 150 bed. */
	@Test
	void aModelPlacedOffTheBedFailsPrepareBeforeTheEngineRuns(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		project.getTopLevelModels().get(0).applyTransform(new ModelTransformData(400, 0, 0, 1, 1, 1, 0, 0, 0));
		CountingEngine engine = new CountingEngine(realGcode());
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, new RbxprojReader(new RbxProjectFactory(), tempDir),
				postProcessorFactory, engine, null);

		SliceOutcome outcome = workflow.run(
				new SliceJob(project, tempDir.resolve("off.rbxproj"), printContext, tempDir.resolve("work"), false), () -> false, noopProgress());

		assertThat(outcome.status()).isEqualTo(SliceStatus.FAILED);
		assertThat(outcome.failedPhase()).isEqualTo(SlicePhase.PREPARE);
		assertThat(outcome.message()).contains("'cube'").contains("outside the print volume").contains("X 400.0");
		assertThat(engine.callCount()).isZero();
	}

	/** The raft lifts the print, so a model that fits the 100 mm volume on its own can overshoot with one. */
	@Test
	void aRaftReservesHeightSoATallModelFailsPrepareOnlyWithTheRaft(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		project.getTopLevelModels().get(0).applyTransform(new ModelTransformData(0, 0, 99.5, 1, 1, 1, 0, 0, 0)); // a flat triangle: top at 99.5
		CountingEngine engine = new CountingEngine(realGcode());
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, new RbxprojReader(new RbxProjectFactory(), tempDir),
				postProcessorFactory, engine, null);

		SliceOutcome withoutRaft = workflow.run(
				new SliceJob(project, tempDir.resolve("tall.rbxproj"), printContext, tempDir.resolve("work"), false), () -> false, noopProgress());
		assertThat(withoutRaft.message()).doesNotContain("outside the print volume");

		project.setSettingOverrides(java.util.Map.of("adhesion_type", "raft"));
		SliceOutcome withRaft = workflow.run(
				new SliceJob(project, tempDir.resolve("tall.rbxproj"), printContext, tempDir.resolve("work2"), false), () -> false, noopProgress());

		assertThat(withRaft.status()).isEqualTo(SliceStatus.FAILED);
		assertThat(withRaft.failedPhase()).isEqualTo(SlicePhase.PREPARE);
		assertThat(withRaft.message()).contains("'cube'").contains("raft").contains("Z ");
	}

	/** A model whose file can't be parsed used to vanish from the print with only a log warning. */
	@Test
	void aModelWhoseFileCannotBeReadFailsPrepareInsteadOfBeingLeftOut(@TempDir Path tempDir) throws Exception
	{
		IProject project = buildProject(tempDir);
		RbxProjectFactory factory = new RbxProjectFactory();
		Path garbage = tempDir.resolve("broken.stl");
		Files.write(garbage, new byte[] { 1, 2, 3 });
		IProjectModel broken = factory.createModel(garbage, "broken");
		broken.setExtruder(0);
		project.addModel(broken);
		CountingEngine engine = new CountingEngine(realGcode());
		SliceWorkflow workflow = new SliceWorkflow(profileLibrary, new RbxprojReader(new RbxProjectFactory(), tempDir),
				postProcessorFactory, engine, null);

		SliceOutcome outcome = workflow.run(
				new SliceJob(project, tempDir.resolve("broken.rbxproj"), printContext, tempDir.resolve("work"), false), () -> false, noopProgress());

		assertThat(outcome.status()).isEqualTo(SliceStatus.FAILED);
		assertThat(outcome.failedPhase()).isEqualTo(SlicePhase.PREPARE);
		assertThat(outcome.message()).contains("'broken'").contains("could not be read");
		assertThat(engine.callCount()).isZero();
	}

	private IProject buildProject(Path tempDir) throws IOException
	{
		Path stlPath = tempDir.resolve("cube-" + System.nanoTime() + ".stl");
		if (!Files.exists(stlPath))
			Files.write(stlPath, binaryStlTriangle());

		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Test Project");
		project.setPrinterModelId("RBX01");
		project.setSelectedProfile(new ProfileRef("RBX01-SM", "normal"));

		IProjectModel model = factory.createModel(stlPath, "cube");
		model.setExtruder(0);
		model.applyTransform(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		project.addModel(model);

		return project;
	}

	private static byte[] binaryStlTriangle()
	{
		java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(80 + 4 + 50).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		buffer.position(80);
		buffer.putInt(1);
		buffer.putFloat(0f).putFloat(0f).putFloat(0f);
		for (float v : new float[] { 0, 0, 0, 10, 0, 0, 0, 10, 0 })
			buffer.putFloat(v);
		buffer.putShort((short) 0);
		return buffer.array();
	}

	private static String realGcode()
	{
		try (InputStream in = SliceWorkflowTest.class.getResourceAsStream(GOLDEN_GCODE_RESOURCE))
		{
			if (in == null)
				throw new IllegalStateException("Missing test fixture: " + GOLDEN_GCODE_RESOURCE);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	private static DoubleConsumer noopProgress()
	{
		return value -> { };
	}

	/** A fake {@link ISliceEngine} that returns a canned {@link SliceResult} and counts invocations. */
	private static final class CountingEngine implements ISliceEngine
	{
		private final String gcode;
		private final AtomicInteger calls = new AtomicInteger();
		private SliceRequest lastRequest;

		CountingEngine(String gcode)
		{
			this.gcode = gcode;
		}

		@Override
		public SliceResult slice(SliceRequest request, DoubleConsumer progressListener)
		{
			calls.incrementAndGet();
			lastRequest = request;
			progressListener.accept(1.0);
			return new SliceResult(gcode, null, 0);
		}

		int callCount()
		{
			return calls.get();
		}

		SliceRequest lastRequest()
		{
			return lastRequest;
		}
	}
}
