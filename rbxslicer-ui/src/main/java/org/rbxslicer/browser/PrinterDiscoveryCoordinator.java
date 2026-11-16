package org.rbxslicer.browser;

import java.io.IOException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges the Add Printer modal's dialog-scoped discovery session to the JS layer: starting/
 * stopping network discovery, pairing a Root, the manual probe, and adding a discovered or
 * virtual printer. Registered-printer state, the panel's own JSON mapping, and the active-printer
 * selection all moved to {@link PrinterPanelCoordinator} — see that class's own Javadoc. This
 * class only carries a reference to it for {@link #addVirtualPrinter}, whose response embeds the
 * refreshed {@code printers} array as the caller's own confirmation.
 *
 * <h3>App-lifetime vs. dialog-scoped</h3>
 * {@link #start()}/{@link #stop()} run once, for the app's whole lifetime, and just forward to
 * {@link PrinterSubsystem#start()}/{@link PrinterSubsystem#stop()} plus registering this class's
 * own discovery push listener. {@link #startDiscovery()}/{@link #stopDiscovery()} are
 * dialog-scoped: the Add Printer modal starts network discovery on open and stops it on close.
 *
 * <h3>Push</h3>
 * {@link #setStateSink} wires a {@code Consumer<String>} to {@code BrowserPanel#pushStateUpdate}
 * once the browser exists. {@link PrinterSubsystem#addDiscoveryListener} pushes the discovery
 * snapshot (Rule B-6). Before the sink is wired, pushes are silently dropped;
 * {@code CMD_GET_APP_STATE}'s handshake-time hydration (see {@link AppBridge#handleGetAppState})
 * is what covers that gap, not a queue.
 */
@Singleton
public class PrinterDiscoveryCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final PrinterSubsystem subsystem;
	private final PrinterPanelCoordinator panelCoordinator;
	private final PrintingPreferences printingPreferences;

	private final Runnable onDiscoveryChanged = this::pushDiscovery;

	@Inject
	public PrinterDiscoveryCoordinator(PrinterSubsystem subsystem, PrinterPanelCoordinator panelCoordinator,
			PrintingPreferences printingPreferences)
	{
		this.subsystem = subsystem;
		this.panelCoordinator = panelCoordinator;
		this.printingPreferences = printingPreferences;
	}

	// -------------------------------------------------------------------------
	// App lifetime
	// -------------------------------------------------------------------------

	/** Starts {@link PrinterSubsystem} and registers this class's discovery push listener. The one
	 *  caller responsible for starting the subsystem itself — {@link PrinterPanelCoordinator#start()}
	 *  only registers its own listener against it, since exactly one caller must start it. */
	public void start()
	{
		subsystem.addDiscoveryListener(onDiscoveryChanged);
		subsystem.start();
		LOGGER.info("PrinterDiscoveryCoordinator started");
	}

	/** Stops {@link PrinterSubsystem} (which stops any in-progress discovery too). Call on window close. */
	public void stop()
	{
		subsystem.stop();
		subsystem.removeDiscoveryListener(onDiscoveryChanged);
		LOGGER.info("PrinterDiscoveryCoordinator stopped");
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

	/**
	 * Adds and connects an in-process virtual printer. Unlike {@link #addNetworkPrinter}, this
	 * changes no discovery state — the response carries the refreshed {@code printers} array
	 * instead of a {@code DiscoveryState}, purely as the caller's own confirmation; the printers
	 * panel itself updates via {@link PrinterPanelCoordinator}'s own push listener either way.
	 *
	 * @param head print head id, or {@code null}/blank for the model's default
	 * @throws IllegalArgumentException if {@code model} isn't a known printer model, or {@code head}
	 *                                  is unknown or not compatible with it
	 */
	public ObjectNode addVirtualPrinter(String model, String displayName, String head)
	{
		subsystem.addVirtualPrinter(model, displayName, head == null || head.isBlank() ? null : head);
		ObjectNode response = MAPPER.createObjectNode();
		response.set("printers", panelCoordinator.printersArrayJson());
		return response;
	}

	/**
	 * Fits {@code headId} to the active printer, which must be virtual.
	 *
	 * @throws java.util.NoSuchElementException if no printer is active
	 * @throws IllegalArgumentException         if it isn't virtual, or the head is unknown/incompatible
	 */
	public void setVirtualHead(String headId)
	{
		subsystem.setVirtualHead(activeVirtualPrinter(), headId);
	}

	/**
	 * Loads {@code materialId} (or empties the reel when {@code null}) on the active printer, which
	 * must be virtual, applying the {@linkplain PrintingPreferences hardened-head preference}.
	 *
	 * @throws java.util.NoSuchElementException if no printer is active
	 * @throws IllegalArgumentException         if it isn't virtual, the material is unknown, or the
	 *                                          hardened-head rule is violated
	 */
	public void setVirtualReel(int reelNumber, String materialId)
	{
		subsystem.setVirtualReel(activeVirtualPrinter(), reelNumber, materialId,
				printingPreferences.isEnforceHardenedHeadForFilled());
	}

	private RegisteredPrinter activeVirtualPrinter()
	{
		return panelCoordinator.activePrinter()
				.orElseThrow(() -> new java.util.NoSuchElementException("No printer selected"));
	}

	/** The Settings &gt; Print and Prepare page's data: {@code { enforceHardenedHeadForFilled, safetyFeaturesEnabled } }. */
	public ObjectNode printingPreferencesJson()
	{
		return MAPPER.createObjectNode()
				.put("enforceHardenedHeadForFilled", printingPreferences.isEnforceHardenedHeadForFilled())
				.put("safetyFeaturesEnabled", printingPreferences.isSafetyFeaturesEnabled());
	}

	/** Persists whether a filled material requires a hardened print head. */
	public void setEnforceHardenedHeadForFilled(boolean enforce)
	{
		printingPreferences.setEnforceHardenedHeadForFilled(enforce);
	}

	/** Persists whether safety features are enabled when macros are resolved. */
	public void setSafetyFeaturesEnabled(boolean enabled)
	{
		printingPreferences.setSafetyFeaturesEnabled(enabled);
	}

	// -------------------------------------------------------------------------
	// Snapshots
	// -------------------------------------------------------------------------

	/** The Add Printer modal's virtual-printer model dropdown — static for the app's lifetime. */
	public ArrayNode printerModelsJson()
	{
		return PrinterJson.printerModelsArray(subsystem.printerModels());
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

	/** Fires on every discovery-snapshot change, including {@link PrinterSubsystem#stopDiscovery()}'s clear. */
	private void pushDiscovery()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("discovery", discoveryStateJson());
		push(patch.toString());
	}
}
