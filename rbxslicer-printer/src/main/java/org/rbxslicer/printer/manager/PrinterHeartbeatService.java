package org.rbxslicer.printer.manager;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.rbxslicer.printer.ConnectionStatus;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Periodically probes connected printers for liveness on a background {@link ScheduledExecutorService}.
 *
 * <p>Each tick calls {@link IPrinterConnection#isAlive()} for every
 * {@link ConnectionStatus#CONNECTED} printer and returns the identities of those that did not
 * respond. The owning {@link PrinterManager} wires {@link #setOnResult} to handle the result.
 *
 * <p>Intended to run for the lifetime of the application — started by
 * {@link PrinterManager#start()} and cancelled by {@link PrinterManager#stop()}.
 *
 * <p>{@link #start()} and {@link #cancel()} form a genuine cycle, mirroring
 * {@link org.rbxslicer.printer.network.discovery.ServerDiscoveryService} — each start gets a
 * freshly created scheduler, since a scheduler once shut down by cancel cannot be reused.
 *
 * <p>Typical usage (handled internally by {@link PrinterManager}):
 * <pre>{@code
 * PrinterHeartbeatService hb = new PrinterHeartbeatService(manager::snapshotPrinters);
 * hb.setOnResult(manager::onHeartbeatResult);
 * hb.start();
 * }</pre>
 */
public class PrinterHeartbeatService
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** First heartbeat fires after one full period to let printers connect first. */
	static final int PERIOD_SECONDS = 5;

	/** Supplies a snapshot of currently-tracked printers on each tick. */
	private final Supplier<List<RegisteredPrinter>> printerSnapshot;
	private final int periodSeconds;

	/** Non-null only while running — recreated by every {@link #start()}, shut down by {@link #cancel()}. */
	private ScheduledExecutorService scheduler;

	private final AtomicBoolean running = new AtomicBoolean();

	private volatile Consumer<List<String>> onResult = failed -> {};

	/**
	 * @param printerSnapshot called on the service's background thread each tick to obtain
	 *                        the current list of tracked printers; must be thread-safe
	 */
	public PrinterHeartbeatService(Supplier<List<RegisteredPrinter>> printerSnapshot)
	{
		this(printerSnapshot, PERIOD_SECONDS);
	}

	/** @param periodSeconds overrides {@link #PERIOD_SECONDS} — test seam for fast restart tests. */
	PrinterHeartbeatService(Supplier<List<RegisteredPrinter>> printerSnapshot, int periodSeconds)
	{
		this.printerSnapshot = printerSnapshot;
		this.periodSeconds = periodSeconds;
	}

	/**
	 * Sets the callback invoked with the identities that failed to respond on each tick.
	 *
	 * @param onResult receives the failed identities after each tick
	 */
	public void setOnResult(Consumer<List<String>> onResult)
	{
		this.onResult = onResult != null ? onResult : (failed -> {});
	}

	/**
	 * Starts periodic heartbeats on a freshly created background scheduler. No-op if already
	 * started. Safe to call again after {@link #cancel()}.
	 */
	public synchronized void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler = Executors.newSingleThreadScheduledExecutor(r ->
		{
			Thread t = new Thread(r, "printer-heartbeat");
			t.setDaemon(true);
			return t;
		});
		scheduler.scheduleWithFixedDelay(this::tick, periodSeconds, periodSeconds, TimeUnit.SECONDS);
	}

	/** Stops periodic heartbeats and shuts down the background scheduler. No-op if not started. */
	public synchronized void cancel()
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
			List<RegisteredPrinter> snapshot = printerSnapshot.get();
			LOGGER.debug("Heartbeat tick — {} printer(s) in snapshot", snapshot.size());
			List<String> failed = new PrinterHeartbeatTask(snapshot).call(() -> !running.get());
			onResult.accept(failed);
		}
		catch (Throwable t)
		{
			LOGGER.error("Printer heartbeat tick failed", t);
		}
	}
}
