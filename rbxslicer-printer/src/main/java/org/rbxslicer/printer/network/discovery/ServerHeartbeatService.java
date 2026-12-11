package org.rbxslicer.printer.network.discovery;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Periodically probes connected Root servers for liveness, on a background
 * {@link ScheduledExecutorService}.
 *
 * <p>Each tick calls {@link ServerConnection#isAlive()} (unauthenticated {@code whoareyou}) for
 * every {@link org.rbxslicer.printer.ConnectionStatus#CONNECTED} Root and returns the
 * identities of those that did not respond. The owning {@link ServerManager} wires
 * {@link #setOnResult} to handle the result.
 *
 * <p>{@link #start()} and {@link #cancel()} form a genuine cycle, mirroring
 * {@link ServerDiscoveryService} — each start gets a freshly created scheduler, since a scheduler
 * once shut down by cancel cannot be reused.
 *
 * <p>A different concern from {@link org.rbxslicer.printer.manager.PrinterStatePollService}'s own
 * liveness check — that one derives a printer's liveness from its state-poll outcome instead of a
 * dedicated probe, since Root servers (unlike printers) have no equivalent periodic poll to piggyback on.
 */
class ServerHeartbeatService
{
	private static final Logger LOGGER = LogManager.getLogger();

	static final int PERIOD_SECONDS = 5;

	private final Supplier<List<RegisteredServer>> rootSnapshot;
	private final int periodSeconds;

	/** Non-null only while running — recreated by every {@link #start()}, shut down by {@link #cancel()}. */
	private ScheduledExecutorService scheduler;

	private final AtomicBoolean running = new AtomicBoolean();

	private volatile Consumer<HeartbeatResult> onResult = result -> {};

	ServerHeartbeatService(Supplier<List<RegisteredServer>> rootSnapshot)
	{
		this(rootSnapshot, PERIOD_SECONDS);
	}

	/** @param periodSeconds overrides {@link #PERIOD_SECONDS} — test seam for fast restart tests. */
	ServerHeartbeatService(Supplier<List<RegisteredServer>> rootSnapshot, int periodSeconds)
	{
		this.rootSnapshot = rootSnapshot;
		this.periodSeconds = periodSeconds;
	}

	/**
	 * Sets the callback invoked with the result of each tick.
	 *
	 * @param onResult receives the failed/recovered identities after each tick
	 */
	void setOnResult(Consumer<HeartbeatResult> onResult)
	{
		this.onResult = onResult != null ? onResult : (result -> {});
	}

	/**
	 * Starts periodic heartbeats on a freshly created background scheduler. No-op if already
	 * started. Safe to call again after {@link #cancel()}.
	 */
	synchronized void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler = Executors.newSingleThreadScheduledExecutor(r ->
		{
			Thread t = new Thread(r, "root-heartbeat");
			t.setDaemon(true);
			return t;
		});
		scheduler.scheduleWithFixedDelay(this::tick, periodSeconds, periodSeconds, TimeUnit.SECONDS);
	}

	/** Stops periodic heartbeats and shuts down the background scheduler. No-op if not started. */
	synchronized void cancel()
	{
		if (!running.compareAndSet(true, false))
			return;
		scheduler.shutdownNow();
		scheduler = null;
	}

	private void tick()
	{
		try
		{
			List<RegisteredServer> snapshot = rootSnapshot.get();
			LOGGER.debug("Root heartbeat tick - {} Root(s) in snapshot", snapshot.size());
			HeartbeatResult result = new ServerHeartbeatTask(snapshot).call(() -> !running.get());
			onResult.accept(result);
		}
		catch (Throwable t)
		{
			LOGGER.error("Root heartbeat tick failed", t);
		}
	}
}
