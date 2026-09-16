package org.rbxslicer.browser;

import java.util.NoSuchElementException;
import java.util.function.BiConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges the Monitor idle status page's single-printer live-telemetry watch to the JS layer —
 * split out of {@code PrinterDiscoveryCoordinator} (now {@link PrinterPanelCoordinator}), the
 * same way {@link ProjectCoordinator} was split out for projects (see that class's own Javadoc):
 * neither the printers panel nor its coordinator needs to know the Monitor page exists.
 *
 * <p>There is deliberately no separate "watched printer" identity here — the Monitor page always
 * follows the panel's own active-printer selection (see class Javadoc's own "Active printer"
 * section on {@link PrinterPanelCoordinator}), so a second, independently-settable identity would
 * just be a redundant source of truth that could drift from it. {@link #detailEnabled} tracks
 * only whether the Monitor page is currently open at all.
 *
 * <h3>Dialog-scoped</h3>
 * {@link #startPrinterDetail()}/{@link #stopPrinterDetail()} are dialog-scoped, like
 * {@code PrinterDiscoveryCoordinator#startDiscovery}/{@code #stopDiscovery} — the Monitor page
 * starts on mount and stops on unmount (see
 * {@code BridgeContract#CMD_START_PRINTER_DETAIL}/{@code #CMD_STOP_PRINTER_DETAIL}).
 *
 * <h3>Threading</h3>
 * {@link #pushIfActive} is called from {@link PrinterPanelCoordinator#addPrinterStateListener}
 * synchronously on whatever thread a tracked printer's live state ticked on — not necessarily
 * {@code AppBridge}'s {@code printer-io} thread. {@link #detailEnabled} is {@code volatile} for
 * that reason: read from whichever thread a tick fires on, written from {@code printer-io} by
 * {@link #startPrinterDetail()}/{@link #stopPrinterDetail()}.
 */
@Singleton
public class MonitorCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final PrinterPanelCoordinator panelCoordinator;

	private final BiConsumer<RegisteredPrinter, PrinterState> onPrinterStateTick = this::pushIfActive;
	private final Runnable onActivePrinterChanged = this::pushActivePrinterDetail;

	/** Whether the Monitor page is currently open — see class Javadoc's own note on why there is no
	 *  separate watched-printer identity. Volatile — see class Javadoc's "Threading" section. */
	private volatile boolean detailEnabled;

	@Inject
	public MonitorCoordinator(PrinterPanelCoordinator panelCoordinator)
	{
		this.panelCoordinator = panelCoordinator;
	}

	/** Subscribes to every tracked printer's live state tick and to active-printer changes. Call
	 *  once, at app startup. */
	public void start()
	{
		panelCoordinator.addPrinterStateListener(onPrinterStateTick);
		panelCoordinator.addActivePrinterListener(onActivePrinterChanged);
		LOGGER.info("MonitorCoordinator started");
	}

	/** Unsubscribes. Call on window close. */
	public void stop()
	{
		panelCoordinator.removePrinterStateListener(onPrinterStateTick);
		panelCoordinator.removeActivePrinterListener(onActivePrinterChanged);
		detailEnabled = false;
		LOGGER.info("MonitorCoordinator stopped");
	}

	/**
	 * Starts pushing the active printer's live {@link PrinterState} detail — see
	 * {@code BridgeContract#CMD_START_PRINTER_DETAIL}. Always follows whichever printer is
	 * currently active in the panel; every tracked printer already carries a {@link PrinterState}
	 * listener via {@link PrinterPanelCoordinator}, so this adds no new listener — it just tells
	 * {@link #pushIfActive} to start pushing.
	 *
	 * @throws NoSuchElementException if no printer is currently active
	 */
	public ObjectNode startPrinterDetail()
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		detailEnabled = true;
		return PrinterJson.printerStateJson(printer.getIdentity(), printer.getState());
	}

	/** Idempotent. See {@code BridgeContract#CMD_STOP_PRINTER_DETAIL}. */
	public void stopPrinterDetail()
	{
		detailEnabled = false;
	}

	/**
	 * Pushes {@code {printerState: {...}}} if {@code p} is the currently-active printer and detail
	 * is enabled; otherwise a no-op. Called from every tracked printer's live state tick (see
	 * {@link PrinterPanelCoordinator#addPrinterStateListener}) — unlike
	 * {@link PrinterPanelCoordinator}'s own coarse push, this pushes on every tick with no dedup,
	 * since a live temperature readout is expected to change every tick and
	 * {@link PrinterJson#printerStateJson} is cheap.
	 */
	private void pushIfActive(RegisteredPrinter p, PrinterState state)
	{
		if (!detailEnabled || !p.getIdentity().equals(panelCoordinator.activePrinterId()))
			return;

		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("printerState", PrinterJson.printerStateJson(p.getIdentity(), state));
		push(patch.toString());
	}

	/**
	 * Pushes fresh detail for the newly-active printer as soon as the selection changes, rather
	 * than waiting for its next {@link PrinterState} tick (up to ~1s away) — the Monitor page
	 * following a different active printer should show that printer's own temperatures
	 * immediately, not the previous printer's stale readout for a moment.
	 */
	private void pushActivePrinterDetail()
	{
		if (!detailEnabled)
			return;
		panelCoordinator.activePrinter().ifPresent(p -> pushIfActive(p, p.getState()));
	}
}
