package org.rbxslicer.browser;

import java.io.IOException;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.manager.PrinterSubsystem;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges {@link PrinterSubsystem} to the JS layer: JSON mapping ({@link PrinterJson}) and pushing
 * state slices through {@link #setStateSink}. {@link AppBridge}'s printer handlers call this class,
 * never {@code PrinterSubsystem}/{@code PrinterManager}/{@code ServerManager} directly — all the
 * actual object-graph wiring (Root↔printer cascade, persisted-set restore ordering, app-lifetime
 * start/stop, the dialog-scoped discovery session) lives in {@link PrinterSubsystem} itself, in
 * {@code rbxslicer-printer}, not here — "a network printer follows its Root" is a rule of that
 * module, not of this UI.
 *
 * <h3>App-lifetime vs. dialog-scoped</h3>
 * {@link #start()}/{@link #stop()} run once, for the app's whole lifetime, and just forward to
 * {@link PrinterSubsystem#start()}/{@link PrinterSubsystem#stop()} plus registering this class's own
 * push listeners. {@link #startDiscovery()}/{@link #stopDiscovery()} are dialog-scoped: the Add
 * Printer modal starts network discovery on open and stops it on close.
 *
 * <h3>Push</h3>
 * {@link #setStateSink} wires a {@code Consumer<String>} to {@code BrowserPanel#pushStateUpdate}
 * once the browser exists. {@link PrinterSubsystem#addPrinterChangeListener}/
 * {@link PrinterSubsystem#addDiscoveryListener} push their affected state slice (Rule B-6) — every
 * registered printer and every discovered Root/printer reaches the UI without it ever polling.
 * Before the sink is wired, pushes are silently dropped; {@code CMD_GET_APP_STATE}'s handshake-time
 * hydration (see {@link AppBridge#handleGetAppState}) is what covers that gap, not a queue.
 *
 * <h3>Threading</h3>
 * Callback registration (this class's own methods) always runs on {@code AppBridge}'s
 * {@code printer-io} thread, so no synchronization is needed here beyond what
 * {@link PrinterSubsystem} already does internally.
 */
@Singleton
public class PrinterDiscoveryCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final PrinterSubsystem subsystem;

	/** Pushes a JSON state patch to the JS layer. No-op until {@link #setStateSink} is called. */
	private volatile Consumer<String> stateSink = json -> {};

	private final Runnable onPrinterManagerChanged = this::pushPrinters;
	private final Runnable onDiscoveryChanged = this::pushDiscovery;

	@Inject
	public PrinterDiscoveryCoordinator(PrinterSubsystem subsystem)
	{
		this.subsystem = subsystem;
	}

	// -------------------------------------------------------------------------
	// App lifetime
	// -------------------------------------------------------------------------

	/** Starts {@link PrinterSubsystem} and registers this class's push listeners. */
	public void start()
	{
		subsystem.addPrinterChangeListener(onPrinterManagerChanged);
		subsystem.addDiscoveryListener(onDiscoveryChanged);
		subsystem.start();
		LOGGER.info("PrinterDiscoveryCoordinator started");
	}

	/** Stops {@link PrinterSubsystem} (which stops any in-progress discovery too). Call on window close. */
	public void stop()
	{
		subsystem.stop();
		subsystem.removePrinterChangeListener(onPrinterManagerChanged);
		subsystem.removeDiscoveryListener(onDiscoveryChanged);
		LOGGER.info("PrinterDiscoveryCoordinator stopped");
	}

	/**
	 * Wires the sink pushes go through — {@code BrowserPanel::pushStateUpdate}, set once the
	 * browser exists. Safe to call from any thread; {@code null} restores the no-op default.
	 */
	public void setStateSink(Consumer<String> stateSink)
	{
		this.stateSink = stateSink != null ? stateSink : (json -> {});
	}

	// -------------------------------------------------------------------------
	// Dialog-scoped discovery
	// -------------------------------------------------------------------------

	/** @return the current discovery state, for the command's immediate response */
	public ObjectNode startDiscovery()
	{
		subsystem.startDiscovery();
		return discoveryStateJson();
	}

	/** Idempotent. */
	public void stopDiscovery()
	{
		subsystem.stopDiscovery();
	}

	/**
	 * Manual "add by IP or hostname" — a one-shot blocking probe, independent of the periodic scan.
	 *
	 * @throws IOException on a transport failure
	 */
	public ObjectNode probeRoot(String address) throws IOException
	{
		subsystem.probe(address);
		return discoveryStateJson();
	}

	/**
	 * Pairs a Root previously seen by discovery or {@link #probeRoot}.
	 *
	 * @throws java.util.NoSuchElementException if {@code serverAddress} isn't currently discovered
	 */
	public ObjectNode pairRoot(String serverAddress, String pin)
	{
		subsystem.pairRoot(serverAddress, pin);
		return discoveryStateJson();
	}

	/**
	 * Registers and connects a discovered network printer.
	 *
	 * @throws java.util.NoSuchElementException if the printer isn't currently discovered, or its
	 *         Root isn't currently connected
	 */
	public ObjectNode addNetworkPrinter(String printerId, String serverAddress)
	{
		subsystem.addNetworkPrinter(printerId, serverAddress);
		return discoveryStateJson();
	}

	// -------------------------------------------------------------------------
	// Snapshots
	// -------------------------------------------------------------------------

	/** The registered-printers panel's data. */
	public ArrayNode printersArrayJson()
	{
		return PrinterJson.printersArray(subsystem.registeredPrinters());
	}

	/** The Add Printer modal's data — see {@link PrinterJson#discoveryStateJson}. */
	public ObjectNode discoveryStateJson()
	{
		return PrinterJson.discoveryStateJson(subsystem.discoveredRoots(), subsystem.registeredRoots(),
				subsystem.discoveredPrinters(), subsystem.registeredPrinters(), subsystem.isDiscovering());
	}

	// -------------------------------------------------------------------------
	// Push callbacks
	// -------------------------------------------------------------------------

	/**
	 * Fires on add/remove and on any tracked printer's status change (see
	 * {@link PrinterSubsystem#addPrinterChangeListener}'s own Javadoc), synchronously on whatever
	 * thread the change happened on.
	 */
	private void pushPrinters()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("printers", printersArrayJson());
		stateSink.accept(patch.toString());
	}

	/** Fires on every discovery-snapshot change, including {@link PrinterSubsystem#stopDiscovery()}'s clear. */
	private void pushDiscovery()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("discovery", discoveryStateJson());
		stateSink.accept(patch.toString());
	}
}
