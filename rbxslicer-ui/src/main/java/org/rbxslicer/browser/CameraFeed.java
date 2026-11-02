package org.rbxslicer.browser;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Monitor's Camera tab feed: while the page has it open, takes a snapshot from the active
 * printer's Root camera every {@link #PERIOD_SECONDS} seconds and tells the page when a new one is
 * ready. Owned by {@link MonitorCoordinator}, which exposes it over the bridge
 * ({@code BridgeContract#CMD_START_CAMERA_FEED}/{@code #CMD_STOP_CAMERA_FEED}); split out only so
 * it can be tested without a real scheduler.
 *
 * <h3>Why Java polls, and how the picture travels</h3>
 * The page starts and stops the feed — as it does the printer-detail push — rather than polling
 * itself (Rule B-6). A pushed frame carries no pixels: the JPEG is kept here and the page loads it
 * from {@code app://printer-camera/<identity>?rev=N} ({@link PrinterCameraResourceHandler}), so a
 * ~hundreds-of-KB image never goes through the JSON bridge (Rule J-4).
 *
 * <h3>Timing</h3>
 * {@code scheduleWithFixedDelay}: the five seconds count from the end of one snapshot to the start
 * of the next, so a slow one (the Root's script allows 15 s) never overlaps the next. The first is
 * taken at once. A result that lands after {@link #stop()} is dropped (the {@link #generation}
 * check), and {@link #stop()} forgets every frame so a later open never shows a stale picture as
 * current.
 *
 * <h3>Threading</h3>
 * {@link #tick()} runs, and blocks, on the feed's own daemon thread — never a CEF or printer-io
 * thread. State is guarded by this object's monitor; pushes happen under it so a late frame can't
 * land after {@link #stop()}'s "no frame" push.
 */
final class CameraFeed
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** Seconds between the end of one snapshot and the start of the next. */
	static final long PERIOD_SECONDS = 5;

	/** Snapshot size asked of the Root. There is no per-camera profile yet, so every camera gets 1080p. */
	static final int WIDTH = 1920;
	static final int HEIGHT = 1080;

	/** One taken snapshot. {@code rev} is unique across the feed, so it is the page's cache-buster. */
	record Frame(byte[] jpeg, long rev, long capturedAt)
	{
	}

	private final Supplier<Optional<RegisteredPrinter>> activePrinter;
	private final PrinterSubsystem subsystem;
	private final Consumer<String> push;
	private final ScheduledExecutorService scheduler;

	/** Latest frame per printer identity. Cleared on {@link #stop()}. */
	private final Map<String, Frame> latest = new HashMap<>();

	/** The running schedule, or {@code null} while stopped. */
	private ScheduledFuture<?> task;

	/** Bumped on every start and stop; a snapshot only lands if it began under the current value. */
	private long generation;

	private long lastRev;

	/** Whether the previous tick failed — so a camera that stays down logs once, not every 5 s. */
	private boolean failing;

	/**
	 * @param activePrinter the printer the page is showing — read afresh on every tick, so the feed
	 *                      follows the active-printer selection without being told
	 * @param subsystem     where snapshots come from
	 * @param push          pushes a JSON state patch to the page ({@code MonitorCoordinator#push})
	 */
	CameraFeed(Supplier<Optional<RegisteredPrinter>> activePrinter, PrinterSubsystem subsystem,
			Consumer<String> push)
	{
		this(activePrinter, subsystem, push, Executors.newSingleThreadScheduledExecutor(runnable ->
		{
			Thread thread = new Thread(runnable, "camera-feed");
			thread.setDaemon(true);
			return thread;
		}));
	}

	/** Test seam: a scheduler the test drives by hand. */
	CameraFeed(Supplier<Optional<RegisteredPrinter>> activePrinter, PrinterSubsystem subsystem,
			Consumer<String> push, ScheduledExecutorService scheduler)
	{
		this.activePrinter = activePrinter;
		this.subsystem = subsystem;
		this.push = push;
		this.scheduler = scheduler;
	}

	/** Starts taking snapshots, the first at once. Idempotent. */
	synchronized void start()
	{
		if (task != null)
			return;

		generation++;
		failing = false;
		task = scheduler.scheduleWithFixedDelay(this::tick, 0, PERIOD_SECONDS, TimeUnit.SECONDS);
		LOGGER.debug("Camera feed started");
	}

	/**
	 * Stops taking snapshots, forgets every frame and tells the page there is none. Idempotent. A
	 * snapshot already in flight is not interrupted (it is blocked in an HTTP read) but its result
	 * is dropped.
	 */
	synchronized void stop()
	{
		if (task == null)
			return;

		task.cancel(false);
		task = null;
		generation++;
		latest.clear();
		push.accept("{\"cameraFrame\":null}");
		LOGGER.debug("Camera feed stopped");
	}

	/** Stops the feed and its thread for good — app shutdown. */
	synchronized void shutdown()
	{
		stop();
		scheduler.shutdownNow();
	}

	/** @return the JPEG last taken for {@code identity}, or {@code null} if there is none */
	synchronized byte[] frame(String identity)
	{
		Frame frame = latest.get(identity);
		return frame != null ? frame.jpeg() : null;
	}

	/** One snapshot. Package-visible so a test can run it without waiting out the period. */
	void tick()
	{
		long startedUnder;
		synchronized (this)
		{
			if (task == null)
				return;
			startedUnder = generation;
		}

		Optional<RegisteredPrinter> active = activePrinter.get();
		if (active.isEmpty())
			return;

		RegisteredPrinter printer = active.get();
		String identity = printer.getIdentity();
		try
		{
			byte[] jpeg = subsystem.takeCameraSnapshot(printer, WIDTH, HEIGHT);
			synchronized (this)
			{
				if (generation != startedUnder)
					return;

				Frame frame = new Frame(jpeg, ++lastRev, System.currentTimeMillis());
				latest.put(identity, frame);
				if (failing)
					LOGGER.info("Camera snapshot recovered for {}", identity);
				failing = false;
				push.accept(frameJson(identity, frame, null));
			}
		}
		catch (Exception ex)
		{
			// Everything, not just the expected IOException/IllegalStateException: an exception
			// escaping a scheduleWithFixedDelay task cancels every later run, silently ending the feed.
			String reason = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
			synchronized (this)
			{
				if (generation != startedUnder)
					return;

				if (!failing)
					LOGGER.warn("Camera snapshot failed for {}: {}", identity, reason);
				else
					LOGGER.debug("Camera snapshot still failing for {}: {}", identity, reason);
				failing = true;
				// The last good frame stays on the page; the error rides alongside it.
				push.accept(frameJson(identity, latest.get(identity), reason));
			}
		}
	}

	/**
	 * The {@code cameraFrame} patch: {@code {identity, rev?, capturedAt?, error?}}. No pixels —
	 * the page loads the picture from {@code app://printer-camera/...?rev=<rev>}.
	 */
	private static String frameJson(String identity, Frame frame, String error)
	{
		ObjectNode body = MAPPER.createObjectNode();
		body.put("identity", identity);
		if (frame != null)
		{
			body.put("rev", frame.rev());
			body.put("capturedAt", frame.capturedAt());
		}
		if (error != null)
			body.put("error", error);

		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("cameraFrame", body);
		return patch.toString();
	}
}
