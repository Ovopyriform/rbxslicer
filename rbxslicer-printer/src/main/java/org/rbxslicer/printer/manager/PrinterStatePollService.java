package org.rbxslicer.printer.manager;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Periodically refreshes {@link RegisteredPrinter#getState()} for every
 * {@link ConnectionStatus#CONNECTED} printer, on a background {@link ScheduledExecutorService}.
 *
 * <p>Each tick fires {@link PrinterStatePoll#poll} for every connected printer and returns
 * immediately — each poll runs asynchronously on its own printer's {@link PrinterCommsChannel} and
 * applies its result independently, so this service's tick never blocks waiting for I/O.
 *
 * <p>Distinct from {@link PrinterHeartbeatService}: this service only reads state and never changes
 * {@link ConnectionStatus} — the heartbeat remains the sole owner of disconnect decisions.
 *
 * <p>Intended to run for the lifetime of the application — started by {@link PrinterManager#start()}
 * and cancelled by {@link PrinterManager#stop()}. {@link #start()}/{@link #cancel()} form a genuine
 * cycle, mirroring {@link org.rbxslicer.printer.network.discovery.ServerDiscoveryService} — each
 * start gets a freshly created scheduler, since a scheduler once shut down by cancel cannot be
 * reused.
 */
public class PrinterStatePollService
{
	private static final Logger LOGGER = LogManager.getLogger();

	static final int PERIOD_SECONDS = 1;

	private final Supplier<List<RegisteredPrinter>> printerSnapshot;
	private final Consumer<Runnable> fxDispatcher;
	private final PrintHeadLibraryManager printHeads;
	private final int periodSeconds;

	/** Non-null only while running — recreated by every {@link #start()}, shut down by {@link #cancel()}. */
	private ScheduledExecutorService scheduler;

	private final AtomicBoolean running = new AtomicBoolean();

	/**
	 * @param printerSnapshot called on the service's background thread each tick to obtain the
	 *                        current list of tracked printers; must be thread-safe
	 * @param fxDispatcher    marshals each poll's resulting state update onto the event dispatch
	 *                        thread
	 * @param printHeads      resolves a head's type code to its {@code RbxPrintHead} definition
	 */
	public PrinterStatePollService(Supplier<List<RegisteredPrinter>> printerSnapshot,
			Consumer<Runnable> fxDispatcher, PrintHeadLibraryManager printHeads)
	{
		this(printerSnapshot, fxDispatcher, printHeads, PERIOD_SECONDS);
	}

	/** @param periodSeconds overrides {@link #PERIOD_SECONDS} — test seam for fast restart tests. */
	PrinterStatePollService(Supplier<List<RegisteredPrinter>> printerSnapshot,
			Consumer<Runnable> fxDispatcher, PrintHeadLibraryManager printHeads, int periodSeconds)
	{
		this.printerSnapshot = printerSnapshot;
		this.fxDispatcher = fxDispatcher;
		this.printHeads = printHeads;
		this.periodSeconds = periodSeconds;
	}

	/**
	 * Starts periodic state polling on a freshly created background scheduler. No-op if already
	 * started. Safe to call again after {@link #cancel()}.
	 */
	public synchronized void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler = Executors.newSingleThreadScheduledExecutor(r ->
		{
			Thread t = new Thread(r, "printer-state-poll");
			t.setDaemon(true);
			return t;
		});
		scheduler.scheduleWithFixedDelay(this::tick, periodSeconds, periodSeconds, TimeUnit.SECONDS);
	}

	/** Stops periodic state polling and shuts down the background scheduler. No-op if not started. */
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
			LOGGER.debug("State poll tick — {} printer(s) in snapshot", snapshot.size());
			for (RegisteredPrinter p : snapshot)
			{
				if (!running.get())
					break;

				if (p.getStatus() != ConnectionStatus.CONNECTED)
					continue;

				PrinterStatePoll.poll(p, fxDispatcher, printHeads);
			}
		}
		catch (Throwable t)
		{
			LOGGER.error("Printer state poll tick failed", t);
		}
	}
}
