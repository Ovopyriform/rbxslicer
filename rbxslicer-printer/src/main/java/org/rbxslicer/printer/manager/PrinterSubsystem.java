package org.rbxslicer.printer.manager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.network.NetworkPrinterDiscoveryService;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServerStore;
import org.rbxslicer.printer.network.discovery.ServerDiscoveryService;
import org.rbxslicer.printer.network.discovery.ServerManager;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Owns the whole {@code rbxslicer-printer} object graph for a host application: the Root↔printer
 * cascade, persisted-set restore ordering, app-lifetime start/stop, and the dialog-scoped
 * network-discovery session. A host (e.g. {@code rbxslicer-ui}'s
 * {@code PrinterDiscoveryCoordinator}, or {@link org.rbxslicer.printer.debug.PrinterManagerTestApp})
 * should depend on this class rather than re-deriving the wiring below itself — "a network printer
 * follows its Root" is a rule of this module, not of whatever embeds it.
 *
 * <h3>App-lifetime vs. dialog-scoped</h3>
 * {@link #start()}/{@link #stop()} run once, for the host's whole lifetime — the cascade listeners,
 * persisted-set restore, USB monitoring, and both heartbeats all live here. {@link #startDiscovery()}/
 * {@link #stopDiscovery()} are dialog-scoped: a host's "Add Printer" UI starts network discovery on
 * open and stops it on close — see {@link ServerDiscoveryService}/{@link NetworkPrinterDiscoveryService}'s
 * own class Javadoc for why that cycle is safe to repeat.
 *
 * <h3>Discovery locking</h3>
 * The discovered-Root/discovered-printer snapshots are guarded by this instance's monitor, not by
 * {@code volatile} alone — {@link #probe} merges into the snapshot read-modify-write, and without a
 * shared lock a concurrent scan tick landing between the probe's read and write could silently
 * drop the manually-probed Root. Listeners are always fired after releasing the lock: a listener
 * may build a JSON snapshot that re-enters {@link PrinterManager}/{@link ServerManager}, and holding
 * two monitors across that call is how a deadlock gets introduced.
 *
 * <p>This class must remain the only caller of {@code setOnResult} on either discovery service —
 * both are single-slot (see their own Javadoc).
 */
@Singleton
public class PrinterSubsystem
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final PrinterManager printerManager;
	private final ServerManager serverManager;
	private final ServerDiscoveryService serverDiscoveryService;
	private final NetworkPrinterDiscoveryService networkPrinterDiscoveryService;
	private final RegisteredPrinterStore printerStore;
	private final RegisteredServerStore serverStore;

	private final List<Runnable> discoveryListeners = new CopyOnWriteArrayList<>();

	private boolean started = false;
	private boolean discovering = false;

	/** Guarded by {@code this} — see class Javadoc's "Discovery locking" section. */
	private List<DiscoveredServer> discoveredRoots = List.of();

	/** Guarded by {@code this} — see class Javadoc's "Discovery locking" section. */
	private List<DiscoveredPrinter> discoveredPrinters = List.of();

	/**
	 * Stored as fields (rather than passed as fresh method references at each call site) so
	 * {@link #stop()} can remove the exact listener instance {@link #start()} added —
	 * {@code ServerManager}'s listener lists remove by {@code equals()}, and two separately-written
	 * {@code printerManager::reconnectPrintersFromServer} expressions are not {@code equals()}.
	 */
	private final Consumer<RegisteredServer> onRootConnected;
	private final Consumer<RegisteredServer> onRootDisconnected;
	private final Consumer<RegisteredServer> onRootForgotten;

	@Inject
	public PrinterSubsystem(PrinterManager printerManager, ServerManager serverManager,
			ServerDiscoveryService serverDiscoveryService,
			NetworkPrinterDiscoveryService networkPrinterDiscoveryService,
			RegisteredPrinterStore printerStore, RegisteredServerStore serverStore)
	{
		this.printerManager = printerManager;
		this.serverManager = serverManager;
		this.serverDiscoveryService = serverDiscoveryService;
		this.networkPrinterDiscoveryService = networkPrinterDiscoveryService;
		this.printerStore = printerStore;
		this.serverStore = serverStore;
		this.onRootConnected = printerManager::reconnectPrintersFromServer;
		this.onRootDisconnected = printerManager::disconnectPrintersFromServer;
		this.onRootForgotten = printerManager::forgetPrintersFromServer;
	}

	// -------------------------------------------------------------------------
	// App lifetime
	// -------------------------------------------------------------------------

	/**
	 * Wires the Root→printer cascade, restores both persisted sets (Roots before printers — a
	 * restored network printer stays detached until its owning Root reconnects), then starts both
	 * managers. Idempotent — a second call is a no-op.
	 */
	public synchronized void start()
	{
		if (started)
			return;
		started = true;

		serverManager.addRootConnectedListener(onRootConnected);
		serverManager.addRootDisconnectedListener(onRootDisconnected);
		serverManager.addRootForgottenListener(onRootForgotten);

		serverManager.restore(serverStore.load());
		printerManager.restore(printerStore.load());

		serverManager.start();
		printerManager.start();
		LOGGER.info("PrinterSubsystem started");
	}

	/**
	 * Stops any in-progress discovery session, detaches the cascade listeners, then stops both
	 * managers. Idempotent — a second call (or a call before {@link #start()}) is a no-op. Safe to
	 * call from a shutdown hook.
	 */
	public synchronized void stop()
	{
		if (!started)
			return;
		started = false;

		stopDiscovery();

		serverManager.removeRootConnectedListener(onRootConnected);
		serverManager.removeRootDisconnectedListener(onRootDisconnected);
		serverManager.removeRootForgottenListener(onRootForgotten);

		serverManager.stop();
		printerManager.stop();
		LOGGER.info("PrinterSubsystem stopped");
	}

	// -------------------------------------------------------------------------
	// Registered-set reads / subscriptions
	// -------------------------------------------------------------------------

	/** All tracked printers (connected and disconnected). */
	public List<RegisteredPrinter> registeredPrinters()
	{
		return printerManager.getRegisteredPrinters();
	}

	/** All tracked Roots (connected and disconnected). */
	public List<RegisteredServer> registeredRoots()
	{
		return serverManager.getRegisteredRoots();
	}

	/**
	 * The printer hardware models a virtual printer can be added as — delegates to
	 * {@link PrinterManager#getPrinterDefinitions()}.
	 */
	public List<RbxPrinter> printerModels()
	{
		return printerManager.getPrinterDefinitions();
	}

	/**
	 * Adds an in-process virtual printer presenting as {@code model} — delegates to
	 * {@link PrinterManager#connectVirtual(String, String)}.
	 *
	 * @throws IllegalArgumentException if {@code model} isn't a known printer model
	 */
	public void addVirtualPrinter(String model, String displayName)
	{
		printerManager.connectVirtual(model, displayName);
	}

	/**
	 * Removes a tracked printer entirely — a network printer via
	 * {@link PrinterManager#forgetNetwork}, a virtual printer via
	 * {@link PrinterManager#forgetVirtual}. There is no removal path for a USB printer: it would
	 * simply reappear on the next USB scan while the cable is plugged in, so this rejects USB
	 * outright rather than offering a {@code disconnect} that silently reconnects.
	 *
	 * @throws IllegalArgumentException if {@code printer} is USB
	 */
	public void removePrinter(RegisteredPrinter printer)
	{
		switch (printer.getType())
		{
			case NETWORK -> printerManager.forgetNetwork(printer);
			case VIRTUAL -> printerManager.forgetVirtual(printer);
			case USB -> throw new IllegalArgumentException(
					"USB printers can't be removed — unplug the printer instead: " + printer.getIdentity());
		}
	}

	/**
	 * Registers a listener notified whenever the tracked printer set changes (add/remove) or any
	 * tracked printer's status changes — delegates directly to
	 * {@link PrinterManager#addChangeListener}.
	 *
	 * @param listener called synchronously on whatever thread the change happened on
	 */
	public void addPrinterChangeListener(Runnable listener)
	{
		printerManager.addChangeListener(listener);
	}

	/** Removes a listener registered via {@link #addPrinterChangeListener}. */
	public void removePrinterChangeListener(Runnable listener)
	{
		printerManager.removeChangeListener(listener);
	}

	/**
	 * The identity of the printers panel's active printer, or {@code null} if none — delegates to
	 * {@link PrinterManager#activePrinterId()}.
	 */
	public String activePrinterId()
	{
		return printerManager.activePrinterId();
	}

	/**
	 * Sets the printers panel's active printer — delegates to
	 * {@link PrinterManager#setActivePrinter(String)}, which biases printer polling toward it
	 * (see that method's own Javadoc). Every host (not just the Lit UI) reaches this through
	 * {@code PrinterSubsystem} rather than its own copy of "which printer is active."
	 *
	 * @param identity the identity to prefer, or {@code null} for none
	 */
	public void setActivePrinter(String identity)
	{
		printerManager.setActivePrinter(identity);
	}

	// -------------------------------------------------------------------------
	// Dialog-scoped discovery
	// -------------------------------------------------------------------------

	/**
	 * Registers a listener notified whenever the discovered-Root or discovered-printer snapshot
	 * changes — on {@link #startDiscovery()}'s periodic ticks, on {@link #probe}, and on
	 * {@link #stopDiscovery()} clearing both snapshots.
	 *
	 * @param listener called synchronously on whatever thread the change happened on, after this
	 *                 subsystem's internal lock has been released
	 */
	public void addDiscoveryListener(Runnable listener)
	{
		discoveryListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addDiscoveryListener}. */
	public void removeDiscoveryListener(Runnable listener)
	{
		discoveryListeners.remove(listener);
	}

	private void fireDiscoveryChanged()
	{
		for (Runnable listener : discoveryListeners)
			listener.run();
	}

	/** Snapshot of currently discovered (not yet necessarily registered) Root servers. */
	public synchronized List<DiscoveredServer> discoveredRoots()
	{
		return discoveredRoots;
	}

	/** Snapshot of currently discovered (not yet necessarily registered) network printers. */
	public synchronized List<DiscoveredPrinter> discoveredPrinters()
	{
		return discoveredPrinters;
	}

	public synchronized boolean isDiscovering()
	{
		return discovering;
	}

	/**
	 * Starts Root discovery and network-printer discovery. Idempotent — a second call while already
	 * discovering is a no-op.
	 */
	public synchronized void startDiscovery()
	{
		if (discovering)
			return;
		discovering = true;
		serverDiscoveryService.setOnResult(this::onRootDiscoveryResult);
		networkPrinterDiscoveryService.setOnResult(this::onNetworkPrinterDiscoveryResult);
		serverDiscoveryService.start();
		networkPrinterDiscoveryService.start();
	}

	/** Stops both discovery services, detaches their callbacks, and clears both snapshots. Idempotent. */
	public void stopDiscovery()
	{
		synchronized (this)
		{
			if (!discovering)
				return;
			discovering = false;
			serverDiscoveryService.cancel();
			networkPrinterDiscoveryService.cancel();
			serverDiscoveryService.setOnResult(null);
			networkPrinterDiscoveryService.setOnResult(null);
			discoveredRoots = List.of();
			discoveredPrinters = List.of();
		}
		fireDiscoveryChanged();
	}

	/**
	 * Manual "add by IP or hostname" — a one-shot blocking probe, independent of the periodic scan.
	 * On success the found Root is merged into the discovered-roots snapshot so it appears
	 * immediately, without waiting for the next scan tick, and without losing a concurrent scan
	 * result (see class Javadoc's "Discovery locking" section).
	 *
	 * @throws IOException on a transport failure (see {@link ServerDiscoveryService#probe})
	 */
	public DiscoveredServer probe(String address) throws IOException
	{
		DiscoveredServer found = serverDiscoveryService.probe(address);
		if (found == null)
			throw new NoSuchElementException("No Root server found at " + address);

		synchronized (this)
		{
			List<DiscoveredServer> merged = new ArrayList<>();
			for (DiscoveredServer existing : discoveredRoots)
			{
				if (!existing.getServerAddress().equals(found.getServerAddress()))
					merged.add(existing);
			}
			merged.add(found);
			discoveredRoots = merged;
		}
		fireDiscoveryChanged();
		return found;
	}

	/**
	 * Pairs a Root previously seen by discovery or {@link #probe}. {@code serverAddress} is resolved
	 * against the current discovered-roots snapshot — the caller need only carry the address, never
	 * the whole {@link DiscoveredServer}.
	 *
	 * @throws NoSuchElementException if {@code serverAddress} isn't in the current snapshot
	 */
	public void pairRoot(String serverAddress, String pin)
	{
		DiscoveredServer server = findDiscoveredRoot(serverAddress)
				.orElseThrow(() -> new NoSuchElementException("Unknown Root: " + serverAddress));
		serverManager.connectRoot(server, pin);
	}

	/**
	 * Registers and connects a discovered network printer. {@code printerId}/{@code serverAddress}
	 * are resolved against the current discovered-printers snapshot, and the owning Root must
	 * already be CONNECTED (paired) — {@link ServerManager#connectedRootForAddress} returns
	 * {@code null} otherwise.
	 *
	 * @throws NoSuchElementException if the printer isn't in the current snapshot, or its Root isn't
	 *         currently connected
	 */
	public void addNetworkPrinter(String printerId, String serverAddress)
	{
		DiscoveredPrinter printer = findDiscoveredPrinter(printerId, serverAddress)
				.orElseThrow(() -> new NoSuchElementException(
						"Unknown discovered printer: " + printerId + " on " + serverAddress));
		RegisteredServer via = serverManager.connectedRootForAddress(serverAddress);
		if (via == null)
			throw new NoSuchElementException("Root " + serverAddress + " is not currently connected");
		printerManager.connectNetwork(printer, via);
	}

	private synchronized Optional<DiscoveredServer> findDiscoveredRoot(String serverAddress)
	{
		for (DiscoveredServer root : discoveredRoots)
		{
			if (root.getServerAddress().equals(serverAddress))
				return Optional.of(root);
		}
		return Optional.empty();
	}

	private synchronized Optional<DiscoveredPrinter> findDiscoveredPrinter(String printerId, String serverAddress)
	{
		for (DiscoveredPrinter dp : discoveredPrinters)
		{
			if (dp.getPrinterID().equals(printerId) && dp.getServerAddress().equals(serverAddress))
				return Optional.of(dp);
		}
		return Optional.empty();
	}

	private void onRootDiscoveryResult(List<DiscoveredServer> roots)
	{
		synchronized (this)
		{
			discoveredRoots = roots;
		}
		fireDiscoveryChanged();
	}

	private void onNetworkPrinterDiscoveryResult(List<DiscoveredPrinter> printers)
	{
		synchronized (this)
		{
			discoveredPrinters = printers;
		}
		fireDiscoveryChanged();
	}
}
