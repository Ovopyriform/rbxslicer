package org.rbxslicer.browser;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.state.PrinterState;

/**
 * JSON view mapping for the printers panel and the Add Printer modal.
 *
 * <p>{@link RegisteredPrinter} and {@link RegisteredServer} are not Jackson-serializable — they
 * are live objects holding listener lists and comms channels — so every shape here is a view DTO
 * assembled by hand, not a direct serialization.
 *
 * <p>A network-discovered printer's {@code model}/{@code edition}/{@code serialNumber}/
 * {@code firmwareVersion}/{@code friendlyName} are Root-derived placeholders until the printer is
 * actually connected (see {@code rbxslicer-printer/CLAUDE.md}'s "Network printers' model/edition/
 * serial are unknown at discovery time" note) — {@link #discoveredPrinterSummaryJson} deliberately
 * omits all of them except {@code friendlyName} (the Root's own name, which is at least honest
 * about what it is), rather than render a serial number or firmware version that isn't real.
 */
final class PrinterJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private PrinterJson() {}

	// -------------------------------------------------------------------------
	// Registered printers (the panel)
	// -------------------------------------------------------------------------

	static ArrayNode printersArray(List<RegisteredPrinter> printers)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (RegisteredPrinter p : printers)
			array.add(printerSummaryJson(p));
		return array;
	}

	/**
	 * The printer hardware models a virtual printer can be added as — the Add Printer modal's
	 * "Virtual printer" model dropdown. Static for the lifetime of the app (the bundled definition
	 * set never changes at runtime), so this is hydrated once via {@code getAppState}'s {@code
	 * printerModels} field rather than pushed.
	 *
	 * @param models the definition set from {@link PrinterSubsystem#printerModels()}
	 */
	static ArrayNode printerModelsArray(List<RbxPrinter> models)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (RbxPrinter model : models)
			array.add(MAPPER.createObjectNode().put("id", model.getId()).put("name", model.getName()));
		return array;
	}

	/**
	 * Flattens one tracked printer into the shape {@code workspace-mode.js} renders as a
	 * {@code <printer-card>}. {@code status}/{@code statusLabel} are derived from
	 * {@link ConnectionStatus} plus the printer's live {@link PrinterState} (see
	 * {@link #displayStatus}/{@link #displayStatusLabel}) — deliberately kept to three states
	 * (idle/busy/offline) rather than the design's finer idle/printing/warn/offline/virtual
	 * vocabulary, since {@code PrinterState} carries enough signal to say a printer is doing
	 * something but not enough to say safely *what* (no progress, no remaining-filament level —
	 * see those methods' own Javadoc). {@code removable} is {@code false} only for USB — see
	 * {@link PrinterSubsystem#removePrinter}.
	 */
	static ObjectNode printerSummaryJson(RegisteredPrinter p)
	{
		DiscoveredPrinter dp = p.getDiscoveredPrinter();
		String name = p.getDefinition().map(RbxPrinter::getName)
				.orElseGet(() -> dp.getModel() != null && !dp.getModel().isBlank() ? dp.getModel() : p.getIdentity());

		return MAPPER.createObjectNode()
				.put("identity", p.getIdentity())
				.put("name", name)
				.put("connectionType", p.getType().name())
				.put("status", displayStatus(p.getStatus(), p.getState()))
				.put("statusLabel", displayStatusLabel(p.getStatus(), p.getState()))
				.put("meta", metaLine(p.getType(), dp))
				.put("serverAddress", p.getType() == ConnectionType.NETWORK ? dp.getServerAddress() : null)
				.put("colourHex", dp.getColourHex())
				.put("removable", p.getType() != ConnectionType.USB);
	}

	/**
	 * Package-private (not {@code private}) so {@code PrinterJsonTest} can exercise the
	 * {@link ConnectionStatus}/{@link PrinterState} → display-status mapping directly —
	 * {@link RegisteredPrinter}'s constructors are package-private to
	 * {@code org.rbxslicer.printer.manager}, so a test in this module can't build one to drive
	 * {@link #printerSummaryJson} end-to-end.
	 *
	 * <p>{@code CONNECTED} is {@code busy} whenever the printer is doing anything at all — a
	 * running job, a non-idle {@link BusyStatus} (loading/unloading filament, or the firmware's
	 * generic "busy"), or a non-{@code NOT_PAUSED} {@link PauseStatus} (pausing, paused, resuming).
	 * {@code CONNECTING} is {@code idle}, not {@code busy} — connecting isn't the printer doing
	 * work, it's this app still finding out what state it's in.
	 */
	static String displayStatus(ConnectionStatus status, PrinterState state)
	{
		return switch (status)
		{
			case CONNECTED -> isBusy(state) ? "busy" : "idle";
			case CONNECTING -> "idle";
			case DISCONNECTED, ERROR -> "offline";
		};
	}

	/** Package-private for the same reason as {@link #displayStatus} — see its Javadoc. */
	static String displayStatusLabel(ConnectionStatus status, PrinterState state)
	{
		return switch (status)
		{
			case CONNECTED -> isBusy(state) ? "Busy" : "Idle";
			case CONNECTING -> "Connecting…";
			case DISCONNECTED -> "Offline";
			case ERROR -> "Error";
		};
	}

	/**
	 * Whether the printer is doing anything at all — deliberately not which thing. Distinguishing
	 * "printing" from "loading filament" from "pausing" as separate user-facing states would need
	 * a job-progress fraction (no total line count exists to divide {@code printJobLineNumber} by)
	 * and a "Reel low" remaining-filament level ({@link org.rbxslicer.printer.state.ReelState}
	 * carries none) that this bridge doesn't have — see {@code rbxslicer-ui/CLAUDE.md}'s component
	 * map row for the printers panel.
	 */
	private static boolean isBusy(PrinterState state)
	{
		return state.getBusyStatus() != BusyStatus.NOT_BUSY
				|| state.getPauseStatus() != PauseStatus.NOT_PAUSED
				|| (state.getRunningPrintJobID() != null && !state.getRunningPrintJobID().isBlank());
	}

	/**
	 * Package-private, and takes {@link ConnectionType}/{@link DiscoveredPrinter} rather than a
	 * {@link RegisteredPrinter} for the same reason as {@link #displayStatus} — see its Javadoc.
	 */
	static String metaLine(ConnectionType type, DiscoveredPrinter dp)
	{
		return switch (type)
		{
			case USB -> "USB · " + orDash(dp.getPortPath());
			case NETWORK -> "Network · " + orDash(dp.getServerAddress());
			case VIRTUAL -> "Virtual";
		};
	}

	private static String orDash(String value)
	{
		return value == null || value.isBlank() ? "—" : value;
	}

	// -------------------------------------------------------------------------
	// Discovery (the Add Printer modal)
	// -------------------------------------------------------------------------

	/**
	 * The full discovery snapshot — Root servers found so far, printers found on Roots the user has
	 * already paired, and whether a scan is currently running. One shape for every discovery
	 * command response (see {@code BridgeContract}'s discovery commands).
	 *
	 * @param roots discovered Roots, each stamped with whether it's already paired
	 * @param registeredRoots the currently tracked Roots, to resolve each discovered Root's paired flag
	 * @param discoveredPrinters printers found on paired Roots
	 * @param registeredPrinters the currently tracked printers, to resolve each discovered printer's added flag
	 * @param scanning whether discovery is currently running
	 */
	static ObjectNode discoveryStateJson(List<DiscoveredServer> roots, List<RegisteredServer> registeredRoots,
			List<DiscoveredPrinter> discoveredPrinters, List<RegisteredPrinter> registeredPrinters,
			boolean scanning)
	{
		ObjectNode state = MAPPER.createObjectNode();
		state.put("scanning", scanning);

		ArrayNode rootsArray = MAPPER.createArrayNode();
		for (DiscoveredServer root : roots)
			rootsArray.add(rootSummaryJson(root, isPaired(root, registeredRoots)));
		state.set("roots", rootsArray);

		ArrayNode printersArray = MAPPER.createArrayNode();
		for (DiscoveredPrinter dp : discoveredPrinters)
			printersArray.add(discoveredPrinterSummaryJson(dp, isAdded(dp, registeredPrinters)));
		state.set("discoveredPrinters", printersArray);

		return state;
	}

	private static boolean isPaired(DiscoveredServer root, List<RegisteredServer> registeredRoots)
	{
		for (RegisteredServer r : registeredRoots)
		{
			if (r.getDiscoveredRoot().getServerAddress().equals(root.getServerAddress()))
				return true;
		}
		return false;
	}

	/**
	 * A discovered printer is "added" once a tracked printer shares its Root address — network
	 * printer identity at discovery time is an opaque per-session handle (see class Javadoc), so
	 * this can only match on {@code serverAddress}, not on any printer-level id. Good enough for
	 * this panel: a Root has few enough printers that "one has already been added from this Root"
	 * is what {@code added} needs to convey, not per-printer precision.
	 */
	private static boolean isAdded(DiscoveredPrinter dp, List<RegisteredPrinter> registeredPrinters)
	{
		for (RegisteredPrinter p : registeredPrinters)
		{
			if (p.getType() == ConnectionType.NETWORK
					&& dp.getServerAddress().equals(p.getDiscoveredPrinter().getServerAddress()))
				return true;
		}
		return false;
	}

	/** Package-private so {@code PrinterJsonTest} can exercise it without a {@link RegisteredServer}
	 *  (package-private constructors — see {@link #displayStatus}'s Javadoc for the same reasoning). */
	static ObjectNode rootSummaryJson(DiscoveredServer root, boolean paired)
	{
		return MAPPER.createObjectNode()
				.put("serverAddress", root.getServerAddress())
				.put("name", root.getName())
				.put("serverVersion", root.getServerVersion())
				.put("printerCount", root.getPrinterCount())
				.put("upgradeStatus", root.getUpgradeStatus())
				.put("paired", paired);
	}

	/**
	 * Deliberately omits {@code model}/{@code edition}/{@code serialNumber}/{@code firmwareVersion}
	 * — see class Javadoc. {@code friendlyName} is the Root's own name at this stage, not the
	 * printer's, which is why the UI's row meta reads "on &lt;Root name&gt;" rather than a fake
	 * machine-identity line.
	 */
	/** Package-private so {@code PrinterJsonTest} can exercise it directly — see {@link #displayStatus}'s Javadoc. */
	static ObjectNode discoveredPrinterSummaryJson(DiscoveredPrinter dp, boolean added)
	{
		return MAPPER.createObjectNode()
				.put("printerID", dp.getPrinterID())
				.put("serverAddress", dp.getServerAddress())
				.put("friendlyName", dp.getFriendlyName())
				.put("colourHex", dp.getColourHex())
				.put("added", added);
	}
}
