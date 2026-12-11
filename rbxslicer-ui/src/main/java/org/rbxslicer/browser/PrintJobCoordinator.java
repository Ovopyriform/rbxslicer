package org.rbxslicer.browser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroId;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.manager.PrintJobProgress;
import org.rbxslicer.printer.manager.PrintJobRequest;
import org.rbxslicer.printer.manager.PrintJobRequest.FilamentFit;
import org.rbxslicer.printer.manager.PrintJobRequest.MaterialTemperatures;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.project.data.GcodeMaterialRecord;
import org.rbxslicer.settings.NotificationPreferences.Event;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Sends a project's sliced gcode to its printer and controls the print that follows — the
 * {@code PrinterSubsystem#startPrintJob}/{@code #pausePrint}/{@code #resumePrint}/{@code #cancelPrint}
 * counterpart of {@link MonitorCoordinator}'s macro commands, split out of it because a print also
 * needs the project ({@link ProjectCoordinator#printableSlice}).
 *
 * <h3>What the UI is told</h3>
 * {@link #printJobsJson()} — the push's {@code printJobs} field, always the whole map — holds one
 * entry per printer this app started a job on, by printer identity:
 * {@code {jobId, phase, progress, totalLines, projectName, duration, layerCount}}. {@code phase} is
 * {@code TRANSFERRING} / {@code STARTING} while the gcode is on its way (then {@code progress} is the
 * transfer's 0..1 fraction) and {@code PRINTING} afterwards (then {@code progress} is unused). A
 * printing entry also says where the print is, from the printer's own line number: {@code startedAt}
 * (epoch ms), {@code line}, and — worked out from the slice the job keeps — {@code time} (seconds on
 * the estimate's clock, of {@code duration}), {@code layer} (of {@code layerCount}), {@code z},
 * {@code speed} and {@code gcode}, the executable lines around {@code line} as {@code [{line, text}]}.
 * The entry goes when the printer stops reporting that job. A print this app didn't start (the app was
 * restarted mid-print) has no entry, so the UI shows the raw line number without a total, and
 * nothing to follow.
 *
 * <h3>The kept copy</h3>
 * A job keeps what it needs to be followed: the slice's parsed toolpath (served to the UI like the
 * Preview's, per printer — {@link #previewJson}/{@link #readPreviewBuffer}) and the extracted gcode
 * file itself, indexed by the printer's line numbers, so the lines being run can be shown. The file
 * is deleted when the job goes (it finished, was cancelled, failed to send, or the app stopped).
 *
 * <h3>Threading</h3>
 * {@link #sendToPrinter} reads and scans the gcode on the project's thread and then drives the
 * transfer on {@code PrinterSubsystem}'s own workers; call it from a worker thread, never the CEF
 * thread. {@link #onPrinterState} is called from whichever thread a tracked printer's state ticked on.
 */
@Singleton
public class PrintJobCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** Filament diameter assumed for a reel whose material isn't in the library. */
	private static final double DEFAULT_FILAMENT_DIAMETER_MM = 1.75;

	/**
	 * How long a started job may go unreported by its printer before the entry is dropped. A Root's
	 * cached status can still read idle for a few seconds after it was told to print; this only matters
	 * when the printer never starts the job at all.
	 */
	private static final long UNREPORTED_JOB_GRACE_NANOS = TimeUnit.SECONDS.toNanos(60);

	/** One printer's job as the UI sees it. */
	private static final class Job
	{
		final String jobId;
		final int totalLines;
		final String projectName;
		final GcodeToolpath toolpath;
		final List<GcodeMaterialRecord> materials;
		final String slicedAt;
		/** The extracted gcode, kept until the job goes; see {@link #discard}. */
		final Path gcode;
		final long startedNanos = System.nanoTime();
		volatile String phase = "TRANSFERRING";
		volatile double progress;
		/** Epoch ms the printer was told to start; 0 until then. */
		volatile long startedAtMillis;
		/** The gcode indexed by the printer's line numbers; {@code null} if it couldn't be read. */
		volatile PrintJobGcode index;
		/** Where the printer last said it was; {@code null} until the job is printing. */
		volatile Following following;
		/** Whether the printer has been seen reporting this job — before that, a blank id means "not yet", not "done". */
		volatile boolean seenRunning;
		/** Whether the user asked the app to cancel this job, so its going is not news. */
		volatile boolean cancelRequested;

		Job(ProjectCoordinator.PrintableSlice slice)
		{
			this.jobId = slice.jobId();
			this.totalLines = slice.numberOfLines();
			this.projectName = slice.projectName();
			this.toolpath = slice.toolpath();
			this.materials = slice.materials();
			this.slicedAt = slice.slicedAt();
			this.gcode = slice.gcode();
		}
	}

	/** One report of the printer's line number, and what it means on the kept slice. */
	private record Following(int line, GcodeToolpath.LineState position, List<PrintJobGcode.Line> window)
	{
	}

	/** Lines of gcode shown before and after the one the printer is on. */
	private static final int LOG_BEFORE = 3;
	private static final int LOG_AFTER = 2;

	private final ProjectCoordinator projectCoordinator;
	private final PrinterPanelCoordinator panelCoordinator;
	private final PrinterSubsystem subsystem;
	private final MaterialLibraryManager materials;
	private final MacroExpander macros;
	private final PrintingPreferences printingPreferences;
	private final NotificationCoordinator notifications;

	/** Printer identity → its job. */
	private final Map<String, Job> jobs = new ConcurrentHashMap<>();

	private final BiConsumer<RegisteredPrinter, PrinterState> onPrinterState = this::onPrinterState;

	@Inject
	public PrintJobCoordinator(ProjectCoordinator projectCoordinator, PrinterPanelCoordinator panelCoordinator,
			PrinterSubsystem subsystem, MaterialLibraryManager materials, MacroExpander macros,
			PrintingPreferences printingPreferences, NotificationCoordinator notifications)
	{
		this.projectCoordinator = projectCoordinator;
		this.panelCoordinator = panelCoordinator;
		this.subsystem = subsystem;
		this.materials = materials;
		this.macros = macros;
		this.printingPreferences = printingPreferences;
		this.notifications = notifications;
	}

	/** Subscribes to every tracked printer's state tick. Call once, at app startup. */
	public void start()
	{
		panelCoordinator.addPrinterStateListener(onPrinterState);
		LOGGER.info("PrintJobCoordinator started");
	}

	/** Unsubscribes and deletes the gcode of every job still kept. Call on window close. */
	public void stop()
	{
		panelCoordinator.removePrinterStateListener(onPrinterState);
		jobs.values().forEach(PrintJobCoordinator::discard);
		LOGGER.info("PrintJobCoordinator stopped");
	}

	/** Every job in flight as {@code {<printer identity>: <entry>}} (see the class comment), {@code {}} when none. */
	public ObjectNode printJobsJson()
	{
		ObjectNode json = MAPPER.createObjectNode();
		jobs.forEach((identity, job) ->
		{
			ObjectNode entry = json.putObject(identity);
			entry.put("jobId", job.jobId);
			entry.put("phase", job.phase);
			entry.put("progress", job.progress);
			entry.put("totalLines", job.totalLines);
			entry.put("projectName", job.projectName);
			entry.put("duration", job.toolpath.duration());
			entry.put("layerCount", job.toolpath.layers().size());
			Following following = job.following;
			if (!"PRINTING".equals(job.phase) || following == null)
				return;
			entry.put("startedAt", job.startedAtMillis);
			entry.put("line", following.line());
			entry.put("time", following.position().time());
			entry.put("layer", following.position().layer());
			entry.put("z", following.position().z());
			entry.put("speed", following.position().speed());
			ArrayNode gcode = entry.putArray("gcode");
			for (PrintJobGcode.Line line : following.window())
				gcode.addObject().put("line", line.line()).put("text", line.text());
		});
		return json;
	}

	/**
	 * The kept slice of the job on {@code printerIdentity} in the Preview's {@code SlicePreview} shape,
	 * with its buffers served from {@link PrintJobPreviewResourceHandler}; {@code null} if that printer
	 * has no job.
	 */
	public ObjectNode previewJson(String printerIdentity)
	{
		Job job = jobs.get(printerIdentity);
		if (job == null)
			return null;
		return SlicePreviewJson.of(job.toolpath, job.materials, job.slicedAt,
				PrintJobPreviewResourceHandler.urlPrefix(printerIdentity), job.jobId);
	}

	/**
	 * One of {@link SlicePreviewResourceHandler#EXTRUSIONS}/{@link SlicePreviewResourceHandler#TRAVELS}/
	 * {@link SlicePreviewResourceHandler#TIMELINE} of the job on {@code printerIdentity} as packed
	 * little-endian float32, or {@code null} if that printer has no job.
	 */
	public byte[] readPreviewBuffer(String printerIdentity, String name)
	{
		Job job = jobs.get(printerIdentity);
		if (job == null)
			return null;
		float[] buffer = switch (name)
		{
			case SlicePreviewResourceHandler.EXTRUSIONS -> job.toolpath.extrusions();
			case SlicePreviewResourceHandler.TIMELINE -> job.toolpath.timeline();
			default -> job.toolpath.travels();
		};
		return MeshBuffer.toLittleEndianFloat32(buffer);
	}

	/**
	 * Sends a project's cached slice to the printer the project belongs to and starts it. See
	 * {@code BridgeContract#CMD_SEND_TO_PRINTER}. The future completes once the printer has been told
	 * to start.
	 *
	 * @param projectId a project's {@code ProjectSummary#getId()}, or {@code null} for the active project
	 * @throws NoSuchElementException (synchronously) if there is no such project
	 * @throws IllegalStateException  (synchronously) if the project has no usable up-to-date slice, or
	 *         the printer isn't connected, isn't idle, has its door open (with safety features on) or
	 *         its head unpowered, or is already being sent a job
	 */
	public CompletableFuture<Void> sendToPrinter(String projectId)
	{
		ProjectCoordinator.PrintableSlice slice = projectCoordinator.printableSlice(projectId);
		RegisteredPrinter printer = slice.printer();
		String identity = printer.getIdentity();

		Job job = new Job(slice);
		CompletableFuture<Void> sent;
		try
		{
			requireReady(printer.getState());
			PrintJobRequest request = new PrintJobRequest(slice.jobId(), slice.gcode(), slice.statisticsJson(),
					slice.fileLines(), filamentFit(printer.getState(), slice, 0), filamentFit(printer.getState(), slice, 1));
			job.index = indexQuietly(slice.gcode());
			Job replaced = jobs.put(identity, job);
			if (replaced != null)
				discard(replaced);
			pushJobs();
			sent = subsystem.startPrintJob(printer, request, progress -> onProgress(job, progress));
		}
		catch (RuntimeException e)
		{
			jobs.remove(identity, job);
			discard(job);
			throw e;
		}

		return sent.whenComplete((ok, error) ->
		{
			if (error != null)
			{
				jobs.remove(identity, job);
				discard(job);
				notifySendFailed(printer, job, error);
			}
			else
			{
				job.startedAtMillis = System.currentTimeMillis();
				follow(job, 0);
				job.phase = "PRINTING";
			}
			pushJobs();
		});
	}

	/**
	 * Pauses the active printer's print. See {@code BridgeContract#CMD_PAUSE_PRINT}.
	 *
	 * @throws NoSuchElementException if no printer is active
	 * @throws IllegalStateException  if the printer isn't connected, isn't printing, is already paused,
	 *         rejected the command or didn't answer in time
	 */
	public void pause() throws Exception
	{
		MonitorCoordinator.await(subsystem.pausePrint(commandTarget()));
	}

	/**
	 * Resumes the active printer's paused print. See {@code BridgeContract#CMD_RESUME_PRINT}.
	 *
	 * @throws NoSuchElementException if no printer is active
	 * @throws IllegalStateException  if the printer isn't connected, isn't paused, rejected the command
	 *         or didn't answer in time
	 */
	public void resume() throws Exception
	{
		MonitorCoordinator.await(subsystem.resumePrint(commandTarget()));
	}

	/**
	 * Cancels the active printer's print (or the transfer on its way to it). See
	 * {@code BridgeContract#CMD_CANCEL_PRINT}. The future completes once the cancel — for a printer on
	 * USB, including the wait for it to settle and the cancel macro — has finished, which can take many
	 * seconds.
	 *
	 * @throws NoSuchElementException (synchronously) if no printer is active
	 * @throws IllegalStateException  (synchronously) if the printer isn't connected, or its print isn't
	 *         paused (a transfer still on its way is exempt)
	 */
	public CompletableFuture<Void> cancel()
	{
		RegisteredPrinter printer = commandTarget();
		boolean safety = printingPreferences.isSafetyFeaturesEnabled();

		String model = printer.getDiscoveredPrinter().getModel();
		String headTypeCode = printer.getState().getHead().getTypeCode();
		List<String> abortMacro = macros.expand(MacroId.CANCEL_PRINT.getMacroBaseName(),
				model == null || model.isBlank() ? null : model,
				headTypeCode == null || headTypeCode.isBlank() ? null : headTypeCode,
				false, false, safety);

		Job job = jobs.get(printer.getIdentity());
		if (job != null)
			job.cancelRequested = true;
		CompletableFuture<Void> cancelled;
		try
		{
			cancelled = subsystem.cancelPrint(printer, MacroId.CANCEL_PRINT.getMacroJobId(), abortMacro, safety);
		}
		catch (RuntimeException e)
		{
			// Refused up front (e.g. not paused): the print carries on, so its end is news after all.
			if (job != null)
				job.cancelRequested = false;
			throw e;
		}
		if (job != null)
			// A refused cancel leaves the print going; if it later ends, that is news again.
			cancelled.whenComplete((ok, error) ->
			{
				if (error != null)
					job.cancelRequested = false;
			});
		return cancelled;
	}

	// -------------------------------------------------------------------------
	// Internals
	// -------------------------------------------------------------------------

	/** The checks legacy's {@code canPrintProject} made of the printer's own state (the library checks idle/connected). */
	private void requireReady(PrinterState state)
	{
		if (printingPreferences.isSafetyFeaturesEnabled() && state.isDoorOpen())
			throw new IllegalStateException("Close the printer's door before printing");
		if (!state.isHeadPowerOn())
			throw new IllegalStateException("The print head has no power");
		if (!state.isSdCardPresent())
			throw new IllegalStateException("The printer has no SD card");
	}

	/**
	 * Reel {@code extruder} (0 = {@code E}, 1 = {@code D}) as {@link PrintJobRequest} needs it: whether
	 * the extruder is fitted, and, from the material library, the diameter of the filament on it
	 * (else {@link #DEFAULT_FILAMENT_DIAMETER_MM}) and the temperatures to print at.
	 *
	 * <p>The material is the one the slice was made with, falling back to the reel's own id. Its
	 * temperatures are sent to the printer so an edited library material wins over the values on the
	 * reel's EEPROM, which the firmware would otherwise heat to; none are sent for a material the
	 * library doesn't know, nor for an extruder the job doesn't print with — a loaded but idle reel
	 * must not pull the shared bed and chamber targets towards its own material.
	 */
	private FilamentFit filamentFit(PrinterState state, ProjectCoordinator.PrintableSlice slice, int extruder)
	{
		boolean fitted = extruder == 0 ? state.isExtruderEPresent() : state.isExtruderDPresent();
		if (!fitted)
			return FilamentFit.ABSENT;

		RbxMaterial material = materialFor(state, slice, extruder);
		if (material == null)
			return new FilamentFit(true, DEFAULT_FILAMENT_DIAMETER_MM);

		double diameter = material.getDiameterMm() > 0 ? material.getDiameterMm() : DEFAULT_FILAMENT_DIAMETER_MM;
		if (!printsWith(slice, extruder))
			return new FilamentFit(true, diameter);

		return new FilamentFit(true, diameter, new MaterialTemperatures(material.getNozzleTemperatureC(),
				material.getFirstLayerNozzleTemperatureC(), material.getBedTemperatureC(),
				material.getFirstLayerBedTemperatureC(), material.getAmbientTemperatureC()));
	}

	/**
	 * Whether the sliced gcode extrudes from {@code extruder} (0 = E, 1 = D) — measured from its E/D
	 * words, the same figure Preview's reel usage falls back to.
	 */
	private static boolean printsWith(ProjectCoordinator.PrintableSlice slice, int extruder)
	{
		return slice.toolpath().volumeByExtruder()[extruder] > 0;
	}

	/** The library material for {@code extruder}: the slice's, else the reel's; {@code null} if neither resolves. */
	private RbxMaterial materialFor(PrinterState state, ProjectCoordinator.PrintableSlice slice, int extruder)
	{
		if (materials == null)
			return null;

		String filamentId = null;
		if (slice.materials() != null && extruder < slice.materials().size() && slice.materials().get(extruder) != null)
			filamentId = slice.materials().get(extruder).materialId();
		if (filamentId == null || filamentId.isBlank())
			filamentId = (extruder == 0 ? state.getReel0() : state.getReel1()).getFilamentId();
		if (filamentId == null || filamentId.isBlank())
			return null;
		return materials.findById(filamentId).orElse(null);
	}

	private void onProgress(Job job, PrintJobProgress progress)
	{
		int before = (int) Math.round(job.progress * 100);
		job.phase = progress.phase().name();
		job.progress = progress.fraction();
		// A fraction changes far more often than a percentage does; one push per visible change is plenty.
		if ((int) Math.round(job.progress * 100) != before || progress.phase() == PrintJobProgress.Phase.STARTING)
			pushJobs();
	}

	/** Drops a job once its printer has stopped reporting it. Called on every tracked printer's state tick. */
	private void onPrinterState(RegisteredPrinter printer, PrinterState state)
	{
		Job job = jobs.get(printer.getIdentity());
		if (job == null || !"PRINTING".equals(job.phase))
			return;

		if (job.jobId.equals(state.getRunningPrintJobID()))
		{
			job.seenRunning = true;
			if (follow(job, state.getPrintJobLineNumber()))
				pushJobs();
			return;
		}
		if (job.seenRunning || System.nanoTime() - job.startedNanos > UNREPORTED_JOB_GRACE_NANOS)
		{
			jobs.remove(printer.getIdentity(), job);
			discard(job);
			pushJobs();
			notifyEnded(printer, job);
		}
	}

	/** Tells the user a print ended, unless they cancelled it themselves. */
	private void notifyEnded(RegisteredPrinter printer, Job job)
	{
		try
		{
			Following last = job.following;
			int total = job.toolpath.executableLines() > 0 ? job.toolpath.executableLines() : job.totalLines;
			PrintEnd.Kind kind = PrintEnd.classify(job.cancelRequested, job.seenRunning,
					last == null ? 0 : last.line(), total);
			String project = job.projectName == null || job.projectName.isBlank() ? "The print" : job.projectName;
			String name = PrinterJson.displayName(printer);
			String id = printer.getIdentity();
			switch (kind)
			{
				case CANCELLED_BY_USER -> { }
				case FINISHED -> notifications.post(Event.PRINT_FINISHED, "success", null, "Print finished",
						project + " completed in "
								+ PrintEnd.formatElapsed(System.currentTimeMillis() - job.startedAtMillis) + ".",
						name, id, null);
				case DID_NOT_START -> notifications.post(Event.PRINT_FAILED, "danger", null, "Print failed",
						project + " never started on the printer.", name, id, null);
				case STOPPED ->
				{
					int layerCount = job.toolpath.layers().size();
					String where = last == null || layerCount == 0 ? ""
							: " at layer " + (last.position().layer() + 1) + " of " + layerCount;
					notifications.post(Event.PRINT_FAILED, "danger", null, "Print stopped",
							project + " stopped" + where + ".", name, id, null);
				}
			}
		}
		catch (RuntimeException e)
		{
			LOGGER.warn("Could not post the print-ended notification", e);
		}
	}

	/** Tells the user a job could not be sent, unless it was cancelled on purpose. */
	private void notifySendFailed(RegisteredPrinter printer, Job job, Throwable error)
	{
		Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
		if (job.cancelRequested || cause instanceof CancellationException)
			return;
		String project = job.projectName == null || job.projectName.isBlank() ? "The print" : job.projectName;
		String reason = cause.getMessage();
		try
		{
			notifications.post(Event.PRINT_FAILED, "danger", null, "Print failed",
					project + " couldn't be sent" + (reason == null || reason.isBlank() ? "." : ": " + reason),
					PrinterJson.displayName(printer), printer.getIdentity(), null);
		}
		catch (RuntimeException e)
		{
			LOGGER.warn("Could not post the send-failed notification", e);
		}
	}

	/**
	 * Works out where {@code line} (the printer's line number) is on the job's kept slice and gcode.
	 *
	 * @return whether that differs from what was last reported
	 */
	private boolean follow(Job job, int line)
	{
		synchronized (job)
		{
			Following last = job.following;
			if (last != null && last.line() == line)
				return false;
			job.following = new Following(line, job.toolpath.stateAtLine(line), windowOf(job, line));
			return true;
		}
	}

	private static List<PrintJobGcode.Line> windowOf(Job job, int line)
	{
		PrintJobGcode index = job.index;
		if (index == null)
			return List.of();
		try
		{
			return index.window(line, LOG_BEFORE, LOG_AFTER);
		}
		catch (IOException e)
		{
			LOGGER.warn("Could not read gcode lines of {}", job.gcode, e);
			return List.of();
		}
	}

	private static PrintJobGcode indexQuietly(Path gcode)
	{
		try
		{
			return PrintJobGcode.index(gcode);
		}
		catch (IOException e)
		{
			// the print goes ahead; only the live gcode lines are lost
			LOGGER.warn("Could not index {} - the gcode lines won't follow the print", gcode, e);
			return null;
		}
	}

	/** Deletes the job's kept gcode. Safe to repeat. */
	private static void discard(Job job)
	{
		deleteQuietly(job.gcode);
	}

	private void pushJobs()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("printJobs", printJobsJson());
		push(patch.toString());
	}

	private RegisteredPrinter commandTarget()
	{
		return panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
	}

	private static void deleteQuietly(Path gcode)
	{
		try
		{
			Files.deleteIfExists(gcode);
		}
		catch (IOException e)
		{
			LOGGER.warn("Could not delete extracted gcode {}", gcode, e);
		}
	}
}
