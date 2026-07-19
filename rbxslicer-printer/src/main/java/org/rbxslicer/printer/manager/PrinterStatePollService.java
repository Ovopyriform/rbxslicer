package org.rbxslicer.printer.manager;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * JavaFX {@link ScheduledService} that periodically refreshes {@link RegisteredPrinter#getState()}
 * for every {@link ConnectionStatus#CONNECTED} printer.
 *
 * <p>Each tick fires {@link PrinterStatePoll#poll} for every connected printer and returns
 * immediately — each poll runs asynchronously on its own printer's {@link PrinterCommsChannel} and
 * applies its result independently, so this service's {@link Task} never blocks waiting for I/O.
 *
 * <p>Distinct from {@link PrinterHeartbeatService}: this service only reads state and never changes
 * {@link ConnectionStatus} — the heartbeat remains the sole owner of disconnect decisions.
 *
 * <p>Intended to run for the lifetime of the application — started by {@link PrinterManager#start()}
 * and cancelled by {@link PrinterManager#stop()}.
 */
public class PrinterStatePollService extends ScheduledService<Void>
{
	private static final Logger LOGGER = LogManager.getLogger();

	static final int PERIOD_SECONDS = 1;

	private final Supplier<List<RegisteredPrinter>> printerSnapshot;
	private final Consumer<Runnable> fxDispatcher;
	private final PrintHeadLibraryManager printHeads;

	/**
	 * @param printerSnapshot called on the service's background thread each tick to obtain the
	 *                        current list of tracked printers; must be thread-safe
	 * @param fxDispatcher    marshals each poll's resulting state update onto the JavaFX
	 *                        Application Thread
	 * @param printHeads      resolves a head's type code to its {@code RbxPrintHead} definition
	 */
	public PrinterStatePollService(Supplier<List<RegisteredPrinter>> printerSnapshot,
			Consumer<Runnable> fxDispatcher, PrintHeadLibraryManager printHeads)
	{
		this.printerSnapshot = printerSnapshot;
		this.fxDispatcher = fxDispatcher;
		this.printHeads = printHeads;
		setPeriod(Duration.seconds(PERIOD_SECONDS));
		setDelay(Duration.seconds(PERIOD_SECONDS));
	}

	@Override
	protected Task<Void> createTask()
	{
		List<RegisteredPrinter> snapshot = printerSnapshot.get();
		LOGGER.debug("State poll tick — {} printer(s) in snapshot", snapshot.size());
		return new PrinterStatePollTask(snapshot, fxDispatcher, printHeads);
	}

	private static final class PrinterStatePollTask extends Task<Void>
	{
		private final List<RegisteredPrinter> snapshot;
		private final Consumer<Runnable> fxDispatcher;
		private final PrintHeadLibraryManager printHeads;

		PrinterStatePollTask(List<RegisteredPrinter> snapshot, Consumer<Runnable> fxDispatcher,
				PrintHeadLibraryManager printHeads)
		{
			this.snapshot = snapshot;
			this.fxDispatcher = fxDispatcher;
			this.printHeads = printHeads;
		}

		@Override
		protected Void call()
		{
			for (RegisteredPrinter p : snapshot)
			{
				if (isCancelled())
					break;

				if (p.getStatus() != ConnectionStatus.CONNECTED)
					continue;

				PrinterStatePoll.poll(p, fxDispatcher, printHeads);
			}
			return null;
		}
	}
}
