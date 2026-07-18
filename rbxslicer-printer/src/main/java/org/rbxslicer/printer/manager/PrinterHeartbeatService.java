package org.rbxslicer.printer.manager;

import java.util.List;
import java.util.function.Supplier;

import org.rbxslicer.printer.ConnectionStatus;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * JavaFX {@link ScheduledService} that periodically probes connected printers for liveness.
 *
 * <p>Each tick calls {@link IPrinterConnection#isAlive()} for every
 * {@link ConnectionStatus#CONNECTED} printer and returns the identities of those that did not
 * respond. The owning {@link PrinterManager} wires {@code setOnSucceeded} to handle the result.
 *
 * <p>Intended to run for the lifetime of the application — started by
 * {@link PrinterManager#start()} and cancelled by {@link PrinterManager#stop()}.
 *
 * <p>Typical usage (handled internally by {@link PrinterManager}):
 * <pre>{@code
 * PrinterHeartbeatService hb = new PrinterHeartbeatService(manager::snapshotPrinters);
 * hb.setOnSucceeded(e -> manager.onHeartbeatResult(hb.getValue()));
 * hb.start(); // must be on JavaFX Application Thread
 * }</pre>
 */
public class PrinterHeartbeatService extends ScheduledService<List<String>>
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** First heartbeat fires after one full period to let printers connect first. */
	static final int PERIOD_SECONDS = 5;

	/** Supplies a snapshot of currently-tracked printers on each tick. */
	private final Supplier<List<RegisteredPrinter>> printerSnapshot;

	/**
	 * @param printerSnapshot called on the service's background thread each tick to obtain
	 *                        the current list of tracked printers; must be thread-safe
	 */
	public PrinterHeartbeatService(Supplier<List<RegisteredPrinter>> printerSnapshot)
	{
		this.printerSnapshot = printerSnapshot;
		setPeriod(Duration.seconds(PERIOD_SECONDS));
		setDelay(Duration.seconds(PERIOD_SECONDS));
	}

	@Override
	protected Task<List<String>> createTask()
	{
		List<RegisteredPrinter> snapshot = printerSnapshot.get();
		LOGGER.debug("Heartbeat tick — {} printer(s) in snapshot", snapshot.size());
		return new PrinterHeartbeatTask(snapshot);
	}
}
