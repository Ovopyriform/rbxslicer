package org.rbxslicer.printer.network.discovery;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

import com.fasterxml.jackson.databind.ObjectMapper;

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
 * Collection and status mutations happen on the injected event-dispatch thread. Heartbeat results
 * arrive via {@link ServerHeartbeatService}'s {@link ServerHeartbeatService#setOnResult} callback.
 * Blocking I/O ({@link ServerConnection#open()}, {@link ServerConnection#close()}) runs on a worker
 * executor; results are marshalled back via the event dispatcher.
 *
 * <h3>DI</h3>
 * Provided as a container-managed singleton via {@code PrinterInjectFactory}'s
 * {@code @Bean serverManager(...)} method — see that class for how its {@link ObjectMapper} and
 * {@link RegisteredServerStore} are wired.
 */
public class ServerManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	/**
	 * Consecutive heartbeat misses (~5s apart) tolerated on a CONNECTED Root before it is marked
	 * {@code DISCONNECTED} — rides out a short stall rather than cascading every printer offline.
	 */
	static final int HEARTBEAT_MISSES_BEFORE_DISCONNECT = 3;

	/** Consecutive prompt heartbeats (~60s) after which {@link RegisteredServer#isNetworkUnstable()} clears. */
	static final int HEALTHY_BEATS_TO_CLEAR_UNSTABLE = 12;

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
	private final List<Consumer<RegisteredServer>> onRootDisconnected = new CopyOnWriteArrayList<>();

	/**
	 * Called on the FX thread with the {@link RegisteredServer} each time it transitions to
	 * {@link ConnectionStatus#CONNECTED} (initial connect or heartbeat recovery).
	 * Wire to {@link org.rbxslicer.printer.manager.PrinterManager#reconnectPrintersFromServer}.
	 */
	private final List<Consumer<RegisteredServer>> onRootConnected = new CopyOnWriteArrayList<>();

	/** Fired for every CONNECTED Root that answered a heartbeat (healthy or slow). */
	private final List<Consumer<RegisteredServer>> onRootAlive = new CopyOnWriteArrayList<>();
	private final List<Consumer<RegisteredServer>> onNetworkStabilityChanged = new CopyOnWriteArrayList<>();

	/**
	 * Called on the FX thread with the {@link RegisteredServer} when it is removed via
	 * {@link #forgetRoot(RegisteredServer)}.
	 * Wire to {@link org.rbxslicer.printer.manager.PrinterManager#forgetPrintersFromServer}.
	 */
	private final List<Consumer<RegisteredServer>> onRootForgotten = new CopyOnWriteArrayList<>();

	private final Map<String, RegisteredServer> byIdentity = new HashMap<>();

	private final CopyOnWriteArrayList<RegisteredServer> registeredRoots = new CopyOnWriteArrayList<>();

	private final List<RegisteredServer> registeredRootsReadOnly =
			Collections.unmodifiableList(registeredRoots);

	/** Listeners notified whenever the tracked set or any member's status changes. */
	private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

	/**
	 * Shared across every tracked Root so {@link #removeFromRegistered} can remove the exact
	 * listener instance {@link #addToRegistered} registered — mirrors the JavaFX
	 * {@code ObservableList} extractor's "re-fire on member property change" semantics.
	 */
	private final Consumer<ConnectionStatus> onRootStatusChanged = status -> fireChange();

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
				defaultEventDispatcher(),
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

	/**
	 * Default event dispatcher for the production constructor: a single-thread daemon executor,
	 * serializing every collection/status mutation the same way a single JavaFX Application Thread
	 * used to. A GUI host (e.g. {@code rbxslicer-ui}) should inject {@code SwingUtilities::invokeLater}
	 * instead so mutations land on its own event thread.
	 */
	private static Consumer<Runnable> defaultEventDispatcher()
	{
		ExecutorService executor = Executors.newSingleThreadExecutor(r ->
		{
			Thread t = new Thread(r, "server-manager-events");
			t.setDaemon(true);
			return t;
		});
		return executor::execute;
	}

	// -------------------------------------------------------------------------
	// Lifecycle
	// -------------------------------------------------------------------------

	/**
	 * Start the heartbeat service.
	 */
	public void start()
	{
		if (heartbeatService != null)
		{
			heartbeatService.setOnResult(this::onHeartbeatResult);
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
	 * All tracked Roots (connected and disconnected).
	 *
	 * @return unmodifiable live view; mutations are driven by the manager
	 */
	public List<RegisteredServer> getRegisteredRoots()
	{
		return registeredRootsReadOnly;
	}

	/**
	 * Registers a listener notified whenever the tracked set changes (add/remove) or any tracked
	 * Root's status changes — mirrors the change signal a JavaFX {@code ObservableList} extractor
	 * would have fired.
	 *
	 * @param listener called synchronously on whatever thread the change happened on
	 */
	public void addChangeListener(Runnable listener)
	{
		changeListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addChangeListener}. */
	public void removeChangeListener(Runnable listener)
	{
		changeListeners.remove(listener);
	}

	private void fireChange()
	{
		for (Runnable listener : changeListeners)
			listener.run();
	}

	/** Adds {@code root} to the tracked collection and wires status-change → {@link #fireChange()}. */
	private void addToRegistered(RegisteredServer root)
	{
		registeredRoots.add(root);
		root.addStatusListener(onRootStatusChanged);
		fireChange();
	}

	/** Removes {@code root} from the tracked collection and unwires its status-change listener. */
	private void removeFromRegistered(RegisteredServer root)
	{
		registeredRoots.remove(root);
		root.removeStatusListener(onRootStatusChanged);
		fireChange();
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
			addToRegistered(root);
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
	 * Registers a listener fired (on the FX thread) when a Root transitions to
	 * {@link ConnectionStatus#CONNECTED}. Wire to
	 * {@link org.rbxslicer.printer.manager.PrinterManager#reconnectPrintersFromServer}.
	 *
	 * @param listener receives the {@link RegisteredServer} that connected; ignored if {@code null}
	 */
	public void addRootConnectedListener(Consumer<RegisteredServer> listener)
	{
		if (listener != null)
			onRootConnected.add(listener);
	}

	/** Removes a listener registered via {@link #addRootConnectedListener}. */
	public void removeRootConnectedListener(Consumer<RegisteredServer> listener)
	{
		onRootConnected.remove(listener);
	}

	/**
	 * Registers a listener fired (on the FX thread) when a Root transitions to
	 * {@link ConnectionStatus#DISCONNECTED}. Wire to
	 * {@link org.rbxslicer.printer.manager.PrinterManager#disconnectPrintersFromServer}.
	 *
	 * @param listener receives the {@link RegisteredServer} that disconnected; ignored if {@code null}
	 */
	public void addRootDisconnectedListener(Consumer<RegisteredServer> listener)
	{
		if (listener != null)
			onRootDisconnected.add(listener);
	}

	/** Removes a listener registered via {@link #addRootDisconnectedListener}. */
	public void removeRootDisconnectedListener(Consumer<RegisteredServer> listener)
	{
		onRootDisconnected.remove(listener);
	}

	/**
	 * Registers a listener fired (on the FX thread) when a Root is removed via
	 * {@link #forgetRoot(RegisteredServer)}. Wire to
	 * {@link org.rbxslicer.printer.manager.PrinterManager#forgetPrintersFromServer}.
	 *
	 * @param listener receives the {@link RegisteredServer} being forgotten; ignored if {@code null}
	 */
	public void addRootForgottenListener(Consumer<RegisteredServer> listener)
	{
		if (listener != null)
			onRootForgotten.add(listener);
	}

	/** Removes a listener registered via {@link #addRootForgottenListener}. */
	public void removeRootForgottenListener(Consumer<RegisteredServer> listener)
	{
		onRootForgotten.remove(listener);
	}

	/**
	 * Registers a listener fired on every heartbeat tick for each CONNECTED Root that answered
	 * (promptly or slowly) — a periodic "this Root is reachable right now" signal, used to retry
	 * printers that were declared dead during a stall. Fired on the heartbeat's own scheduler
	 * thread's dispatch, so listeners must be quick and must not block.
	 *
	 * @param listener receives the live {@link RegisteredServer}; ignored if {@code null}
	 */
	public void addRootAliveListener(Consumer<RegisteredServer> listener)
	{
		if (listener != null)
			onRootAlive.add(listener);
	}

	/** Removes a listener registered via {@link #addRootAliveListener}. */
	public void removeRootAliveListener(Consumer<RegisteredServer> listener)
	{
		onRootAlive.remove(listener);
	}

	/**
	 * Registers a listener fired when a Root's {@link RegisteredServer#isNetworkUnstable()} flag
	 * flips either way (not on every bad beat), so a host can refresh anything it derives from it.
	 *
	 * @param listener receives the live {@link RegisteredServer}; ignored if {@code null}
	 */
	public void addNetworkStabilityListener(Consumer<RegisteredServer> listener)
	{
		if (listener != null)
			onNetworkStabilityChanged.add(listener);
	}

	/** Removes a listener registered via {@link #addNetworkStabilityListener}. */
	public void removeNetworkStabilityListener(Consumer<RegisteredServer> listener)
	{
		onNetworkStabilityChanged.remove(listener);
	}

	private void fireNetworkStabilityChanged(RegisteredServer root)
	{
		for (Consumer<RegisteredServer> listener : onNetworkStabilityChanged)
			listener.accept(root);
	}

	private void fireRootConnected(RegisteredServer root)
	{
		for (Consumer<RegisteredServer> listener : onRootConnected)
			listener.accept(root);
	}

	private void fireRootDisconnected(RegisteredServer root)
	{
		for (Consumer<RegisteredServer> listener : onRootDisconnected)
			listener.accept(root);
	}

	private void fireRootForgotten(RegisteredServer root)
	{
		for (Consumer<RegisteredServer> listener : onRootForgotten)
			listener.accept(root);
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
			addToRegistered(tracked);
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
		removeFromRegistered(root);
		fireRootForgotten(root);
		submitClose(root);
		persistServers();
	}

	/**
	 * Takes one snapshot from a camera on {@code root} — see
	 * {@link ServerConnection#takeSnapshot(CameraInfo, int, int)}.
	 *
	 * <p>Blocking (up to ~20 s): call it off the event dispatcher. Deliberately not
	 * {@code synchronized} — that would hold this manager's monitor, which the heartbeat and
	 * connect paths need, for the length of a camera exposure.
	 *
	 * @throws IOException if the Root is unreachable or refuses
	 */
	public byte[] takeCameraSnapshot(RegisteredServer root, CameraInfo camera, int width, int height)
			throws IOException
	{
		return root.getConnection().takeSnapshot(camera, width, height);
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

			int misses = root.getConsecutiveHeartbeatMisses() + 1;
			root.setConsecutiveHeartbeatMisses(misses);
			root.setConsecutiveHealthyBeats(0);
			markUnstable(root, "heartbeat miss " + misses + "/" + HEARTBEAT_MISSES_BEFORE_DISCONNECT);

			if (misses < HEARTBEAT_MISSES_BEFORE_DISCONNECT)
				continue;

			LOGGER.warn("Root heartbeat: marking {} DISCONNECTED after {} consecutive misses", id, misses);
			root.setConsecutiveHeartbeatMisses(0);
			root.setStatus(ConnectionStatus.DISCONNECTED);
			fireRootDisconnected(root);
			submitClose(root);
		}

		for (String id : result.slow())
		{
			RegisteredServer root = byIdentity.get(id);
			if (root == null || root.getStatus() != ConnectionStatus.CONNECTED)
				continue;

			root.setConsecutiveHeartbeatMisses(0);
			root.setConsecutiveHealthyBeats(0);
			markUnstable(root, "slow heartbeat response");
			fireRootAlive(root);
		}

		for (String id : result.healthy())
		{
			RegisteredServer root = byIdentity.get(id);
			if (root == null || root.getStatus() != ConnectionStatus.CONNECTED)
				continue;

			root.setConsecutiveHeartbeatMisses(0);
			int healthyBeats = root.getConsecutiveHealthyBeats() + 1;
			root.setConsecutiveHealthyBeats(healthyBeats);
			if (root.isNetworkUnstable() && healthyBeats >= HEALTHY_BEATS_TO_CLEAR_UNSTABLE)
			{
				root.setNetworkUnstable(false);
				LOGGER.info("Root {} network stable again after {} consecutive healthy heartbeats",
						id, healthyBeats);
				fireNetworkStabilityChanged(root);
			}
			fireRootAlive(root);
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

	/** Sets the unstable flag, warning only on the clear→set transition (not every bad beat). */
	private void markUnstable(RegisteredServer root, String reason)
	{
		boolean transition = !root.isNetworkUnstable();
		if (transition)
			LOGGER.warn("Root {} network unstable ({}) — tolerating until {} consecutive missed heartbeats",
					root.getIdentity(), reason, HEARTBEAT_MISSES_BEFORE_DISCONNECT);
		root.setNetworkUnstable(true);
		if (transition)
			fireNetworkStabilityChanged(root);
	}

	private void fireRootAlive(RegisteredServer root)
	{
		for (Consumer<RegisteredServer> listener : onRootAlive)
			listener.accept(root);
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
				ServerConnection connection = root.getConnection();
				connection.open();
				// Best-effort and after open() has proved the PIN: a Root's cameras never decide
				// whether it connects. Read here, on the worker, so the blocking call is off the
				// dispatcher.
				List<CameraInfo> cameras = connection.listCameras();
				fxDispatcher.accept(() ->
				{
					if (root.getStatus() == ConnectionStatus.CONNECTING)
					{
						// Before CONNECTED, so Root-connected listeners already see them.
						root.setCameras(cameras);
						root.setStatus(ConnectionStatus.CONNECTED);
						fireRootConnected(root);
					}
					else
						submitClose(root);
				});
			}
			catch (ServerConnectionException ex)
			{
				// ERROR means "needs the user" (PIN rejected) and the heartbeat skips it for good; an
				// unreachable/timed-out Root is DISCONNECTED so the heartbeat's recovery path retries.
				LOGGER.error("Failed to connect Root {}: {}", root.getIdentity(), ex.getMessage());
				ConnectionStatus failed = ex.isAuthRejected() ? ConnectionStatus.ERROR : ConnectionStatus.DISCONNECTED;
				fxDispatcher.accept(() -> root.setStatus(failed));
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
				fireRootDisconnected(root);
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
