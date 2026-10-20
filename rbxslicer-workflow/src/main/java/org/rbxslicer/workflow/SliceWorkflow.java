package org.rbxslicer.workflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.curaengine.CuraEngineManifest;
import org.rbxslicer.curaengine.arcus.SliceRequest;
import org.rbxslicer.curaengine.arcus.SliceResult;
import org.rbxslicer.macro.MacroLoadException;
import org.rbxslicer.macro.MacroNotFoundException;
import org.rbxslicer.mesh.ProjectMeshLoader;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.postprocessor.IGCodeSink;
import org.rbxslicer.postprocessor.PostProcessor;
import org.rbxslicer.postprocessor.RoboxiserResult;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.ProfileValidator;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.ProjectProfileCatalog;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.workflow.postprocess.JobIdGenerator;
import org.rbxslicer.workflow.postprocess.PostProcessorFactory;
import org.rbxslicer.workflow.project.GcodeSettingsBuilder;
import org.rbxslicer.workflow.project.StalenessCheck;
import org.rbxslicer.workflow.settings.CuraSettingsAssembler;

import org.jspecify.annotations.Nullable;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Orchestrates the full slice pipeline: project + materials + print profile -&gt; CuraEngine (over
 * Arcus) -&gt; {@code rbxslicer-postprocessor} -&gt; Robox gcode written back into the {@code .rbxproj}.
 * Replaces the legacy {@code GCodeGeneratorTask}/{@code SlicerTask}/{@code PostProcessorTask}
 * chain — see this module's CLAUDE.md and {@code SLICE_WORKFLOW.md} for the full behavioural
 * mapping.
 *
 * <p>One instance is reusable across many {@link #run} calls — the collaborators given to the
 * constructor (profile library, post-processor factory, slice engine) are shared; only
 * {@link SliceJob} varies per call. Calls for <em>different</em> projects may run concurrently on
 * different threads: this class keeps no per-run state, each call gets its own CuraEngine process
 * on its own loopback port and its own post-processor, and the archive reader/writer lock each
 * {@code .rbxproj} per file. Not safe for concurrent {@link #run} calls against the <em>same</em>
 * {@code .rbxproj} path (the engine process and the cached-slice write are exclusive per job), nor
 * for a {@link SliceJob#project()} another thread is changing — {@link #run} records archive entry
 * paths on it while saving. The caller serialises per project, and hands each run its own copy of
 * the saved project.
 */
@Singleton
public final class SliceWorkflow
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final PrintProfileLibraryManager profileLibrary;
	private final IProjectReader projectReader;
	private final PostProcessorFactory postProcessorFactory;
	private final ISliceEngine engine;
	private final CuraEngineManifest engineManifest;

	/**
	 * @param profileLibrary resolves {@code project.getSelectedProfile()} against the library's
	 *        bundled/user profiles, and validates the write of {@code project}'s own profiles
	 * @param projectReader reads archive-level facts a live {@link org.rbxslicer.project.api.IProject}
	 *        doesn't expose — the geometry hash and cached gcode settings snapshot used for
	 *        staleness — from whatever {@code IProjectWriter.write} just wrote
	 * @param postProcessorFactory builds the {@link PostProcessor} for each run
	 * @param engine drives the actual slice — {@link ArcusSliceEngine#resolveDefault()} in
	 *        production, a test double in tests
	 * @param engineManifest the CuraEngine build {@code engine} runs, recorded into each slice's
	 *        cached {@link GcodeSettingsData#engine()}; {@code null} if unknown (e.g. a test double)
	 */
	@Inject
	public SliceWorkflow(PrintProfileLibraryManager profileLibrary, IProjectReader projectReader,
			PostProcessorFactory postProcessorFactory, @Nullable ISliceEngine engine,
			@Nullable CuraEngineManifest engineManifest)
	{
		this.profileLibrary = profileLibrary;
		this.projectReader = projectReader;
		this.postProcessorFactory = postProcessorFactory;
		this.engine = engine;
		this.engineManifest = engineManifest;
	}

	/**
	 * Whether the gcode cached in {@code rbxprojPath} no longer matches what slicing {@code project}
	 * now would produce — the same comparison {@link #run} makes before deciding on
	 * {@link SliceStatus#NOT_STALE}, without slicing or writing anything. Reads the geometry hash
	 * from the saved archive, so it reflects the last save, not unsaved in-memory edits.
	 *
	 * @return {@code true} when nothing is cached, the cache is out of date, or the project's
	 *         profile or archive can't be resolved/read
	 */
	public boolean isStale(IProject project, Path rbxprojPath, PrintContext printContext)
	{
		Optional<GcodeSettingsData> cached = projectReader.readGcodeSettings(rbxprojPath);
		if (cached.isEmpty())
			return true;
		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				profileLibrary, project, project.getSelectedProfile());
		Optional<String> geometryHash = projectReader.readGeometryHash(rbxprojPath);
		if (resolved.isEmpty() || geometryHash.isEmpty())
			return true;
		GcodeSettingsData candidate = GcodeSettingsBuilder.build(
				printContext, resolved.get(), geometryHash.get(), engineManifest);
		return StalenessCheck.isStale(cached, candidate);
	}

	/**
	 * Runs one slice job to completion. Never throws — every failure mode (an unresolvable
	 * profile, an I/O error writing the archive, the engine failing, the post processor's verifier
	 * rejecting the output) becomes a {@link SliceOutcome#failed} result instead, so callers never
	 * need a {@code try/catch} around this call.
	 *
	 * <p>Progress is weighted PREPARE 0-10%, SLICE 10-60%, POSTPROCESS 60-95%, WRITE 95-100% — see
	 * {@link SlicePhase}.
	 */
	public SliceOutcome run(SliceJob job, BooleanSupplier isCancelled, DoubleConsumer progress)
	{
		// Tracks which phase runOrThrow was actually in when it threw, so the catch blocks below
		// report the real phase instead of always PREPARE — updated in place as runOrThrow crosses
		// each phase boundary.
		SlicePhase[] currentPhase = { SlicePhase.PREPARE };
		try
		{
			return runOrThrow(job, isCancelled, progress, currentPhase);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			return SliceOutcome.cancelled(currentPhase[0]);
		}
		catch (IOException e)
		{
			LOGGER.error("Slice workflow failed for {}", job.rbxprojPath(), e);
			return SliceOutcome.failed(currentPhase[0], "I/O error: " + e.getMessage());
		}
		catch (MacroNotFoundException | MacroLoadException e)
		{
			LOGGER.error("Slice workflow failed for {}", job.rbxprojPath(), e);
			return SliceOutcome.failed(SlicePhase.POSTPROCESS, "Macro expansion failed: " + e.getMessage());
		}
		catch (RuntimeException e)
		{
			// The post processor reports bad input — e.g. gcode that leaves the bed — by throwing, and
			// a defect anywhere else is no more recoverable by the caller. Either way run() must hand
			// back an outcome, as documented, naming the root cause rather than just the wrapper.
			LOGGER.error("Slice workflow failed for {}", job.rbxprojPath(), e);
			Throwable cause = e;
			while (cause.getCause() != null)
				cause = cause.getCause();
			return SliceOutcome.failed(currentPhase[0], cause.getMessage() != null ? cause.getMessage() : e.toString());
		}
	}

	private SliceOutcome runOrThrow(SliceJob job, BooleanSupplier isCancelled, DoubleConsumer progress, SlicePhase[] currentPhase)
			throws IOException, InterruptedException
	{
		if (isCancelled.getAsBoolean())
			return SliceOutcome.cancelled(SlicePhase.PREPARE);
		progress.accept(0.0);

		if (engine == null)
			return SliceOutcome.failed(SlicePhase.PREPARE, "CuraEngine is not available (no natives bundled for this build)");

		// ---- PREPARE ----
		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				profileLibrary, job.project(), job.project().getSelectedProfile());
		if (resolved.isEmpty())
			return SliceOutcome.failed(SlicePhase.PREPARE,
					"Could not resolve selected profile " + job.project().getSelectedProfile());
		RbxPrintProfile resolvedProfile = resolved.get();

		ProfileValidator.ValidationResult validation = ProfileValidator.validate(resolvedProfile);
		if (!validation.isValid())
			return SliceOutcome.failed(SlicePhase.PREPARE,
					"Resolved profile failed validation: " + String.join("; ", validation.errors()));

		RbxprojWriter writer = new RbxprojWriter(profileLibrary);
		String geometryHash = writer.write(job.project(), job.rbxprojPath());

		GcodeSettingsData candidateSettings = GcodeSettingsBuilder.build(
				job.printContext(), resolvedProfile, geometryHash, engineManifest);

		if (!job.force() && !StalenessCheck.isStale(projectReader.readGcodeSettings(job.rbxprojPath()), candidateSettings))
		{
			progress.accept(1.0);
			return SliceOutcome.notStale(resolvedProfile);
		}

		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(job.project());
		List<IProjectModel> orderedLeaves = CuraSettingsAssembler.leafModelsInGcodeOrder(job.project(), meshes);

		String curaVersion = engineManifest != null ? engineManifest.version() : "unknown";
		SliceRequest sliceRequest = CuraSettingsAssembler.assemble(
				job.project(), meshes, orderedLeaves, resolvedProfile, job.printContext(), curaVersion);
		List<String> problems = SliceValidator.validate(job.project(), meshes, sliceRequest.meshes(), job.printContext(),
				sliceRequest.globalSettings());
		if (!problems.isEmpty())
			return SliceOutcome.failed(SlicePhase.PREPARE, String.join("; ", problems));
		if (sliceRequest.meshes().isEmpty())
			return SliceOutcome.failed(SlicePhase.PREPARE, "Project has no printable geometry");

		progress.accept(0.10);
		if (isCancelled.getAsBoolean())
			return SliceOutcome.cancelled(SlicePhase.PREPARE);

		// ---- SLICE ----
		currentPhase[0] = SlicePhase.SLICE;
		SliceResult sliceResult = engine.slice(sliceRequest, fraction -> progress.accept(0.10 + fraction * 0.50));

		if (sliceResult.exitCode() != 0)
			return SliceOutcome.failed(SlicePhase.SLICE, "CuraEngine exited with code " + sliceResult.exitCode());
		if (sliceResult.gcode() == null || sliceResult.gcode().isBlank())
			return SliceOutcome.failed(SlicePhase.SLICE, "CuraEngine produced no gcode");

		progress.accept(0.60);
		if (isCancelled.getAsBoolean())
			return SliceOutcome.cancelled(SlicePhase.SLICE);

		// ---- POSTPROCESS ----
		currentPhase[0] = SlicePhase.POSTPROCESS;
		String printJobUUID = JobIdGenerator.generate();
		PostProcessor postProcessor = postProcessorFactory.create(resolvedProfile, job.printContext(), job.project(),
				orderedLeaves, printJobUUID, PostProcessorFactory.NO_CAMERA_TRIGGER);

		Files.createDirectories(job.workDir());
		Path postProcessedGcode = job.workDir().resolve(printJobUUID + "_robox.gcode");

		RoboxiserResult roboxiserResult;
		try (BufferedReader reader = new BufferedReader(new StringReader(sliceResult.gcode()));
				IGCodeSink sink = PostProcessorFactory.sinkFor(Files.newBufferedWriter(postProcessedGcode)))
		{
			roboxiserResult = postProcessor.processInput(reader, sink, isCancelled,
					percent -> progress.accept(0.60 + (percent / 100.0) * 0.35));

			// PostProcessor only populates RoboxiserResult.getPrintJobStatistics() — it never
			// writes the ";#Statistics:" block into the sink itself (that's the caller's job,
			// matching legacy's PostProcessorTask.java:150-154, which writes it to a separate
			// .statistics sidecar file). This project format has no such sidecar slot — see
			// SLICE_WORKFLOW.md's "End boundary" decision — so the statistics block is appended
			// straight onto the same gcode that becomes gcode/output.gcode, while the sink is
			// still open.
			if (roboxiserResult.isSuccess())
				roboxiserResult.getPrintJobStatistics().writeStatisticsToFile(sink);
		}

		if (isCancelled.getAsBoolean())
			return SliceOutcome.cancelled(SlicePhase.POSTPROCESS);
		if (!roboxiserResult.isSuccess())
			return SliceOutcome.failed(SlicePhase.POSTPROCESS, "Post-processing output verification failed", roboxiserResult);

		progress.accept(0.95);

		// ---- WRITE ----
		currentPhase[0] = SlicePhase.WRITE;
		writer.updateGcode(job.rbxprojPath(), postProcessedGcode, candidateSettings, resolvedProfile);
		progress.accept(1.0);

		return SliceOutcome.succeeded(resolvedProfile, roboxiserResult);
	}
}
