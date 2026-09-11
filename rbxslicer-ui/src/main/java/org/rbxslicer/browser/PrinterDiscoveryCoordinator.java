package org.rbxslicer.browser;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.settings.SettingsStore;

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
 * <h3>Active printer</h3>
 * {@link #activePrinterId()}/{@link #selectPrinter} own the printers panel's selection —
 * persisted via {@link SettingsStore} (Rule P-1). {@link #activePrinterId()} self-heals on every
 * read: if the stored id no longer names a tracked printer (nothing selected yet, or the selected
 * printer was ejected), it falls back to the first tracked printer, persists that, and notifies
 * {@link #addActivePrinterListener}'s subscribers — {@code ProjectCoordinator} is the one real
 * subscriber, keeping the active printer's project list in sync without this class knowing
 * anything about projects.
 *
 * <h3>Threading</h3>
 * Callback registration (this class's own methods) always runs on {@code AppBridge}'s
 * {@code printer-io} thread, so no synchronization is needed here beyond what
 * {@link PrinterSubsystem} already does internally. The few methods below that read-then-write
 * {@link #activePrinterId} are {@code synchronized} against each other for the same reason
 * {@link PrinterSubsystem#probe} is — a concurrent printer-set change reconciling the active id
 * must not race an explicit {@link #selectPrinter} call.
 */
@Singleton
public class PrinterDiscoveryCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final PrinterSubsystem subsystem;
	private final SettingsStore settingsStore;

	/** Pushes a JSON state patch to the JS layer. No-op until {@link #setStateSink} is called. */
	private volatile Consumer<String> stateSink = json -> {};

	private final Runnable onPrinterManagerChanged = this::pushPrinters;
	private final Runnable onDiscoveryChanged = this::pushDiscovery;

	private final List<Runnable> activePrinterListeners = new CopyOnWriteArrayList<>();

	/** The panel's current selection — {@code null} means nothing is tracked yet. Guarded by this
	 *  instance's monitor; see class Javadoc. */
	private String activePrinterId;

	/** One {@link PrinterState} listener per tracked printer, so {@link #pushPrinters} picks up
	 *  live status (Part 2's {@code busy}/{@code idle}) without polling — see
	 *  {@link #reconcileStateListeners}. Keyed by identity ({@code RegisteredPrinter} has no
	 *  {@code equals}/{@code hashCode} override, same reasoning {@code ProjectManager}'s own
	 *  identity-keyed live-project map uses). Guarded by this instance's monitor. */
	private final Map<RegisteredPrinter, Consumer<PrinterState>> stateListeners = new IdentityHashMap<>();

	/** The last {@code printers} JSON actually pushed — {@link #pushPrinters} pushes only when this
	 *  differs, since {@code PrinterStatePollService} ticks every connected printer roughly once a
	 *  second and most ticks change nothing {@link PrinterJson} serializes (a degree of temperature
	 *  drift, say). Guarded by this instance's monitor. */
	private String lastPrintersJson;

	@Inject
	public PrinterDiscoveryCoordinator(PrinterSubsystem subsystem, SettingsStore settingsStore)
	{
		this.subsystem = subsystem;
		this.settingsStore = settingsStore;
		this.activePrinterId = settingsStore.getActivePrinterId();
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
	public synchronized void stop()
	{
		subsystem.stop();
		subsystem.removePrinterChangeListener(onPrinterManagerChanged);
		subsystem.removeDiscoveryListener(onDiscoveryChanged);
		for (Map.Entry<RegisteredPrinter, Consumer<PrinterState>> entry : stateListeners.entrySet())
			entry.getKey().removeStateListener(entry.getValue());
		stateListeners.clear();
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

	/**
	 * Adds and connects an in-process virtual printer. Unlike {@link #addNetworkPrinter}, this
	 * changes no discovery state — the response carries the refreshed {@code printers} array
	 * instead of a {@code DiscoveryState}, purely as the caller's own confirmation; the printers
	 * panel itself updates via the existing {@link #pushPrinters} listener either way.
	 *
	 * @throws IllegalArgumentException if {@code model} isn't a known printer model
	 */
	public ObjectNode addVirtualPrinter(String model, String displayName)
	{
		subsystem.addVirtualPrinter(model, displayName);
		ObjectNode response = MAPPER.createObjectNode();
		response.set("printers", printersArrayJson());
		return response;
	}

	// -------------------------------------------------------------------------
	// Removal ("eject")
	// -------------------------------------------------------------------------

	/**
	 * Removes a tracked printer entirely — see {@link PrinterSubsystem#removePrinter}. The
	 * printers panel itself updates via the existing {@link #pushPrinters} listener, same as every
	 * other printer-set change; this response is only the caller's own confirmation.
	 *
	 * @throws NoSuchElementException  if {@code identity} isn't currently tracked
	 * @throws IllegalArgumentException if the printer is USB (see {@link PrinterSubsystem#removePrinter})
	 */
	public ObjectNode removePrinter(String identity)
	{
		RegisteredPrinter printer = findByIdentity(identity)
				.orElseThrow(() -> new NoSuchElementException("Unknown printer: " + identity));
		subsystem.removePrinter(printer);
		ObjectNode response = MAPPER.createObjectNode();
		response.set("printers", printersArrayJson());
		return response;
	}

	// -------------------------------------------------------------------------
	// Active printer
	// -------------------------------------------------------------------------

	/**
	 * @return the printers panel's current selection, reconciled first (see class Javadoc) — never
	 *         a stale id, but may be {@code null} if nothing is tracked
	 */
	public synchronized String activePrinterId()
	{
		reconcileActivePrinter();
		return activePrinterId;
	}

	/** @return the selected printer, resolved and reconciled the same way as {@link #activePrinterId()} */
	public synchronized Optional<RegisteredPrinter> activePrinter()
	{
		reconcileActivePrinter();
		return findByIdentity(activePrinterId);
	}

	/**
	 * Selects a printer in the panel.
	 *
	 * @throws NoSuchElementException if {@code identity} isn't currently tracked
	 */
	public synchronized void selectPrinter(String identity)
	{
		if (findByIdentity(identity).isEmpty())
			throw new NoSuchElementException("Unknown printer: " + identity);
		setActivePrinterIdInternal(identity);
	}

	/**
	 * Registers a listener notified whenever {@link #activePrinterId} actually changes — by
	 * {@link #selectPrinter} or by {@link #reconcileActivePrinter}'s own fallback. Called
	 * synchronously on whatever thread the change happened on, same convention as
	 * {@link PrinterSubsystem#addPrinterChangeListener}.
	 */
	public void addActivePrinterListener(Runnable listener)
	{
		activePrinterListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addActivePrinterListener}. */
	public void removeActivePrinterListener(Runnable listener)
	{
		activePrinterListeners.remove(listener);
	}

	/**
	 * Falls back to the first tracked printer if {@link #activePrinterId} no longer names one
	 * (nothing selected yet, or the selected printer was ejected/disconnected-and-forgotten).
	 * Callers already hold this instance's monitor (reentrant — see class Javadoc).
	 */
	private void reconcileActivePrinter()
	{
		if (activePrinterId != null && findByIdentity(activePrinterId).isPresent())
			return;

		List<RegisteredPrinter> printers = subsystem.registeredPrinters();
		setActivePrinterIdInternal(printers.isEmpty() ? null : printers.get(0).getIdentity());
	}

	private void setActivePrinterIdInternal(String identity)
	{
		if (Objects.equals(activePrinterId, identity))
			return;

		activePrinterId = identity;
		settingsStore.setActivePrinterId(identity);
		for (Runnable listener : activePrinterListeners)
			listener.run();
	}

	private Optional<RegisteredPrinter> findByIdentity(String identity)
	{
		return subsystem.registeredPrinters().stream()
				.filter(p -> p.getIdentity().equals(identity))
				.findFirst();
	}

	// -------------------------------------------------------------------------
	// Snapshots
	// -------------------------------------------------------------------------

	/** The registered-printers panel's data. */
	public ArrayNode printersArrayJson()
	{
		return PrinterJson.printersArray(subsystem.registeredPrinters());
	}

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

	/**
	 * Fires on add/remove, on any tracked printer's connection status change (see
	 * {@link PrinterSubsystem#addPrinterChangeListener}'s own Javadoc), and on any tracked
	 * printer's live {@link PrinterState} change (see {@link #reconcileStateListeners}) —
	 * synchronously on whatever thread the change happened on. Also reconciles the active
	 * selection ({@link #reconcileActivePrinter}), so an ejected printer that happened to be
	 * selected is never left dangling. Skips the push if the serialized {@code printers} array is
	 * byte-identical to the last one sent (see {@link #lastPrintersJson}).
	 */
	private synchronized void pushPrinters()
	{
		reconcileActivePrinter();
		reconcileStateListeners();

		ArrayNode printers = printersArrayJson();
		String printersJson = printers.toString();
		if (printersJson.equals(lastPrintersJson))
			return;
		lastPrintersJson = printersJson;

		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("printers", printers);
		patch.put("activePrinterId", activePrinterId);
		stateSink.accept(patch.toString());
	}

	/**
	 * Attaches a {@link PrinterState} listener to every currently-tracked printer that doesn't
	 * already have one, and detaches any listener whose printer is no longer tracked. Called from
	 * {@link #pushPrinters}, so it runs on every printer-set change, not on a timer.
	 */
	private void reconcileStateListeners()
	{
		List<RegisteredPrinter> current = subsystem.registeredPrinters();

		Iterator<Map.Entry<RegisteredPrinter, Consumer<PrinterState>>> it = stateListeners.entrySet().iterator();
		while (it.hasNext())
		{
			Map.Entry<RegisteredPrinter, Consumer<PrinterState>> entry = it.next();
			if (!current.contains(entry.getKey()))
			{
				entry.getKey().removeStateListener(entry.getValue());
				it.remove();
			}
		}

		for (RegisteredPrinter p : current)
		{
			if (!stateListeners.containsKey(p))
			{
				Consumer<PrinterState> listener = state -> pushPrinters();
				p.addStateListener(listener);
				stateListeners.put(p, listener);
			}
		}
	}

	/** Fires on every discovery-snapshot change, including {@link PrinterSubsystem#stopDiscovery()}'s clear. */
	private void pushDiscovery()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("discovery", discoveryStateJson());
		stateSink.accept(patch.toString());
	}
}
