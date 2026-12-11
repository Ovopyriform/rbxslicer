package org.rbxslicer.printer.manager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.direct.UsbPrinterMonitor;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;
import org.rbxslicer.printer.virtual.VirtualPrinterConnection;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Manages the set of connected Robox printers.
 *
 * <h3>USB printers</h3>
 * Auto-connected: subscribes to {@link UsbPrinterMonitor} and connects any newly-discovered USB
 * printer automatically. Run {@link #start()} (on the JavaFX Application Thread) to begin monitoring.
 *
 * <h3>Network printers</h3>
 * User-initiated: call {@link #connectNetwork(DiscoveredPrinter, RegisteredServer)} when the user selects a printer
 * from the detection UI. The manager does not own or subscribe to
 * {@link org.rbxslicer.printer.network.NetworkPrinterDiscoveryService}; that service runs only
 * while the detection UI is open and its lifecycle is managed externally.
 *
 * <h3>Disconnection</h3>
 * When a printer goes offline (USB unplug, network loss), it remains in
 * {@link #getRegisteredPrinters()} with status {@link ConnectionStatus#DISCONNECTED}.
 * USB printers auto-reconnect when they reappear; network printers require the user to reconnect.
 *
 * <h3>Port contention</h3>
 * {@link UsbPrinterMonitor} skips ports already in its cache. A USB port held open by this
 * manager was cached during the monitor's initial probe, so the monitor will never attempt
 * to re-probe it while it is held. On unplug the monitor evicts the port, the manager closes
 * the dead serial port, and on replug the monitor re-probes and the manager reconnects.
 *
 * <h3>Threading</h3>
 * Collection and status mutations happen on the injected event-dispatch thread. State-poll results,
 * including liveness failures (see {@link PrinterStatePollService}'s own class Javadoc — there is no
 * separate heartbeat service), arrive via {@link PrinterStatePollService}'s callbacks, dispatched
 * onto that thread. All blocking I/O to a printer
 * ({@link IPrinterConnection#open()}, {@code close()}, {@code isAlive()}, {@code send()}) runs on
 * that printer's own {@link PrinterCommsChannel} — a single dedicated thread per tracked printer,
 * so no two exchanges to the same printer can ever interleave on the wire. Results are marshalled
 * back via an injectable dispatcher (defaults to a single-thread daemon executor).
 * The tracked-printer map itself is guarded by the instance monitor (all mutators are
 * {@code synchronized}) so background threads can safely snapshot it for poll ticks and
 * {@link #stop()} without waiting for the FX thread.
 *
 * <h3>DI</h3>
 * {@code @Singleton}, with {@code @Inject} on the 6-arg production constructor below — see
 * {@link PrinterInjectFactory} for how its collaborators are wired.
 */
@Singleton
public class PrinterManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final UsbPrinterMonitor usbMonitor;
	private final PrinterConnectionFactory factory;
	private final PrinterDefinitionLibrary definitions;
	private final PrintHeadLibraryManager printHeads;

	/**
	 * Resolves a VIRTUAL printer's persisted reel material ids back to {@link RbxMaterial} on
	 * {@link #restore}. {@code null} disables VIRTUAL restore (persisted virtual printers are
	 * skipped) — see {@link #restoreVirtual}.
	 */
	private final MaterialLibraryManager materials;
	private final ReelMaterialSync reelMaterialSync;

	/**
	 * Persists the tracked printer set after each membership-changing mutation.
	 * {@code null} disables persistence entirely.
	 */
	private final RegisteredPrinterStore printerStore;

	/** Builds the serializing comms channel for a newly-created printer's connection. */
	private final BiFunction<String, IPrinterConnection, PrinterCommsChannel> channelFactory;

	/** {@link Executor} view of the injected event dispatcher, for {@code whenCompleteAsync} chaining. */
	private final Executor fxExecutor;

	/**
	 * {@code null} only in the package-visible test constructor, which drives liveness failures
	 * by calling {@link #onLivenessFailure(List)} directly.
	 */
	private final PrinterStatePollService statePollService;

	/**
	 * Identity of the printers panel's active printer, or {@code null} if none — read by
	 * {@link #statePollService} each tick to bias polling toward it (see {@link PrinterPollPolicy}).
	 * Deliberately tolerant of an identity that isn't (yet) tracked, so a value restored before
	 * {@link #restore} has run is harmless. Fires no listeners — the UI layer (e.g.
	 * {@code PrinterPanelCoordinator}) owns its own selection notifications.
	 */
	private volatile String activePrinterId;

	/** {@code true} only inside {@link #restore}; suppresses {@link #fireChange()} until the whole set is tracked. */
	private volatile boolean restoring;

	/**
	 * Printers keyed by identity for O(1) dedup. Mutated only from public/package methods, which
	 * are all {@code synchronized} on {@code this}; background-thread reads (poll-tick
	 * snapshot, {@link #stop()} snapshot) take the same lock. Guarded by the instance monitor, not by
	 * FX thread confinement — do not add an unsynchronized read or write.
	 * Not exposed — callers use {@link #registeredPrinters}.
	 */
	private final Map<String, RegisteredPrinter> byIdentity = new HashMap<>();

	private final CopyOnWriteArrayList<RegisteredPrinter> registeredPrinters = new CopyOnWriteArrayList<>();

	private final List<RegisteredPrinter> registeredPrintersReadOnly =
			Collections.unmodifiableList(registeredPrinters);

	/** Listeners notified whenever the tracked set or any member's status changes. */
	private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

	/** Notified when a reel EEPROM read added a material to the library — see {@link ReelMaterialSync}. */
	private final List<Consumer<ReelMaterialEvent>> reelMaterialListeners = new CopyOnWriteArrayList<>();

	/**
	 * Shared across every tracked printer so {@link #removeFromRegistered} can remove the exact
	 * listener instance {@link #addToRegistered} registered — mirrors the JavaFX
	 * {@code ObservableList} extractor's "re-fire on member property change" semantics.
	 */
	private final Consumer<ConnectionStatus> onPrinterStatusChanged = status -> fireChange();

	/**
	 * Same sharing rationale as {@link #onPrinterStatusChanged}, for {@link RegisteredPrinter}'s
	 * non-status change signal (info/definition/identity — see {@link RegisteredPrinter#addInfoListener}).
	 * Without this, a handle rebind or an identity re-key that doesn't also flip
	 * {@link ConnectionStatus} would never reach {@link #changeListeners}, so a host's push (e.g.
	 * {@code PrinterPanelCoordinator}) would silently miss it.
	 */
	private final Runnable onPrinterInfoChanged = this::fireChange;

	/** Re-persists the tracked set when a printer's loaded head/reels change — see {@link RegisteredPrinter#addLoadedListener}. */
	private final Runnable onPrinterLoadedChanged = this::persistPrintersLocked;

	// -------------------------------------------------------------------------
	// Construction
	// -------------------------------------------------------------------------

	/**
	 * Convenience production constructor with persistence disabled — see
	 * {@link #PrinterManager(UsbPrinterMonitor, PrinterConnectionFactory, PrinterDefinitionLibrary,
	 * PrintHeadLibraryManager, MaterialLibraryManager, RegisteredPrinterStore)}.
	 *
	 * @param usbMonitor  lifecycle-of-app USB monitor; {@link #start()} starts it
	 * @param factory     creates {@link IPrinterConnection} instances from discovered printers
	 * @param definitions resolves each printer's hardware definition from its model code
	 * @param printHeads  resolves a head's type code to its {@code RbxPrintHead} definition
	 */
	public PrinterManager(UsbPrinterMonitor usbMonitor, PrinterConnectionFactory factory,
			PrinterDefinitionLibrary definitions, PrintHeadLibraryManager printHeads)
	{
		this(usbMonitor, factory, definitions, printHeads, (MaterialLibraryManager) null, (RegisteredPrinterStore) null);
	}

	/**
	 * Production constructor. Creates a {@link PrinterStatePollService} backed by the tracked
	 * printer collection, and a channel factory that gives each printer its own dedicated daemon
	 * comms thread.
	 *
	 * @param usbMonitor  lifecycle-of-app USB monitor; {@link #start()} starts it
	 * @param factory     creates {@link IPrinterConnection} instances from discovered printers
	 * @param definitions resolves each printer's hardware definition from its model code
	 * @param printHeads  resolves a head's type code to its {@code RbxPrintHead} definition
	 * @param materials   resolves a VIRTUAL printer's persisted reel material ids on
	 *                    {@link #restore}; {@code null} disables VIRTUAL restore
	 * @param printerStore persists the tracked printer set; {@code null} disables persistence
	 */
	@Inject
	public PrinterManager(UsbPrinterMonitor usbMonitor, PrinterConnectionFactory factory,
			PrinterDefinitionLibrary definitions, PrintHeadLibraryManager printHeads,
			MaterialLibraryManager materials, RegisteredPrinterStore printerStore)
	{
		this(usbMonitor, factory, definitions, printHeads, materials, printerStore,
				(identity, conn) -> new PrinterCommsChannel(conn, Executors.newSingleThreadExecutor(r ->
				{
					Thread t = new Thread(r, "printer-comms-" + identity);
					t.setDaemon(true);
					return t;
				})),
				defaultEventDispatcher(),
				null /* statePollService set below after field init */);
	}

	/**
	 * Test constructor with persistence disabled — see the 8-arg package constructor below.
	 * Inline channel factory + dispatcher → synchronous, no JavaFX runtime required. Liveness
	 * failures are driven externally via {@link #onLivenessFailure(List)}.
	 */
	PrinterManager(
			UsbPrinterMonitor usbMonitor,
			PrinterConnectionFactory factory,
			PrinterDefinitionLibrary definitions,
			PrintHeadLibraryManager printHeads,
			BiFunction<String, IPrinterConnection, PrinterCommsChannel> channelFactory,
			Consumer<Runnable> fxDispatcher)
	{
		this(usbMonitor, factory, definitions, printHeads, channelFactory, fxDispatcher, null, null);
	}

	/**
	 * Test constructor. Inline channel factory + dispatcher → synchronous, no JavaFX runtime
	 * required. Liveness failures are driven externally via {@link #onLivenessFailure(List)}.
	 */
	PrinterManager(
			UsbPrinterMonitor usbMonitor,
			PrinterConnectionFactory factory,
			PrinterDefinitionLibrary definitions,
			PrintHeadLibraryManager printHeads,
			BiFunction<String, IPrinterConnection, PrinterCommsChannel> channelFactory,
			Consumer<Runnable> fxDispatcher,
			MaterialLibraryManager materials,
			RegisteredPrinterStore printerStore)
	{
		this.usbMonitor = usbMonitor;
		this.factory = factory;
		this.definitions = definitions;
		this.printHeads = printHeads;
		this.materials = materials;
		this.reelMaterialSync = new ReelMaterialSync(materials);
		this.printerStore = printerStore;
		this.channelFactory = channelFactory;
		this.fxExecutor = fxDispatcher::accept;
		this.statePollService = null;
	}

	private PrinterManager(
			UsbPrinterMonitor usbMonitor,
			PrinterConnectionFactory factory,
			PrinterDefinitionLibrary definitions,
			PrintHeadLibraryManager printHeads,
			MaterialLibraryManager materials,
			RegisteredPrinterStore printerStore,
			BiFunction<String, IPrinterConnection, PrinterCommsChannel> channelFactory,
			Consumer<Runnable> fxDispatcher,
			@SuppressWarnings("unused") Void ignored)
	{
		this.usbMonitor = usbMonitor;
		this.factory = factory;
		this.definitions = definitions;
		this.printHeads = printHeads;
		this.materials = materials;
		this.reelMaterialSync = new ReelMaterialSync(materials);
		this.printerStore = printerStore;
		this.channelFactory = channelFactory;
		this.fxExecutor = fxDispatcher::accept;
		// Supply a thread-safe snapshot of all tracked printers, and the active-printer id, for
		// each poll tick.
		this.statePollService =
				new PrinterStatePollService(this::snapshotPrinters, fxDispatcher, printHeads, this::activePrinterId);
	}

	private synchronized List<RegisteredPrinter> snapshotPrinters()
	{
		return new ArrayList<>(byIdentity.values());
	}

	/**
	 * Default event dispatcher for the production constructor: a single-thread daemon executor,
	 * serializing every collection/status mutation the same way a single JavaFX Application Thread
	 * used to. A GUI host (e.g. {@code rbxslicer-ui}) should inject {@code SwingUtilities::invokeLater}
	 * instead so mutations land on its own event thread.
	 */
	private static Consumer<Runnable> defaultEventDispatcher()
	{
		java.util.concurrent.ExecutorService executor = Executors.newSingleThreadExecutor(r ->
		{
			Thread t = new Thread(r, "printer-manager-events");
			t.setDaemon(true);
			return t;
		});
		return executor::execute;
	}

	// -------------------------------------------------------------------------
	// Lifecycle
	// -------------------------------------------------------------------------

	/**
	 * Start USB monitoring and the state-poll service (which also owns liveness — see
	 * {@link PrinterStatePollService}'s class Javadoc).
	 */
	public void start()
	{
		usbMonitor.setOnResult(this::onUsbDiscovery);
		usbMonitor.start();

		if (statePollService != null)
		{
			statePollService.setOnResult(this::onLivenessFailure);
			statePollService.setOnReelRead(this::onReelRead);
			statePollService.start();
		}

		LOGGER.info("PrinterManager started");
	}

	/**
	 * Stop USB monitoring, cancel the state poll, and close all live connections.
	 */
	public void stop()
	{
		usbMonitor.cancel();

		if (statePollService != null)
			statePollService.cancel();

		List<RegisteredPrinter> snapshot = snapshotPrinters();
		for (RegisteredPrinter p : snapshot)
		{
			PrinterCommsChannel channel = p.getChannel();
			if (channel == null)
				continue; // detached restored network printer — see RegisteredPrinter#channel

			channel.closeAsync()
					.exceptionally(ex ->
					{
						LOGGER.debug("close on stop for {}: {}", p.getIdentity(),
								PrinterCommsChannel.unwrap(ex).getMessage());
						return null;
					})
					.whenComplete((v, ex) -> channel.shutdown());
		}

		LOGGER.info("PrinterManager stopped");
	}

	// -------------------------------------------------------------------------
	// Public API
	// -------------------------------------------------------------------------

	/**
	 * All tracked printers (connected and disconnected).
	 *
	 * @return unmodifiable live view; mutations are driven by the manager
	 */
	public List<RegisteredPrinter> getRegisteredPrinters()
	{
		return registeredPrintersReadOnly;
	}

	/**
	 * All printer hardware definitions available to present a virtual printer as — the model
	 * choices for {@link #connectVirtual(String, String)}.
	 *
	 * @return the bundled set from {@link PrinterDefinitionLibrary}
	 */
	public List<RbxPrinter> getPrinterDefinitions()
	{
		return definitions.getAll();
	}

	/**
	 * Registers a listener notified whenever the tracked set changes (add/remove) or any tracked
	 * printer's status changes — mirrors the change signal a JavaFX {@code ObservableList} extractor
	 * would have fired. A listener that throws is logged and skipped (see {@link #fireChange()}) —
	 * it never aborts the mutation in progress.
	 *
	 * @param listener called synchronously on whatever thread the change happened on
	 */
	public void addChangeListener(Runnable listener)
	{
		changeListeners.add(listener);
	}

	/**
	 * Registers a listener notified when reading a reel's EEPROM added a material to the library:
	 * a new user material for an unknown id, or an override of a bundled default whose values the
	 * reel changed. Called on the event dispatcher; a throwing listener is logged and skipped.
	 */
	public void addReelMaterialListener(Consumer<ReelMaterialEvent> listener)
	{
		reelMaterialListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addReelMaterialListener}. */
	public void removeReelMaterialListener(Consumer<ReelMaterialEvent> listener)
	{
		reelMaterialListeners.remove(listener);
	}

	/** Runs on the event dispatcher — {@code MaterialLibraryManager} is single-writer. */
	void onReelRead(RegisteredPrinter printer, int reelNumber, ReelEEPROMDataResponse eeprom)
	{
		reelMaterialSync.reconcile(printer.getIdentity(), reelNumber, eeprom).ifPresent(event ->
		{
			for (Consumer<ReelMaterialEvent> listener : reelMaterialListeners)
			{
				try
				{
					listener.accept(event);
				}
				catch (RuntimeException ex)
				{
					LOGGER.warn("Reel material listener threw", ex);
				}
			}
		});
	}

	/** Removes a listener registered via {@link #addChangeListener}. */
	public void removeChangeListener(Runnable listener)
	{
		changeListeners.remove(listener);
	}

	/**
	 * {@link #fireChange()} runs from inside {@link #addToRegistered}/{@link #removeFromRegistered},
	 * which themselves run mid-mutation (e.g. {@link #forgetNetwork}/{@link #forgetVirtual} still
	 * have {@code submitClose}/{@code persistPrinters} to do afterwards) — a throwing listener is
	 * caught and logged here so a host bug can't silently skip that remaining work.
	 */
	/** Tells change listeners something a printer's summary derives from changed outside its own status (e.g. its Root's network stability). */
	void notifyChanged()
	{
		fireChange();
	}

	private void fireChange()
	{
		if (restoring)
			return;

		for (Runnable listener : changeListeners)
		{
			try
			{
				listener.run();
			}
			catch (RuntimeException e)
			{
				LOGGER.error("Printer change listener threw - continuing", e);
			}
		}
	}

	/** Adds {@code p} to the tracked collection and wires status/info-change → {@link #fireChange()}. */
	private void addToRegistered(RegisteredPrinter p)
	{
		registeredPrinters.add(p);
		p.addStatusListener(onPrinterStatusChanged);
		p.addInfoListener(onPrinterInfoChanged);
		p.addLoadedListener(onPrinterLoadedChanged);
		fireChange();
	}

	/** Removes {@code p} from the tracked collection and unwires its status/info-change listeners. */
	private void removeFromRegistered(RegisteredPrinter p)
	{
		registeredPrinters.remove(p);
		p.removeStatusListener(onPrinterStatusChanged);
		p.removeInfoListener(onPrinterInfoChanged);
		p.removeLoadedListener(onPrinterLoadedChanged);
		fireChange();
	}

	/**
	 * Restores printers persisted by a previous session (see {@link RegisteredPrinterStore}), each
	 * as a {@link ConnectionStatus#DISCONNECTED} entry. Call once, before {@link #start()}, on the
	 * JavaFX Application Thread.
	 *
	 * <ul>
	 *   <li>USB — rebuilt with a real, not-yet-opened connection; the USB monitor's initial
	 *       {@link #onUsbDiscovery} scan (run on {@code start()}) reconnects it if the printer is
	 *       still plugged in.</li>
	 *   <li>VIRTUAL — reconnected immediately via {@link #connectVirtual(VirtualPrinterConfig)} —
	 *       no real hardware is involved, so there is nothing to wait for. Skipped if a head/reel
	 *       material id no longer resolves against the current library, or if no
	 *       {@link MaterialLibraryManager} was injected.</li>
	 *   <li>NETWORK — restored detached (no connection can be built without a live Root); adopted by
	 *       {@link #reconnectPrintersFromServer} once its owning Root reconnects.</li>
	 * </ul>
	 *
	 * @param persisted printers loaded from the injected {@link RegisteredPrinterStore}
	 */
	public synchronized void restore(List<PersistedPrinter> persisted)
	{
		// Listeners fire once, after the whole set is tracked. Per-printer events would let a host
		// reconcile its selection against a half-restored set and drop a not-yet-restored active printer.
		restoring = true;
		try
		{
			for (PersistedPrinter pp : persisted)
			{
				switch (pp.getType())
				{
					case USB -> restoreUsb(pp);
					case NETWORK -> restoreNetwork(pp);
					case VIRTUAL -> restoreVirtual(pp);
				}
			}
		}
		finally
		{
			restoring = false;
		}
		fireChange();
	}

	private void restoreUsb(PersistedPrinter pp)
	{
		DiscoveredPrinter dp = pp.getDiscovered();
		String id = identityFor(dp);
		if (byIdentity.containsKey(id))
			return;

		RegisteredPrinter tracked = new RegisteredPrinter(id, dp, channelFactory.apply(id, factory.create(dp)),
				resolveDefinition(dp));
		restoreLoaded(tracked, pp);
		byIdentity.put(id, tracked);
		addToRegistered(tracked);
		LOGGER.info("Restored USB printer (disconnected): {}", id);
	}

	private void restoreNetwork(PersistedPrinter pp)
	{
		DiscoveredPrinter dp = pp.getDiscovered();
		String id = identityFor(dp);
		if (byIdentity.containsKey(id))
			return;

		RegisteredPrinter tracked = new RegisteredPrinter(id, dp, resolveDefinition(dp), ConnectionType.NETWORK,
				pp.getOwningServerIdentity());
		restoreLoaded(tracked, pp);
		byIdentity.put(id, tracked);
		addToRegistered(tracked);
		LOGGER.info("Restored network printer (detached, awaiting Root {}): {}",
				pp.getOwningServerIdentity(), id);
	}

	/**
	 * Seeds {@code tracked} with the head and reels {@code pp} remembers, so the printer shows and
	 * can slice for them while offline. The head is re-resolved against the print head library and
	 * the printer's compatible-heads list (neither is persisted); one that no longer resolves is
	 * still kept by type code, just without a definition, same as a live poll would.
	 */
	private void restoreLoaded(RegisteredPrinter tracked, PersistedPrinter pp)
	{
		String typeCode = pp.getLoadedHeadTypeCode();
		HeadState head = HeadState.ABSENT;
		if (typeCode != null && !typeCode.isBlank())
		{
			boolean compatible = tracked.getDefinition()
					.map(def -> def.getCompatibleHeads().contains(typeCode))
					.orElse(false);
			String uniqueId = pp.getLoadedHeadUniqueId() == null ? "" : pp.getLoadedHeadUniqueId();
			head = new HeadState(EEPROMState.PROGRAMMED, typeCode, uniqueId, compatible,
					printHeads.findById(typeCode).orElse(null));
		}
		ReelState reel0 = pp.getLoadedReel0() != null ? pp.getLoadedReel0() : ReelState.absent(0);
		ReelState reel1 = pp.getLoadedReel1() != null ? pp.getLoadedReel1() : ReelState.absent(1);
		tracked.restoreLoaded(head, reel0, reel1);
	}

	/**
	 * Rebuilds the {@link VirtualPrinterConfig} from {@code pp} and reconnects via
	 * {@link #connectVirtual(VirtualPrinterConfig)}, reusing its add/reconnect logic verbatim rather
	 * than duplicating it.
	 * As a side effect this calls {@link #persistPrinters()} once per restored virtual printer —
	 * harmless (idempotent) but slightly redundant during a multi-printer load; not worth a
	 * suppress-during-restore flag for what is normally a handful of entries.
	 */
	private void restoreVirtual(PersistedPrinter pp)
	{
		if (materials == null)
		{
			LOGGER.warn("Skipping restore of virtual printer {} - no MaterialLibraryManager injected",
					pp.getVirtualSerialNumber());
			return;
		}

		RbxPrintHead head = resolveOptional(pp.getVirtualHeadId(), printHeads::findById);
		RbxMaterial reel0 = resolveOptional(pp.getVirtualReel0Id(), materials::findById);
		RbxMaterial reel1 = resolveOptional(pp.getVirtualReel1Id(), materials::findById);

		VirtualPrinterConfig config = new VirtualPrinterConfig(pp.getVirtualModel(), pp.getVirtualSerialNumber(),
				pp.getVirtualFriendlyName(), pp.getVirtualColourHex(), head, reel0, reel1);
		connectVirtual(config);
	}

	private static <T> T resolveOptional(String id, Function<String, Optional<T>> lookup)
	{
		return (id == null || id.isBlank()) ? null : lookup.apply(id).orElse(null);
	}

	/**
	 * Snapshots the tracked printer set and hands it to {@link #printerStore}; a no-op if none was
	 * injected. Called at the end of every mutator that adds, removes, or (for NETWORK) finalizes
	 * the identity of a tracked printer — not on status-only transitions (liveness, disconnect).
	 *
	 * <p>A NETWORK entry whose identity still equals its {@code DiscoveredPrinter}'s {@code printerID}
	 * was never {@link #reidentify re-identified} — its serial is still the discovery-time Root
	 * connection handle, which is only valid for the Root session that minted it. Persisting it would
	 * restore a dead handle next session (see {@link #restoreNetwork}); skipping it is strictly
	 * better, since the next scan rediscovers the same physical printer under its (then-)live handle.
	 */
	private synchronized void persistPrintersLocked()
	{
		persistPrinters();
	}

	private void persistPrinters()
	{
		if (printerStore == null)
			return;

		List<PersistedPrinter> snapshot = new ArrayList<>();
		for (RegisteredPrinter p : byIdentity.values())
		{
			switch (p.getType())
			{
				case USB -> snapshot.add(PersistedPrinter.forUsb(p.getDiscoveredPrinter(), p.getState()));
				case NETWORK ->
				{
					if (isProvisionalNetwork(p))
					{
						LOGGER.debug("Not persisting network printer {} - never re-identified "
								+ "(still keyed by its discovery-time session handle)", p.getIdentity());
						break;
					}
					RegisteredServer via = p.getConnectedVia();
					String owningId = via != null ? via.getIdentity() : p.getPendingServerIdentity();
					snapshot.add(PersistedPrinter.forNetwork(p.getDiscoveredPrinter(), owningId, p.getState()));
				}
				case VIRTUAL ->
				{
					VirtualPrinterConfig cfg = p.getVirtualConfig();
					if (cfg != null)
						snapshot.add(PersistedPrinter.forVirtual(cfg));
				}
			}
		}
		printerStore.save(snapshot);
	}

	/**
	 * User-initiated: connect a network printer that was found by
	 * {@link org.rbxslicer.printer.network.NetworkPrinterDiscoveryService}.
	 *
	 * <p>If this printer (matched by serial number) is not yet tracked, it is added with
	 * status {@link ConnectionStatus#CONNECTING}. If it is already tracked and
	 * {@link ConnectionStatus#DISCONNECTED} or {@link ConnectionStatus#ERROR}, a reconnect is
	 * attempted. If already {@link ConnectionStatus#CONNECTED} or
	 * {@link ConnectionStatus#CONNECTING}, this call is a no-op.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param dp           a network printer from the detection UI
	 * @param connectedVia the Root server this printer is reachable via; stored for cascade
	 *                     disconnect/forget when the Root goes offline
	 */
	public synchronized void connectNetwork(DiscoveredPrinter dp, RegisteredServer connectedVia)
	{
		String id = identityFor(dp);
		RegisteredPrinter tracked = byIdentity.get(id);
		if (tracked == null)
			tracked = findNetworkPrinter(dp.getPrinterID(), dp.getServerAddress());

		if (tracked == null)
		{
			tracked = new RegisteredPrinter(id, dp, channelFactory.apply(id, factory.create(dp, connectedVia)),
					resolveDefinition(dp), connectedVia);
			tracked.setStatus(ConnectionStatus.CONNECTING);
			byIdentity.put(id, tracked);
			addToRegistered(tracked);
			LOGGER.info("Network printer added: {}", id);
			submitConnect(tracked);
		}
		else
		{
			ConnectionStatus s = tracked.getStatus();
			if (s == ConnectionStatus.DISCONNECTED || s == ConnectionStatus.ERROR)
			{
				// bindAndConnect (not a plain updateInfo/submitConnect) because dp's handle may have
				// moved since this entry was tracked — same reasoning as reconnectPrintersFromServer;
				// it rebuilds the channel only if the handle actually differs (or none exists yet).
				LOGGER.info("Network printer reconnect requested: {}", id);
				bindAndConnect(tracked, dp, connectedVia);
			}
			else
			{
				LOGGER.debug("connectNetwork called for {} but status is {} - ignoring", id, s);
			}
		}
		persistPrinters();
	}

	/** Display colour minted virtual printers present as — not brand orange, see class Javadoc's
	 *  DI note; the design system rations {@code --brand} to four specific uses and this isn't one. */
	private static final String VIRTUAL_PRINTER_COLOUR_HEX = "6B7280";

	/**
	 * Add and connect a virtual printer of {@code modelId}, minting a fresh identity and defaulting
	 * to the model's first compatible print head with both reels empty. A convenience wrapper around
	 * {@link #connectVirtual(VirtualPrinterConfig)} for callers (e.g. a UI "add virtual printer" form)
	 * that don't need to choose a head or reel materials themselves.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param modelId     printer model code, e.g. {@code "RBX01"} — matched case-insensitively
	 *                    against {@link PrinterDefinitionLibrary}
	 * @param displayName display name shown in the UI, or blank to fall back to the model's own name
	 * @throws IllegalArgumentException if {@code modelId} isn't in the definition library
	 */
	public synchronized void connectVirtual(String modelId, String displayName)
	{
		connectVirtual(modelId, displayName, null);
	}

	/**
	 * As {@link #connectVirtual(String, String)}, but fitting the print head {@code headId} instead
	 * of the model's first compatible one.
	 *
	 * @param headId print head id, or {@code null}/blank for the model's first compatible head
	 * @throws IllegalArgumentException if {@code modelId} isn't in the definition library, or
	 *                                  {@code headId} is unknown or not compatible with that model
	 * @return the newly tracked printer
	 */
	public synchronized RegisteredPrinter connectVirtual(String modelId, String displayName, String headId)
	{
		RbxPrinter definition = definitions.findByModel(modelId)
				.orElseThrow(() -> new IllegalArgumentException("Unknown printer model: " + modelId));

		RbxPrintHead head;
		if (headId == null || headId.isBlank())
			head = definition.getCompatibleHeads().isEmpty() ? null
					: printHeads.findById(definition.getCompatibleHeads().get(0)).orElse(null);
		else
			head = requireCompatibleHead(definition, headId);

		String friendlyName = (displayName == null || displayName.isBlank()) ? definition.getName() : displayName;

		VirtualPrinterConfig config = new VirtualPrinterConfig(definition.getId(), mintVirtualSerial(),
				friendlyName, VIRTUAL_PRINTER_COLOUR_HEX, head, null, null);
		connectVirtual(config);
		return byIdentity.get(identityFor(toDiscoveredPrinter(config)));
	}

	private RbxPrintHead requireCompatibleHead(RbxPrinter definition, String headId)
	{
		RbxPrintHead head = printHeads.findById(headId)
				.orElseThrow(() -> new IllegalArgumentException("Unknown print head: " + headId));
		if (!definition.getCompatibleHeads().contains(head.getId()))
			throw new IllegalArgumentException(head.getName() + " is not compatible with " + definition.getName());
		return head;
	}

	/** Mints a serial number guaranteed not to collide with any currently tracked printer identity. */
	private String mintVirtualSerial()
	{
		String candidate;
		do
		{
			candidate = "VP" + java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		}
		while (byIdentity.containsKey(candidate));
		return candidate;
	}

	/**
	 * Add and connect a virtual printer — an in-process stand-in with no hardware or network
	 * involved (see {@code org.rbxslicer.printer.virtual}). Unlike a network printer, its identity
	 * and hardware model are fully known from {@code config}, so it reaches
	 * {@link ConnectionStatus#CONNECTED} without a post-connect {@code READ_PRINTER_ID} round trip.
	 *
	 * <p>If a printer with this identity (serial number) is not yet tracked, it is added with
	 * status {@link ConnectionStatus#CONNECTING}. If it is already tracked and
	 * {@link ConnectionStatus#DISCONNECTED} or {@link ConnectionStatus#ERROR}, a reconnect is
	 * attempted. If already {@link ConnectionStatus#CONNECTED} or
	 * {@link ConnectionStatus#CONNECTING}, this call is a no-op.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param config the printer model and reel materials to present as
	 */
	public synchronized void connectVirtual(VirtualPrinterConfig config)
	{
		DiscoveredPrinter dp = toDiscoveredPrinter(config);
		String id = identityFor(dp);
		RegisteredPrinter tracked = byIdentity.get(id);

		if (tracked == null)
		{
			RbxPrinter definition = resolveDefinition(dp);
			tracked = new RegisteredPrinter(id, dp, channelFactory.apply(id, factory.createVirtual(config, definition)),
					definition);
			tracked.setVirtualConfig(config);
			tracked.setStatus(ConnectionStatus.CONNECTING);
			byIdentity.put(id, tracked);
			addToRegistered(tracked);
			LOGGER.info("Virtual printer added: {}", id);
			submitConnect(tracked);
		}
		else
		{
			ConnectionStatus s = tracked.getStatus();
			if (s == ConnectionStatus.DISCONNECTED || s == ConnectionStatus.ERROR)
			{
				tracked.updateInfo(dp);
				tracked.setVirtualConfig(config);
				tracked.setStatus(ConnectionStatus.CONNECTING);
				LOGGER.info("Virtual printer reconnect requested: {}", id);
				submitConnect(tracked);
			}
			else
			{
				LOGGER.debug("connectVirtual called for {} but status is {} - ignoring", id, s);
			}
		}
		persistPrinters();
	}

	/**
	 * Disconnect a tracked printer. The entry is retained in the collection with status
	 * {@link ConnectionStatus#DISCONNECTED}.
	 *
	 * <p>USB printers will auto-reconnect on the next USB discovery scan if still plugged in.
	 * Network printers remain disconnected until the user calls
	 * {@link #connectNetwork(DiscoveredPrinter, RegisteredServer)} again.
	 *
	 * <p>No-op for virtual printers — there is no real connection to drop, and a virtual printer
	 * that goes DISCONNECTED with no way to reconnect would be a dead entry. Use
	 * {@link #forgetVirtual(RegisteredPrinter)} to remove one instead.
	 *
	 * <p>May be called from any thread.
	 *
	 * @param printer a printer returned from {@link #getRegisteredPrinters()}
	 */
	public void disconnect(RegisteredPrinter printer)
	{
		if (printer.getType() == ConnectionType.VIRTUAL)
		{
			LOGGER.debug("Disconnect requested for virtual printer {} - ignoring", printer.getIdentity());
			return;
		}

		LOGGER.info("Disconnect requested for {}", printer.getIdentity());
		submitDisconnect(printer);
	}

	/**
	 * Remove a network printer entirely. Disconnects any live session then removes the entry from
	 * the tracked collection. Calling {@link #connectNetwork(DiscoveredPrinter, RegisteredServer)} with the same
	 * printer later re-adds it as a fresh entry.
	 *
	 * <p>No-op if {@code printer} is not a network printer or is not currently tracked.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param printer a network printer returned from {@link #getRegisteredPrinters()}
	 * @throws IllegalArgumentException if {@code printer} is a USB printer
	 */
	public synchronized void forgetNetwork(RegisteredPrinter printer)
	{
		if (printer.getType() == ConnectionType.USB)
			throw new IllegalArgumentException("forgetNetwork called on a USB printer: " + printer.getIdentity());

		if (!byIdentity.containsKey(printer.getIdentity()))
			return;

		LOGGER.info("Forgetting network printer: {}", printer.getIdentity());
		byIdentity.remove(printer.getIdentity());
		removeFromRegistered(printer);
		submitClose(printer);
		persistPrinters();
	}

	/**
	 * Remove a virtual printer entirely. Closes its (in-process) connection then removes the entry
	 * from the tracked collection. Calling {@link #connectVirtual(VirtualPrinterConfig)} with the same
	 * serial number later re-adds it as a fresh entry.
	 *
	 * <p>No-op if {@code printer} is not currently tracked.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param printer a virtual printer returned from {@link #getRegisteredPrinters()}
	 * @throws IllegalArgumentException if {@code printer} is not a virtual printer
	 */
	public synchronized void forgetVirtual(RegisteredPrinter printer)
	{
		if (printer.getType() != ConnectionType.VIRTUAL)
			throw new IllegalArgumentException("forgetVirtual called on a non-virtual printer: " + printer.getIdentity());

		if (!byIdentity.containsKey(printer.getIdentity()))
			return;

		LOGGER.info("Forgetting virtual printer: {}", printer.getIdentity());
		byIdentity.remove(printer.getIdentity());
		removeFromRegistered(printer);
		submitClose(printer);
		persistPrinters();
	}

	/**
	 * Fits {@code headId} to a virtual printer — the virtual stand-in for swapping a head. The next
	 * poll re-reads the head EEPROM, so the change reaches {@link RegisteredPrinter#getState()} and
	 * is persisted with the rest of the virtual config.
	 *
	 * @param printer a virtual printer returned from {@link #getRegisteredPrinters()}
	 * @param headId  a print head id from the library
	 * @throws IllegalArgumentException if {@code printer} isn't virtual or tracked, or {@code headId}
	 *                                  is unknown or not compatible with the printer's model
	 */
	public synchronized void setVirtualHead(RegisteredPrinter printer, String headId)
	{
		VirtualPrinterConfig config = requireTrackedVirtual(printer);
		RbxPrinter definition = printer.getDefinition()
				.orElseThrow(() -> new IllegalArgumentException("No hardware definition for " + printer.getIdentity()));
		applyVirtualConfig(printer, config.withHead(requireCompatibleHead(definition, headId)));
	}

	/**
	 * Loads (or empties) one reel of a virtual printer.
	 *
	 * @param printer         a virtual printer returned from {@link #getRegisteredPrinters()}
	 * @param reelNumber      0 or 1
	 * @param materialId      a material id from the library, or {@code null} to empty the reel
	 * @param enforceHardened when {@code true}, a {@linkplain RbxMaterial#isFilled() filled}
	 *                        (abrasive) material is refused unless the printer's head is
	 *                        {@linkplain RbxPrintHead#isHardened() hardened}
	 * @throws IllegalArgumentException if {@code printer} isn't virtual or tracked, the material is
	 *                                  unknown, or the hardened-head rule is violated
	 */
	public synchronized void setVirtualReel(RegisteredPrinter printer, int reelNumber, String materialId,
			boolean enforceHardened)
	{
		VirtualPrinterConfig config = requireTrackedVirtual(printer);
		RbxMaterial material = null;
		if (materialId != null)
		{
			material = materials.findById(materialId)
					.orElseThrow(() -> new IllegalArgumentException("Unknown material: " + materialId));
			RbxPrintHead head = config.getHead();
			if (enforceHardened && material.isFilled() && (head == null || !head.isHardened()))
				throw new IllegalArgumentException("Needs a hardened head — "
						+ (head == null ? "no head is fitted" : head.getId() + " is not"));
		}
		applyVirtualConfig(printer, config.withReel(reelNumber, material));
	}

	private VirtualPrinterConfig requireTrackedVirtual(RegisteredPrinter printer)
	{
		if (printer.getType() != ConnectionType.VIRTUAL)
			throw new IllegalArgumentException("Not a virtual printer: " + printer.getIdentity());
		if (byIdentity.get(printer.getIdentity()) != printer)
			throw new IllegalArgumentException("Printer is not tracked: " + printer.getIdentity());
		return printer.getVirtualConfig();
	}

	private void applyVirtualConfig(RegisteredPrinter printer, VirtualPrinterConfig config)
	{
		printer.setVirtualConfig(config);
		// pushes the new state to attachStatePush's listener, so it reaches getState() immediately
		if (printer.getChannel().getConnection() instanceof VirtualPrinterConnection connection)
			connection.updateConfig(config);
		persistPrinters();
		fireChange();
	}

	/**
	 * Reconciles every tracked NETWORK printer owned by {@code server} against
	 * {@code livePrinters} — the Root's own fresh {@code listPrinters} result, which is the
	 * <b>only</b> authority for a printer's current Root connection handle (see
	 * {@link org.rbxslicer.printer.network.NetworkPrinterScanTask}: the handle is minted per Root
	 * session and carries no hardware information). A handle from a previous session — whether
	 * persisted or still held by a tracked entry across a Root restart — is never dialled; that was
	 * the source of a real bug where a stale handle produced a connect failure on one entry while a
	 * fresh discovery scan registered a second, permanently-duplicated one for the same printer.
	 *
	 * <p>Matching, per owned entry:
	 * <ul>
	 *   <li>its current handle is in {@code livePrinters} — left alone, reconnected only if
	 *       {@link ConnectionStatus#DISCONNECTED}/{@link ConnectionStatus#ERROR} (or still detached,
	 *       in which case a channel is built for the first time);</li>
	 *   <li>otherwise, if exactly one owned entry and exactly one live printer are left unmatched —
	 *       unambiguous, so that entry is <b>rebound</b> to the live handle (see
	 *       {@link #bindAndConnect}) rather than a second entry being registered for the same
	 *       printer;</li>
	 *   <li>otherwise (several printers behind one Root, more than one handle moved) — ambiguous:
	 *       nothing is connected, every unmatched owned entry stays {@code DISCONNECTED}, and the
	 *       still-unclaimed live printers are returned so a user-initiated {@link #connectNetwork}
	 *       can resolve them through the existing post-connect {@link #reidentify} merge.</li>
	 * </ul>
	 *
	 * <p>An owned entry {@code livePrinters} doesn't mention at all is left tracked and
	 * {@code DISCONNECTED} — never removed; the Root may simply not have it powered on right now.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param server       the Root server that reconnected
	 * @param livePrinters that Root's current {@code listPrinters} result
	 * @return the live printers no owned entry claims, in listing order
	 */
	public synchronized List<DiscoveredPrinter> reconnectPrintersFromServer(
			RegisteredServer server, List<DiscoveredPrinter> livePrinters)
	{
		List<DiscoveredPrinter> unclaimedLive = new ArrayList<>(livePrinters);
		List<RegisteredPrinter> unmatchedOwned = new ArrayList<>();
		boolean bound = false;

		for (RegisteredPrinter p : ownedNetworkPrinters(server))
		{
			DiscoveredPrinter match = takeMatchingHandle(unclaimedLive, p.getDiscoveredPrinter().getPrinterID());
			if (match == null)
			{
				unmatchedOwned.add(p);
				continue;
			}

			ConnectionStatus s = p.getStatus();
			if (p.getChannel() == null || s == ConnectionStatus.DISCONNECTED || s == ConnectionStatus.ERROR)
			{
				LOGGER.info("Root {} reconnected - reconnecting printer {}",
						server.getIdentity(), p.getIdentity());
				bindAndConnect(p, match, server);
				bound = true;
			}
		}

		if (unmatchedOwned.size() == 1 && unclaimedLive.size() == 1)
		{
			RegisteredPrinter p = unmatchedOwned.get(0);
			DiscoveredPrinter live = unclaimedLive.remove(0);
			LOGGER.info("Root {} - printer {} reappeared under a new connection handle - rebinding",
					server.getIdentity(), p.getIdentity());
			bindAndConnect(p, live, server);
			bound = true;
		}
		else if (!unmatchedOwned.isEmpty())
		{
			LOGGER.info("Root {} - {} tracked printer(s) could not be matched to a live connection "
					+ "handle unambiguously ({} live printer(s) unclaimed) - leaving them "
					+ "disconnected until the user resolves it from the discovery UI",
					server.getIdentity(), unmatchedOwned.size(), unclaimedLive.size());
		}

		// Persist here (rather than inside bindAndConnect) so connectNetwork's own unconditional
		// tail persist isn't duplicated when it delegates to bindAndConnect too.
		if (bound)
			persistPrinters();

		return unclaimedLive;
	}

	/**
	 * @param server a Root
	 * @return {@code true} if a tracked NETWORK printer {@code server} owns is {@code DISCONNECTED}
	 *         or {@code ERROR} with a channel to retry — i.e. {@link #reconnectPrintersFromServer}
	 *         has something to do for it. A still-detached restored entry (no channel) doesn't count:
	 *         it is adopted by the Root-connected reconcile, not by a retry.
	 */
	public synchronized boolean hasDisconnectedPrintersFrom(RegisteredServer server)
	{
		for (RegisteredPrinter p : ownedNetworkPrinters(server))
		{
			ConnectionStatus s = p.getStatus();
			if (p.getChannel() != null && (s == ConnectionStatus.DISCONNECTED || s == ConnectionStatus.ERROR))
				return true;
		}
		return false;
	}

	/** Removes and returns the first element of {@code live} whose {@code printerID} equals
	 *  {@code handle}, or {@code null} if none matches. */
	private static DiscoveredPrinter takeMatchingHandle(List<DiscoveredPrinter> live, String handle)
	{
		for (Iterator<DiscoveredPrinter> it = live.iterator(); it.hasNext(); )
		{
			DiscoveredPrinter dp = it.next();
			if (dp.getPrinterID().equals(handle))
			{
				it.remove();
				return dp;
			}
		}
		return null;
	}

	/**
	 * Tracked NETWORK entries {@code server} owns — either already adopted
	 * ({@link RegisteredPrinter#getConnectedVia()}) or still detached and pending it
	 * ({@link RegisteredPrinter#getPendingServerIdentity()}, see {@link #restoreNetwork}). Matched
	 * on Root <b>identity</b>, not object reference, so a restored entry pairs correctly with a
	 * freshly re-created {@link RegisteredServer} instance for the same Root.
	 */
	private List<RegisteredPrinter> ownedNetworkPrinters(RegisteredServer server)
	{
		List<RegisteredPrinter> owned = new ArrayList<>();
		for (RegisteredPrinter p : byIdentity.values())
		{
			if (p.getType() != ConnectionType.NETWORK)
				continue;

			RegisteredServer via = p.getConnectedVia();
			boolean adoptedByThis = via != null && via.getIdentity().equals(server.getIdentity());
			boolean pendingThis = p.getChannel() == null
					&& server.getIdentity().equals(p.getPendingServerIdentity());
			if (adoptedByThis || pendingThis)
				owned.add(p);
		}
		return owned;
	}

	/**
	 * Points {@code p} at {@code live}'s connection handle and (re)connects it via {@code server} —
	 * the one place a tracked network printer's channel is (re)built after initial registration.
	 * Rebuilds the channel only when necessary — no channel yet (a detached restored entry) or the
	 * handle actually moved (a rebind); an exact-handle reconnect after a transient
	 * {@code ERROR}/{@code DISCONNECTED} reuses the existing channel unchanged. The stale channel,
	 * if any, is closed <b>and</b> shut down (see {@link #closeAndShutdown}) before the new one
	 * replaces it — never left to leak its dedicated comms thread.
	 */
	private void bindAndConnect(RegisteredPrinter p, DiscoveredPrinter live, RegisteredServer server)
	{
		boolean needsNewChannel = p.getChannel() == null
				|| !live.getPrinterID().equals(p.getDiscoveredPrinter().getPrinterID());

		p.updateInfo(withLiveHandle(p.getDiscoveredPrinter(), live));

		if (needsNewChannel)
		{
			PrinterCommsChannel stale = p.getChannel();
			if (stale != null)
				closeAndShutdown(stale, p.getIdentity());
			p.attachChannel(channelFactory.apply(p.getIdentity(), factory.create(p.getDiscoveredPrinter(), server)));
		}

		p.setConnectedVia(server);
		p.setPendingServerIdentity(null);
		p.setStatus(ConnectionStatus.CONNECTING);
		submitConnect(p);
	}

	/**
	 * Merges {@code live}'s transport-level facts onto {@code tracked} — Root address and
	 * connection handle ({@code printerID}) — while keeping {@code tracked}'s own learned hardware
	 * identity (model/edition/serial/firmware/friendly name/{@code uniqueId}) untouched. Used to
	 * rebind a tracked printer onto a fresh Root session handle without ever letting a bare
	 * discovery-time listing (whose {@code serialNumber}/{@code uniqueId} are placeholders — see
	 * {@link org.rbxslicer.printer.network.NetworkPrinterScanTask}) clobber a real device identity.
	 */
	private static DiscoveredPrinter withLiveHandle(DiscoveredPrinter tracked, DiscoveredPrinter live)
	{
		return new DiscoveredPrinter(
				tracked.getConnectionType(), tracked.getPortPath(), live.getServerAddress(),
				tracked.getModel(), tracked.getEdition(), tracked.getSerialNumber(),
				tracked.getFirmwareVersion(), tracked.getFriendlyName(), tracked.getColourHex(),
				live.getPrinterID(), tracked.getUniqueId());
	}

	/**
	 * Closes {@code channel} and shuts down its dedicated comms thread — the half
	 * {@link #submitClose} deliberately omits (that method is used for a plain disconnect, where the
	 * channel is kept for a future reconnect). Only call this for a channel being discarded outright
	 * — a rebind ({@link #bindAndConnect}) or {@link #reidentify}'s merge.
	 */
	private void closeAndShutdown(PrinterCommsChannel channel, String identity)
	{
		channel.closeAsync()
				.exceptionally(ex ->
				{
					LOGGER.debug("close (discarding channel) for {}: {}",
							identity, PrinterCommsChannel.unwrap(ex).getMessage());
					return null;
				})
				.whenComplete((v, ex) -> channel.shutdown());
	}

	/**
	 * @return {@code true} if {@code p} is a NETWORK entry still keyed by its own discovery-time
	 *         {@code printerID} — i.e. {@link #reidentify} has never run because
	 *         {@code READ_PRINTER_ID} hasn't yet returned a real device identity. The single
	 *         definition of "never re-identified", shared by {@link #persistPrinters()} and
	 *         {@link #absorbProvisional}.
	 */
	private static boolean isProvisionalNetwork(RegisteredPrinter p)
	{
		return p.getType() == ConnectionType.NETWORK
				&& p.getIdentity().equals(p.getDiscoveredPrinter().getPrinterID());
	}

	/**
	 * Disconnect all network printers that were connected via {@code server}. Each matching printer
	 * is closed and marked {@link ConnectionStatus#DISCONNECTED} but retained — reconnectable when
	 * the Root comes back. USB printers are unaffected.
	 *
	 * <p>Called automatically when {@code server} disconnects or fails its heartbeat (via callback
	 * wired by the application). Must be called on the JavaFX Application Thread.
	 *
	 * @param server the Root server that disconnected
	 */
	public synchronized void disconnectPrintersFromServer(RegisteredServer server)
	{
		for (RegisteredPrinter p : byIdentity.values())
		{
			if (p.getConnectedVia() != server)
				continue;

			ConnectionStatus s = p.getStatus();
			if (s == ConnectionStatus.CONNECTED || s == ConnectionStatus.CONNECTING)
			{
				LOGGER.info("Root {} disconnected - disconnecting printer {}",
						server.getIdentity(), p.getIdentity());
				submitDisconnect(p);
			}
		}
	}

	/**
	 * Forget (remove entirely) all network printers that were connected via {@code server}. USB
	 * printers are unaffected.
	 *
	 * <p>Called automatically when {@code server} is forgotten (via callback wired by the
	 * application). Must be called on the JavaFX Application Thread.
	 *
	 * @param server the Root server being forgotten
	 */
	public synchronized void forgetPrintersFromServer(RegisteredServer server)
	{
		List<RegisteredPrinter> toForget = new ArrayList<>();
		for (RegisteredPrinter p : byIdentity.values())
		{
			if (p.getConnectedVia() == server)
				toForget.add(p);
		}
		for (RegisteredPrinter p : toForget)
		{
			LOGGER.info("Root {} forgotten - forgetting printer {}", server.getIdentity(),
					p.getIdentity());
			byIdentity.remove(p.getIdentity());
			removeFromRegistered(p);
			submitClose(p);
		}
		if (!toForget.isEmpty())
			persistPrinters();
	}

	// -------------------------------------------------------------------------
	// USB discovery callback (FX thread)
	// -------------------------------------------------------------------------

	/**
	 * Called on the JavaFX Application Thread each time the USB monitor completes a discovery scan.
	 *
	 * <p>Reconciles the list of currently-present USB printers against the tracked set:
	 * <ul>
	 *   <li>Present, not tracked → auto-connect.</li>
	 *   <li>Present, tracked DISCONNECTED/ERROR → refresh info, reconnect.</li>
	 *   <li>Present, tracked CONNECTED → refresh discovery info only.</li>
	 *   <li>Present, tracked CONNECTING → in-flight; skip.</li>
	 *   <li>Tracked USB, absent from present → close + mark DISCONNECTED.</li>
	 * </ul>
	 *
	 * <p>Package-visible for direct invocation in unit tests.
	 */
	synchronized void onUsbDiscovery(List<DiscoveredPrinter> present)
	{
		Set<String> presentIds = new HashSet<>();

		for (DiscoveredPrinter dp : present)
		{
			String id = identityFor(dp);
			presentIds.add(id);
			RegisteredPrinter tracked = byIdentity.get(id);

			if (tracked == null)
			{
				tracked = new RegisteredPrinter(id, dp, channelFactory.apply(id, factory.create(dp)),
						resolveDefinition(dp));
				tracked.setStatus(ConnectionStatus.CONNECTING);
				byIdentity.put(id, tracked);
				addToRegistered(tracked);
				LOGGER.info("USB printer discovered, auto-connecting: {}", id);
				submitConnect(tracked);
				persistPrinters();
			}
			else
			{
				ConnectionStatus s = tracked.getStatus();
				if (s == ConnectionStatus.DISCONNECTED || s == ConnectionStatus.ERROR)
				{
					tracked.updateInfo(dp);
					tracked.setStatus(ConnectionStatus.CONNECTING);
					LOGGER.info("USB printer reappeared, reconnecting: {}", id);
					submitConnect(tracked);
				}
				else if (s == ConnectionStatus.CONNECTED)
				{
					tracked.updateInfo(dp); // refresh portPath / firmware in case they changed
				}
				// CONNECTING: in-flight, skip
			}
		}

		// Find tracked USB printers no longer present → disconnect
		for (RegisteredPrinter p : byIdentity.values())
		{
			if (p.getType() == ConnectionType.USB && !presentIds.contains(p.getIdentity()))
			{
				ConnectionStatus s = p.getStatus();
				if (s == ConnectionStatus.CONNECTED || s == ConnectionStatus.CONNECTING)
				{
					LOGGER.info("USB printer disappeared: {}", p.getIdentity());
					submitDisconnect(p);
				}
			}
		}
	}

	// -------------------------------------------------------------------------
	// Liveness callback (FX thread — called from PrinterStatePollService's onResult)
	// -------------------------------------------------------------------------

	/**
	 * Handles the result of a {@link PrinterStatePollService} tick's liveness check — see that
	 * class's own Javadoc for what declares a printer dead. There is no separate heartbeat
	 * service; a successful state poll is what proves a printer alive.
	 *
	 * <p>Called on the JavaFX Application Thread. For each identity in {@code deadIds}, marks the
	 * printer {@link ConnectionStatus#DISCONNECTED} and closes its comms channel.
	 *
	 * <p>Package-visible for direct invocation in unit tests (avoids needing a real
	 * {@link PrinterStatePollService}).
	 *
	 * @param deadIds identities {@link PrinterStatePollService} declared dead this tick
	 */
	synchronized void onLivenessFailure(List<String> deadIds)
	{
		for (String id : deadIds)
		{
			RegisteredPrinter p = byIdentity.get(id);
			if (p == null || p.getStatus() != ConnectionStatus.CONNECTED)
				continue;

			LOGGER.warn("No response from {} - marking DISCONNECTED", id);
			p.setStatus(ConnectionStatus.DISCONNECTED);
			submitClose(p);
		}
	}

	// -------------------------------------------------------------------------
	// Active printer
	// -------------------------------------------------------------------------

	/**
	 * @return the identity of the printers panel's active printer, or {@code null} if none is
	 *         selected — see {@link #activePrinterId}
	 */
	public String activePrinterId()
	{
		return activePrinterId;
	}

	/**
	 * Sets the printers panel's active printer, biasing {@link PrinterStatePollService}'s polling
	 * toward it on the next tick (see {@link PrinterPollPolicy}). Deliberately not validated
	 * against the tracked set — {@code identity} may be {@code null} (nothing selected) or not
	 * (yet) tracked (e.g. a value restored before {@link #restore} has run); either way this is
	 * simply "whichever identity to prefer, if it turns out to be tracked."
	 *
	 * @param identity the identity to prefer, or {@code null} for none
	 */
	public void setActivePrinter(String identity)
	{
		this.activePrinterId = identity;
	}

	// -------------------------------------------------------------------------
	// Submit helpers
	// -------------------------------------------------------------------------

	private void submitConnect(RegisteredPrinter p)
	{
		PrinterCommsChannel channel = p.getChannel();

		channel.open()
				.thenCompose(v -> channel.getType() == ConnectionType.NETWORK
						? readNetworkPrinterIdAsync(p)
						: CompletableFuture.<DiscoveredPrinter>completedFuture(null))
				.whenCompleteAsync((refreshedInfo, ex) ->
				{
					if (ex != null)
					{
						LOGGER.error("Failed to connect {}: {}", p.getIdentity(),
								PrinterCommsChannel.unwrap(ex).getMessage());
						p.setStatus(ConnectionStatus.ERROR);
						return;
					}

					// Guard against a concurrent disconnect request that changed status
					if (p.getStatus() == ConnectionStatus.CONNECTING)
					{
						RegisteredPrinter survivor = p;
						if (refreshedInfo != null)
						{
							// Info/definition updated *before* reidentify so that if it persists
							// (see reidentify's javadoc), the snapshot it saves already reflects the
							// real device identity rather than the discovery-time placeholder.
							p.updateInfo(refreshedInfo);
							p.updateDefinition(resolveDefinition(refreshedInfo));
							// Real device identity is now known — re-key (or, for a NETWORK/NETWORK
							// collision, merge into the pre-existing entry — see reidentify's javadoc)
							// so this entry unifies with the same physical printer.
							survivor = reidentify(p, identityFor(refreshedInfo));
						}
						if (survivor == p && isProvisionalNetwork(p))
							survivor = absorbProvisional(p);
						survivor.setStatus(ConnectionStatus.CONNECTED);
						attachStatePush(survivor);
					}
					else
					{
						submitClose(p);
					}
				}, fxExecutor);
	}

	/**
	 * Queries {@code READ_PRINTER_ID} over {@code p}'s freshly-opened network connection to learn
	 * its real model, edition, device serial, firmware version, and friendly name — replacing the
	 * Root-server-level placeholders {@link org.rbxslicer.printer.network.NetworkPrinterScanTask}
	 * left at discovery time (the Root {@code listPrinters} ID carries no hardware info).
	 *
	 * <p>Best-effort — a failure here does not fail the connect; the returned future always
	 * completes normally, with {@code null} if the read failed or returned no identity.
	 */
	private CompletableFuture<DiscoveredPrinter> readNetworkPrinterIdAsync(RegisteredPrinter p)
	{
		return p.getChannel().send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_PRINTER_ID))
				.handle((rx, ex) ->
				{
					if (ex != null)
					{
						LOGGER.warn("Failed to read printer ID for network printer {}: {}",
								p.getIdentity(), PrinterCommsChannel.unwrap(ex).getMessage());
						return null;
					}
					if (!(rx instanceof PrinterIDResponse idResponse))
						return null;

					DiscoveredPrinter dp = p.getDiscoveredPrinter();
					// Only trust getUniqueId() when the response actually carries a real serial —
					// otherwise a blank/malformed response still concatenates into a non-blank (if
					// meaningless) dash-separated string, which identityFor would then happily treat
					// as a real identity instead of falling through to the provisional-entry path.
					boolean hasRealSerial = idResponse.getSerialNumber() != null
							&& !idResponse.getSerialNumber().isBlank();
					String uniqueId = hasRealSerial ? idResponse.getUniqueId() : "";
					return new DiscoveredPrinter(
							dp.getConnectionType(), dp.getPortPath(), dp.getServerAddress(),
							idResponse.getModel(), idResponse.getEdition(),
							orElse(idResponse.getSerialNumber(), dp.getSerialNumber()),
							orElse(idResponse.getElectronicsVersion(), dp.getFirmwareVersion()),
							orElse(idResponse.getPrinterFriendlyName(), dp.getFriendlyName()),
							orElse(idResponse.getColourHex(), dp.getColourHex()), dp.getPrinterID(),
							orElse(uniqueId, dp.getUniqueId()));
				});
	}

	/** @return {@code value} if non-blank, else {@code fallback} */
	private static String orElse(String value, String fallback)
	{
		return value != null && !value.isBlank() ? value : fallback;
	}

	/**
	 * Re-keys {@code p}'s tracked-map entry from its current identity to {@code newIdentity} — no-op
	 * (returns {@code p}) if unchanged. Called once a network printer's real device serial is learned
	 * post-connect (discovery-time identity for network printers is the opaque Root connection
	 * handle, not the hardware serial — see {@link org.rbxslicer.printer.network.NetworkPrinterScanTask}).
	 *
	 * <p>If another (different) printer is already tracked under {@code newIdentity}:
	 * <ul>
	 *   <li>Both NETWORK — the same physical printer, re-discovered under a new Root connection
	 *       handle (a handle is only stable for one Root session). {@code p}'s live channel/owning
	 *       Root are merged onto the existing entry, {@code p} is dropped, and the survivor is
	 *       returned — the caller must continue against the returned entry, not {@code p}.</li>
	 *   <li>Otherwise (e.g. the same physical printer already connected via USB) — true USB/network
	 *       coalescing needs its own merge design (which connection wins, combined status, etc); the
	 *       collision is logged and left alone, both entries kept, {@code p} returned unchanged.</li>
	 * </ul>
	 *
	 * <p>Persists the tracked set on an actual re-key or merge (see {@link #persistPrinters()}) — the
	 * point where a network printer's identity is finalized from a discovery-time placeholder to its
	 * real device serial. {@code p}'s info/definition must already be updated by the caller before
	 * this runs, so the persisted snapshot reflects the real serial, not the placeholder.
	 *
	 * @return the surviving {@link RegisteredPrinter} for this identity — {@code p} unless a
	 *         NETWORK/NETWORK merge occurred, in which case the pre-existing entry
	 */
	private synchronized RegisteredPrinter reidentify(RegisteredPrinter p, String newIdentity)
	{
		String oldIdentity = p.getIdentity();
		if (newIdentity.equals(oldIdentity))
			return p;

		RegisteredPrinter existing = byIdentity.get(newIdentity);
		if (existing != null && existing != p)
		{
			if (existing.getType() != ConnectionType.NETWORK || p.getType() != ConnectionType.NETWORK)
			{
				LOGGER.warn("Printer {} resolved real identity {} but it is already tracked separately "
						+ "(likely also connected via USB) - keeping both entries", oldIdentity, newIdentity);
				return p;
			}

			LOGGER.info("Network printer {} re-discovered as {} under a new Root session handle - "
					+ "merging into the existing entry", oldIdentity, newIdentity);
			return mergeInto(existing, p, p.getDiscoveredPrinter());
		}

		byIdentity.remove(oldIdentity);
		p.updateIdentity(newIdentity);
		byIdentity.put(newIdentity, p);
		LOGGER.info("Network printer {} re-identified as {}", oldIdentity, newIdentity);
		persistPrinters();
		return p;
	}

	/**
	 * Moves {@code dropped}'s live session onto {@code survivor} and removes {@code dropped} from
	 * the tracked set — the shared tail of {@link #reidentify}'s NETWORK/NETWORK branch and
	 * {@link #absorbProvisional}. {@code survivor} keeps its own identity; it inherits
	 * {@code dropped}'s channel and owning Root, and {@code mergedInfo} (whose definition is
	 * re-resolved here, so definition always follows info). {@code dropped} is de-registered
	 * <b>first</b>, so no change listener ever observes both entries with the merge half-applied.
	 *
	 * @param mergedInfo what {@code survivor}'s info becomes — callers pass different values
	 *                   deliberately: {@link #reidentify} passes {@code dropped}'s freshly-read
	 *                   device info (the more trustworthy of the two), while
	 *                   {@link #absorbProvisional} passes a {@link #withLiveHandle} blend, since
	 *                   {@code dropped}'s "identity" there is only a session handle and copying it
	 *                   verbatim would silently make {@code survivor} provisional too
	 * @return {@code survivor}
	 */
	private RegisteredPrinter mergeInto(RegisteredPrinter survivor, RegisteredPrinter dropped,
			DiscoveredPrinter mergedInfo)
	{
		byIdentity.remove(dropped.getIdentity());
		removeFromRegistered(dropped);

		PrinterCommsChannel stale = survivor.getChannel();
		if (stale != null)
			closeAndShutdown(stale, survivor.getIdentity());
		survivor.attachChannel(dropped.getChannel());
		survivor.setConnectedVia(dropped.getConnectedVia());
		survivor.setPendingServerIdentity(null);
		survivor.updateInfo(mergedInfo);
		survivor.updateDefinition(resolveDefinition(mergedInfo));
		persistPrinters();
		return survivor;
	}

	/**
	 * Last-resort dedup for a provisional NETWORK entry — one still keyed by its own Root session
	 * handle because {@code READ_PRINTER_ID} returned nothing or a blank identity, so
	 * {@link #reidentify} had no real identity to re-key onto. If exactly one <b>other</b> tracked
	 * NETWORK entry is owned by the same Root, is not itself provisional, and is not
	 * {@code CONNECTED}/{@code CONNECTING}, it is almost certainly the same physical printer under
	 * its persisted real identity: {@code p}'s live channel and handle are merged onto it and
	 * {@code p} is dropped — what {@link #reidentify} would have done had the identity been
	 * readable.
	 *
	 * <p>With no candidate, or more than one, {@code p} is kept as-is: a card keyed by a session
	 * handle is poor (it can't be persisted — see {@link #persistPrinters()}) but it is honest, and
	 * dropping it would leave the caller's connect with nothing to show for it.
	 *
	 * @return the surviving {@link RegisteredPrinter} — {@code p} unless a merge occurred
	 */
	private synchronized RegisteredPrinter absorbProvisional(RegisteredPrinter p)
	{
		RegisteredServer via = p.getConnectedVia();
		RegisteredPrinter candidate = null;
		for (RegisteredPrinter other : ownedNetworkPrinters(via))
		{
			if (other == p || isProvisionalNetwork(other))
				continue;
			ConnectionStatus s = other.getStatus();
			if (s == ConnectionStatus.CONNECTED || s == ConnectionStatus.CONNECTING)
				continue;
			if (candidate != null)
				return p; // more than one candidate — ambiguous, keep p as-is
			candidate = other;
		}

		if (candidate == null)
			return p;

		LOGGER.info("Network printer {} could not be identified (blank READ_PRINTER_ID) but is the "
				+ "only unbound printer left on Root {} - merging into it",
				p.getIdentity(), via.getIdentity());
		return mergeInto(candidate, p, withLiveHandle(candidate.getDiscoveredPrinter(), p.getDiscoveredPrinter()));
	}

	private void submitDisconnect(RegisteredPrinter p)
	{
		PrinterCommsChannel channel = p.getChannel();
		if (channel == null)
		{
			// Detached restored network printer (see RegisteredPrinter#channel) — already
			// DISCONNECTED by default, nothing to close.
			p.setStatus(ConnectionStatus.DISCONNECTED);
			return;
		}

		channel.closeAsync()
				.whenCompleteAsync((v, ex) -> p.setStatus(ConnectionStatus.DISCONNECTED), fxExecutor);
	}

	/** Closes the connection without changing status. No-op if {@code p} has no channel yet. */
	private void submitClose(RegisteredPrinter p)
	{
		PrinterCommsChannel channel = p.getChannel();
		if (channel == null)
			return;

		if (channel.getConnection() instanceof IStatePushSource source)
			source.setStateListener(null);

		channel.closeAsync()
				.exceptionally(ex ->
				{
					LOGGER.debug("close for {}: {}", p.getIdentity(), PrinterCommsChannel.unwrap(ex).getMessage());
					return null;
				});
	}

	/**
	 * If {@code p}'s connection pushes its own state, takes its current state now and applies every
	 * later change as it arrives — such a printer is never polled (see {@link IStatePushSource}).
	 */
	private void attachStatePush(RegisteredPrinter p)
	{
		if (!(p.getChannel().getConnection() instanceof IStatePushSource source))
			return;

		source.setStateListener(snapshot -> fxExecutor.execute(() -> applyPushedState(p, snapshot)));
		applyPushedState(p, source.snapshot());
	}

	/**
	 * Applies a pushed snapshot as a poll result would be, then offers each newly seen reel to
	 * {@link #onReelRead} — which is idempotent for an already-synced material.
	 */
	private void applyPushedState(RegisteredPrinter p, PrinterStateSnapshot snapshot)
	{
		if (p.getStatus() != ConnectionStatus.CONNECTED)
			return;

		PrinterState previous = p.getState();
		p.updateState(PrinterStatePoll.fromSnapshot(p, snapshot, printHeads), System.currentTimeMillis());

		if (snapshot.reel0() != null && !snapshot.reel0().getFilamentID().equals(previous.getReel0().getFilamentId()))
			onReelRead(p, 0, snapshot.reel0());
		if (snapshot.reel1() != null && !snapshot.reel1().getFilamentID().equals(previous.getReel1().getFilamentId()))
			onReelRead(p, 1, snapshot.reel1());
	}

	// -------------------------------------------------------------------------
	// Identity
	// -------------------------------------------------------------------------

	/**
	 * Derives a stable string identity from a discovered printer.
	 *
	 * <p>{@link DiscoveredPrinter#getUniqueId()} is preferred when known — the composite
	 * model/edition/manufacture-date/PO/serial/check-byte identity {@code PrinterIDResponse}
	 * reports, which (unlike the bare serial number alone) doesn't collide between two printers
	 * from different manufacturing runs sharing a serial counter. Falls back to the bare serial
	 * number (matches across USB and network paths for the same physical printer before a full ID
	 * handshake has happened), then to a transport-prefixed address for printers whose ID handshake
	 * returned nothing at all.
	 */
	static String identityFor(DiscoveredPrinter dp)
	{
		String uniqueId = dp.getUniqueId();
		if (uniqueId != null && !uniqueId.isBlank())
			return uniqueId;

		String serial = dp.getSerialNumber();
		if (serial != null && !serial.isBlank())
			return serial;

		String portPath = dp.getPortPath();
		if (portPath != null && !portPath.isBlank())
			return "usb:" + portPath;

		return "net:" + dp.getServerAddress();
	}

	/**
	 * Finds the tracked NETWORK printer reachable as {@code printerID} on {@code serverAddress}, or
	 * {@code null}. Matches on the Root connection handle rather than {@link #identityFor} because a
	 * network printer's map key is re-written to its real device serial post-connect (see
	 * {@link #reidentify}) while its {@code printerID} is preserved across {@code updateInfo} — so a
	 * live discovery entry no longer matches the registered entry by serial once it has been
	 * re-identified.
	 */
	private synchronized RegisteredPrinter findNetworkPrinter(String printerID, String serverAddress)
	{
		if (printerID == null || printerID.isBlank())
			return null;

		for (RegisteredPrinter p : byIdentity.values())
		{
			if (p.getType() != ConnectionType.NETWORK)
				continue;
			DiscoveredPrinter dp = p.getDiscoveredPrinter();
			if (printerID.equals(dp.getPrinterID()) && java.util.Objects.equals(serverAddress, dp.getServerAddress()))
				return p;
		}
		return null;
	}

	/**
	 * @return {@code true} if {@code dp} is already tracked — by {@link #identityFor} for USB/VIRTUAL,
	 *         or by its Root connection handle (see {@link #findNetworkPrinter}) for NETWORK, since a
	 *         network printer's registered entry may already have been re-keyed to its real device
	 *         serial and so no longer match {@code dp} by {@link #identityFor} alone. Intended for a
	 *         discovery UI to filter an already-registered printer out of a "discovered" list.
	 */
	public synchronized boolean isRegistered(DiscoveredPrinter dp)
	{
		if (byIdentity.containsKey(identityFor(dp)))
			return true;
		return findNetworkPrinter(dp.getPrinterID(), dp.getServerAddress()) != null;
	}

	/**
	 * Resolves {@code dp}'s hardware definition from its model code, or {@code null} if the
	 * model is not in the definition library.
	 */
	private RbxPrinter resolveDefinition(DiscoveredPrinter dp)
	{
		return definitions.findByModel(dp.getModel()).orElse(null);
	}

	/**
	 * Builds the {@link DiscoveredPrinter} a virtual printer registers under. Unlike a real
	 * USB/network discovery snapshot, every field is already known from {@code config} — there is
	 * no separate scan step.
	 */
	private static DiscoveredPrinter toDiscoveredPrinter(VirtualPrinterConfig config)
	{
		return new DiscoveredPrinter("VIRTUAL", "", "", config.getModel(), "", config.getSerialNumber(),
				"D999", config.getFriendlyName(), config.getColourHex());
	}
}
