package org.rbxslicer.printer.network.discovery;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * Manages the set of connected Robox Root print servers.
 *
 * <h3>Discovery vs. connection</h3>
 * Root servers are discovered unauthenticated by {@link ServerDiscoveryService} (UDP + whoareyou).
 * Connecting requires a per-Root PIN (validated by {@code listPrinters} returning 200). Different
 * Roots may have different PINs.
 *
 * <h3>Disconnection</h3>
 * When a Root stops responding (heartbeat {@code whoareyou} fails), it is marked
 * {@link ConnectionStatus#DISCONNECTED} and retained. Its PIN is remembered for reconnect. The
 * network-printer scan skips non-CONNECTED Roots so their printers disappear automatically.
 *
 * <h3>Threading</h3>
 * Collection and status mutations happen on the JavaFX Application Thread. Heartbeat results
 * arrive via {@link ServerHeartbeatService}'s {@code setOnSucceeded} (FX thread). Blocking I/O
 * ({@link ServerConnection#open()}, {@link ServerConnection#close()}) runs on a worker executor;
 * results are marshalled back via an FX dispatcher.
 *
 * <h3>Guice-readiness</h3>
 * Constructor injection, no static state. Add {@code @Singleton} + {@code @Inject} + module
 * binding when the module adopts Guice.
 */
public class ServerManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final ExecutorService workerExecutor;
	private final Consumer<Runnable> fxDispatcher;
	private final ObjectMapper objectMapper;

	/** {@code null} only in the package-visible test constructor. */
	private final ServerHeartbeatService heartbeatService;

	/**
	 * Persists the tracked Root set after each membership/pin-changing mutation.
	 * {@code null} disables persistence entirely.
	 */
	private final RegisteredServerStore store;

	/**
	 * Called on the FX thread with the {@link RegisteredServer} each time it transitions to
	 * {@link ConnectionStatus#DISCONNECTED} (manual disconnect or heartbeat failure).
	 * Wire to {@link org.rbxslicer.printer.manager.PrinterManager#disconnectPrintersFromServer}.
	 */
	private volatile Consumer<RegisteredServer> onRootDisconnected = root -> {};

	/**
	 * Called on the FX thread with the {@link RegisteredServer} each time it transitions to
	 * {@link ConnectionStatus#CONNECTED} (initial connect or heartbeat recovery).
	 * Wire to {@link org.rbxslicer.printer.manager.PrinterManager#reconnectPrintersFromRoot}.
	 */
	private volatile Consumer<RegisteredServer> onRootConnected = root -> {};

	/**
	 * Called on the FX thread with the {@link RegisteredServer} when it is removed via
	 * {@link #forgetRoot(RegisteredServer)}.
	 * Wire to {@link org.rbxslicer.printer.manager.PrinterManager#forgetPrintersFromServer}.
	 */
	private volatile Consumer<RegisteredServer> onRootForgotten = root -> {};

	private final Map<String, RegisteredServer> byIdentity = new HashMap<>();

	private final ObservableList<RegisteredServer> registeredRoots =
			FXCollections.observableArrayList(s -> new Observable[]{s.statusProperty()});

	private final ObservableList<RegisteredServer> registeredRootsReadOnly =
			FXCollections.unmodifiableObservableList(registeredRoots);

	// -------------------------------------------------------------------------
	// Construction
	// -------------------------------------------------------------------------

	/**
	 * Production constructor with persistence disabled. Creates a daemon worker executor and a
	 * heartbeat service.
	 */
	public ServerManager()
	{
		this(new ObjectMapper(), null);
	}

	/**
	 * Convenience production constructor with persistence disabled — see
	 * {@link #ServerManager(ObjectMapper, RegisteredServerStore)}.
	 *
	 * @param objectMapper shared mapper — inject the application's single instance in production
	 *                     (see {@link org.rbxslicer.printer.debug.PrinterManagerTestApp})
	 */
	public ServerManager(ObjectMapper objectMapper)
	{
		this(objectMapper, null);
	}

	/**
	 * @param objectMapper shared mapper — inject the application's single instance in production
	 *                     (see {@link org.rbxslicer.printer.debug.PrinterManagerTestApp})
	 * @param store        persists the tracked Root set; {@code null} disables persistence
	 */
	public ServerManager(ObjectMapper objectMapper, RegisteredServerStore store)
	{
		this(
				Executors.newCachedThreadPool(r ->
				{
					Thread t = new Thread(r, "root-connect-worker");
					t.setDaemon(true);
					return t;
				}),
				Platform::runLater,
				objectMapper,
				store,
				null /* heartbeatService initialised below */);
	}

	/**
	 * Test constructor with persistence disabled — see the 3-arg package constructor below. Inline
	 * executor + dispatcher → synchronous, no JavaFX runtime required. Heartbeat is driven
	 * externally via {@link #onHeartbeatResult(HeartbeatResult)}.
	 */
	ServerManager(
			ExecutorService workerExecutor,
			Consumer<Runnable> fxDispatcher)
	{
		this(workerExecutor, fxDispatcher, null);
	}

	/**
	 * Test constructor. Inline executor + dispatcher → synchronous, no JavaFX runtime required.
	 * Heartbeat is driven externally via {@link #onHeartbeatResult(HeartbeatResult)}.
	 */
	ServerManager(
			ExecutorService workerExecutor,
			Consumer<Runnable> fxDispatcher,
			RegisteredServerStore store)
	{
		this.workerExecutor = workerExecutor;
		this.fxDispatcher = fxDispatcher;
		this.objectMapper = new ObjectMapper();
		this.store = store;
		this.heartbeatService = null;
	}

	private ServerManager(
			ExecutorService workerExecutor,
			Consumer<Runnable> fxDispatcher,
			ObjectMapper objectMapper,
			RegisteredServerStore store,
			@SuppressWarnings("unused") Void ignored)
	{
		this.workerExecutor = workerExecutor;
		this.fxDispatcher = fxDispatcher;
		this.objectMapper = objectMapper;
		this.store = store;
		this.heartbeatService = new ServerHeartbeatService(() ->
		{
			synchronized (this)
			{
				return new ArrayList<>(byIdentity.values());
			}
		});
	}

	// -------------------------------------------------------------------------
	// Lifecycle
	// -------------------------------------------------------------------------

	/**
	 * Start the heartbeat service. Must be called on the JavaFX Application Thread.
	 */
	public void start()
	{
		if (heartbeatService != null)
		{
			heartbeatService.setOnSucceeded(e -> onHeartbeatResult(heartbeatService.getValue()));
			heartbeatService.start();
		}
		LOGGER.info("RootServerManager started");
	}

	/**
	 * Cancel the heartbeat and close all live connections. May be called from any thread.
	 */
	public void stop()
	{
		if (heartbeatService != null)
			heartbeatService.cancel();

		workerExecutor.submit(() ->
		{
			List<RegisteredServer> snapshot;
			synchronized (this)
			{
				snapshot = new ArrayList<>(byIdentity.values());
			}
			for (RegisteredServer root : snapshot)
			{
				try { root.getConnection().close(); }
				catch (Exception ex)
				{
					LOGGER.debug("close on stop for {}: {}", root.getIdentity(), ex.getMessage());
				}
			}
		});
		workerExecutor.shutdown();
		LOGGER.info("RootServerManager stopped");
	}

	// -------------------------------------------------------------------------
	// Public API
	// -------------------------------------------------------------------------

	/**
	 * Observable list of all tracked Roots (connected and disconnected).
	 * Suitable for JavaFX UI binding.
	 *
	 * @return unmodifiable observable list; mutations are driven by the manager
	 */
	public ObservableList<RegisteredServer> getRegisteredRoots()
	{
		return registeredRootsReadOnly;
	}

	/**
	 * Restores Roots persisted by a previous session (see {@link RegisteredServerStore}), each as a
	 * {@link ConnectionStatus#DISCONNECTED} entry. Call once, before {@link #start()}, on the
	 * JavaFX Application Thread.
	 *
	 * <p>The heartbeat's {@code recovered} path (see {@link #onHeartbeatResult}) probes each
	 * restored Root and reconnects it — re-validating the stored PIN via {@code open()} — once it
	 * is reachable.
	 *
	 * @param persisted Roots loaded from the injected {@link RegisteredServerStore}
	 */
	public synchronized void restore(List<PersistedServer> persisted)
	{
		for (PersistedServer ps : persisted)
		{
			String id = identityFor(ps.getDiscovered());
			if (byIdentity.containsKey(id))
				continue;

			RegisteredServer root = new RegisteredServer(id, ps.getDiscovered(), ps.getPin(),
					createConnection(ps.getDiscovered().getServerAddress(), ps.getPin()), ps.getProtocol());
			byIdentity.put(id, root);
			registeredRoots.add(root);
			LOGGER.info("Restored Root (disconnected): {}", id);
		}
	}

	/**
	 * Snapshots the tracked Root set and hands it to {@link #store}; a no-op if none was injected.
	 * Called at the end of every mutator that adds, removes, or updates the PIN of a tracked Root —
	 * not on status-only transitions (heartbeat, disconnect).
	 */
	private void persistServers()
	{
		if (store == null)
			return;

		List<PersistedServer> snapshot = new ArrayList<>();
		for (RegisteredServer root : byIdentity.values())
			snapshot.add(new PersistedServer(root.getDiscoveredRoot(), root.getPin(), root.getProtocol()));
		store.save(snapshot);
	}

	/**
	 * Set the callback fired (on the FX thread) when a Root transitions to
	 * {@link ConnectionStatus#CONNECTED}. Wire to
	 * {@link org.rbxslicer.printer.manager.PrinterManager#reconnectPrintersFromRoot}.
	 *
	 * @param callback receives the {@link RegisteredServer} that connected
	 */
	public void setOnRootConnected(Consumer<RegisteredServer> callback)
	{
		this.onRootConnected = callback;
	}

	/**
	 * Set the callback fired (on the FX thread) when a Root transitions to
	 * {@link ConnectionStatus#DISCONNECTED}. Wire to
	 * {@link org.rbxslicer.printer.manager.PrinterManager#disconnectPrintersFromServer}.
	 *
	 * @param callback receives the {@link RegisteredServer} that disconnected
	 */
	public void setOnRootDisconnected(Consumer<RegisteredServer> callback)
	{
		this.onRootDisconnected = callback;
	}

	/**
	 * Set the callback fired (on the FX thread) when a Root is removed via
	 * {@link #forgetRoot(RegisteredServer)}. Wire to
	 * {@link org.rbxslicer.printer.manager.PrinterManager#forgetPrintersFromServer}.
	 *
	 * @param callback receives the {@link RegisteredServer} being forgotten
	 */
	public void setOnRootForgotten(Consumer<RegisteredServer> callback)
	{
		this.onRootForgotten = callback;
	}

	/**
	 * Returns the currently CONNECTED {@link RegisteredServer} for the given server address, or
	 * {@code null} if no such Root is connected.
	 *
	 * <p>Used by the application at printer-connect time to resolve the object reference to store
	 * on the {@link org.rbxslicer.printer.manager.RegisteredPrinter}.
	 *
	 * @param serverAddress IP address of the Root server
	 * @return the CONNECTED Root at that address, or {@code null}
	 */
	public synchronized RegisteredServer connectedRootForAddress(String serverAddress)
	{
		for (RegisteredServer root : byIdentity.values())
		{
			if (root.getStatus() == ConnectionStatus.CONNECTED
					&& root.getDiscoveredRoot().getServerAddress().equals(serverAddress))
				return root;
		}
		return null;
	}

	/**
	 * User-initiated: connect to a Root with the given PIN. PIN is validated by calling
	 * the authenticated {@code listPrinters} endpoint (200 = OK, 401 = wrong PIN).
	 *
	 * <p>If not yet tracked, the Root is added with status {@link ConnectionStatus#CONNECTING}.
	 * If already tracked as {@link ConnectionStatus#DISCONNECTED} or
	 * {@link ConnectionStatus#ERROR}, a reconnect is attempted (PIN updated if changed).
	 * No-op if already {@link ConnectionStatus#CONNECTED} or {@link ConnectionStatus#CONNECTING}.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param discovered discovered Root to connect to
	 * @param pin        PIN for this Root server
	 */
	public synchronized void connectRoot(DiscoveredServer discovered, String pin)
	{
		String id = identityFor(discovered);
		RegisteredServer tracked = byIdentity.get(id);

		if (tracked == null)
		{
			ServerConnection conn = createConnection(discovered.getServerAddress(), pin);
			tracked = new RegisteredServer(id, discovered, pin, conn,
						PrinterServerProtocol.detect(discovered.getServerVersion()));
			tracked.setStatus(ConnectionStatus.CONNECTING);
			byIdentity.put(id, tracked);
			registeredRoots.add(tracked);
			LOGGER.info("Root added, connecting: {}", id);
			submitConnect(tracked);
		}
		else
		{
			ConnectionStatus s = tracked.getStatus();
			if (s == ConnectionStatus.DISCONNECTED || s == ConnectionStatus.ERROR)
			{
				tracked.updateInfo(discovered);
				tracked.updatePin(pin);
				tracked.updateConnection(createConnection(discovered.getServerAddress(), pin));
				tracked.setStatus(ConnectionStatus.CONNECTING);
				LOGGER.info("Root reconnect requested: {}", id);
				submitConnect(tracked);
			}
			else
			{
				LOGGER.debug("connectRoot called for {} but status is {} — ignoring", id, s);
			}
		}
		persistServers();
	}

	/**
	 * Disconnect a tracked Root. The entry is retained with status
	 * {@link ConnectionStatus#DISCONNECTED}; PIN is remembered for reconnect.
	 *
	 * <p>May be called from any thread.
	 *
	 * @param root a Root returned from {@link #getRegisteredRoots()}
	 */
	public void disconnect(RegisteredServer root)
	{
		LOGGER.info("Disconnect requested for Root {}", root.getIdentity());
		submitDisconnect(root);
	}

	/**
	 * Remove a Root entirely. Closes any live session and removes it from the tracked collection.
	 * Calling {@link #connectRoot(DiscoveredServer, String)} again re-adds it as a fresh entry.
	 *
	 * <p>No-op if the Root is not currently tracked.
	 *
	 * <p>Must be called on the JavaFX Application Thread.
	 *
	 * @param root a Root returned from {@link #getRegisteredRoots()}
	 */
	public synchronized void forgetRoot(RegisteredServer root)
	{
		if (!byIdentity.containsKey(root.getIdentity()))
			return;

		LOGGER.info("Forgetting Root: {}", root.getIdentity());
		byIdentity.remove(root.getIdentity());
		registeredRoots.remove(root);
		onRootForgotten.accept(root);
		submitClose(root);
		persistServers();
	}

	/**
	 * Returns the PIN for a connected Root server.
	 *
	 * <p>Used by {@link org.rbxslicer.printer.manager.PrinterConnectionFactory} to supply the
	 * correct PIN when building a {@link org.rbxslicer.printer.network.NetworkPrinterConnection}.
	 *
	 * @param serverAddress IP address of the Root server
	 * @return the PIN if the Root is currently tracked and CONNECTED, else {@code null}
	 */
	public synchronized String pinFor(String serverAddress)
	{
		for (RegisteredServer root : byIdentity.values())
		{
			if (root.getDiscoveredRoot().getServerAddress().equals(serverAddress)
					&& root.getStatus() == ConnectionStatus.CONNECTED)
				return root.getPin();
		}
		return null;
	}

	/**
	 * Returns authenticated targets for all currently CONNECTED Roots.
	 *
	 * <p>Consumed by
	 * {@link org.rbxslicer.printer.network.NetworkPrinterDiscoveryService} to drive the
	 * authenticated {@code listPrinters} poll.
	 *
	 * @return snapshot list of {@link ServerTarget}s (address + PIN)
	 */
	public synchronized List<ServerTarget> connectedTargets()
	{
		List<ServerTarget> targets = new ArrayList<>();
		for (RegisteredServer root : byIdentity.values())
		{
			if (root.getStatus() == ConnectionStatus.CONNECTED)
				targets.add(new ServerTarget(root.getDiscoveredRoot().getServerAddress(), root.getPin()));
		}
		return targets;
	}

	// -------------------------------------------------------------------------
	// Heartbeat callback (FX thread)
	// -------------------------------------------------------------------------

	/**
	 * Handles the result of a {@link ServerHeartbeatService} tick. Package-visible for direct
	 * invocation in unit tests.
	 *
	 * @param result failed and recovered Root identities from the heartbeat probe
	 */
	synchronized void onHeartbeatResult(HeartbeatResult result)
	{
		for (String id : result.failed())
		{
			RegisteredServer root = byIdentity.get(id);
			if (root == null || root.getStatus() != ConnectionStatus.CONNECTED)
				continue;

			LOGGER.warn("Root heartbeat: marking {} DISCONNECTED", id);
			root.setStatus(ConnectionStatus.DISCONNECTED);
			onRootDisconnected.accept(root);
			submitClose(root);
		}

		for (String id : result.recovered())
		{
			RegisteredServer root = byIdentity.get(id);
			if (root == null || root.getStatus() != ConnectionStatus.DISCONNECTED)
				continue;

			LOGGER.info("Root heartbeat: {} reachable — reconnecting", id);
			root.setStatus(ConnectionStatus.CONNECTING);
			submitConnect(root);
		}
	}

	// -------------------------------------------------------------------------
	// Submit helpers
	// -------------------------------------------------------------------------

	private void submitConnect(RegisteredServer root)
	{
		workerExecutor.submit(() ->
		{
			try
			{
				root.getConnection().open();
				fxDispatcher.accept(() ->
				{
					if (root.getStatus() == ConnectionStatus.CONNECTING)
					{
						root.setStatus(ConnectionStatus.CONNECTED);
						onRootConnected.accept(root);
					}
					else
						submitClose(root);
				});
			}
			catch (ServerConnectionException ex)
			{
				LOGGER.error("Failed to connect Root {}: {}", root.getIdentity(), ex.getMessage());
				fxDispatcher.accept(() -> root.setStatus(ConnectionStatus.ERROR));
			}
		});
	}

	private void submitDisconnect(RegisteredServer root)
	{
		workerExecutor.submit(() ->
		{
			root.getConnection().close();
			fxDispatcher.accept(() ->
			{
				root.setStatus(ConnectionStatus.DISCONNECTED);
				onRootDisconnected.accept(root);
			});
		});
	}

	/** Closes the connection on the worker executor without changing status. */
	private void submitClose(RegisteredServer root)
	{
		workerExecutor.submit(() ->
		{
			try { root.getConnection().close(); }
			catch (Exception ex)
			{
				LOGGER.debug("close for Root {}: {}", root.getIdentity(), ex.getMessage());
			}
		});
	}

	// -------------------------------------------------------------------------
	// Factory method — override in tests to inject mock connections
	// -------------------------------------------------------------------------

	/**
	 * Creates a {@link ServerConnection} for the given address and PIN. Package-private so
	 * tests can override it to inject a mock without requiring a separate factory type.
	 */
	ServerConnection createConnection(String serverAddress, String pin)
	{
		return new ServerConnection(serverAddress, pin, objectMapper);
	}

	// -------------------------------------------------------------------------
	// Identity
	// -------------------------------------------------------------------------

	/**
	 * Derives a stable string identity for a discovered Root.
	 * UUID preferred; falls back to server address.
	 */
	static String identityFor(DiscoveredServer dr)
	{
		String uuid = dr.getRootUUID();
		if (uuid != null && !uuid.isBlank())
			return uuid;
		return dr.getServerAddress();
	}
}
