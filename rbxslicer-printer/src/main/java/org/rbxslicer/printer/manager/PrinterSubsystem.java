package org.rbxslicer.printer.manager;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.network.NetworkPrinterDiscoveryService;
import org.rbxslicer.printer.network.discovery.CameraInfo;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServerStore;
import org.rbxslicer.printer.network.discovery.ServerDiscoveryService;
import org.rbxslicer.printer.network.discovery.ServerManager;
import org.rbxslicer.printer.network.discovery.ServerTarget;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.tx.PausePrint;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.SendGCodeRequest;
import org.rbxslicer.printer.protocol.packet.tx.SetAmbientLEDColour;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.Heater;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;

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
	private final ConnectivityPreferences connectivityPreferences;

	private final List<Runnable> discoveryListeners = new CopyOnWriteArrayList<>();

	private boolean started = false;
	private boolean discovering = false;

	/** Attempts {@link #scanWithRetry} makes before giving up on a Root that keeps answering an
	 *  empty {@code listPrinters} — see that method's own Javadoc. */
	private static final int RECONCILE_SCAN_ATTEMPTS = 3;

	/**
	 * Delay between {@link #scanWithRetry}'s attempts. Package-visible test seam: set to {@code 0}
	 * so a test's mocked scan runs exactly once, deterministically — mirrors the discovery
	 * services' own period-override test constructors.
	 */
	long reconcileScanRetryMillis = 2_000L;

	/**
	 * Minimum gap between {@link #onRootAlive} retries for one Root, so a printer that stays
	 * unreachable isn't re-dialled on every 5s heartbeat. Package-visible test seam, like
	 * {@link #reconcileScanRetryMillis}.
	 */
	long deadPrinterRetryMillis = 30_000L;

	/** Per-Root time of the last {@link #onRootAlive} retry (identity → {@code System.nanoTime()}). */
	private final Map<String, Long> lastDeadPrinterRetryNanos = new ConcurrentHashMap<>();

	/**
	 * Runs {@link #onRootConnected}'s scan-then-reconcile off the event dispatcher — that work
	 * blocks on HTTP I/O. Non-null only while {@link #started}; created in {@link #start()}, shut
	 * down and nulled in {@link #stop()} — same create-on-start/shutdown-on-stop pattern as the
	 * periodic discovery services, so a stop/start cycle never throws
	 * {@code RejectedExecutionException}.
	 */
	private volatile ExecutorService rootReconcileExecutor;

	/**
	 * Supplies {@link #rootReconcileExecutor} on each {@link #start()} — a daemon single-thread
	 * executor in production; overridden by the package-visible test constructor to hand back a
	 * fixed, directly-executing {@link ExecutorService} so tests stay synchronous.
	 */
	private final java.util.function.Supplier<ExecutorService> rootReconcileExecutorFactory;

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
	private final Consumer<RegisteredServer> onRootAlive;
	private final Consumer<RegisteredServer> onNetworkStabilityChanged = this::onNetworkStabilityChanged;
	private final Consumer<RegisteredServer> onRootDisconnected;
	private final Consumer<RegisteredServer> onRootForgotten;

	@Inject
	public PrinterSubsystem(PrinterManager printerManager, ServerManager serverManager,
			ServerDiscoveryService serverDiscoveryService,
			NetworkPrinterDiscoveryService networkPrinterDiscoveryService,
			RegisteredPrinterStore printerStore, RegisteredServerStore serverStore,
			ConnectivityPreferences connectivityPreferences)
	{
		this.printerManager = printerManager;
		this.serverManager = serverManager;
		this.serverDiscoveryService = serverDiscoveryService;
		this.networkPrinterDiscoveryService = networkPrinterDiscoveryService;
		this.printerStore = printerStore;
		this.serverStore = serverStore;
		this.connectivityPreferences = connectivityPreferences;
		this.onRootConnected = this::onRootConnected;
		this.onRootAlive = this::onRootAlive;
		this.onRootDisconnected = printerManager::disconnectPrintersFromServer;
		this.onRootForgotten = printerManager::forgetPrintersFromServer;
		this.rootReconcileExecutorFactory = () -> Executors.newSingleThreadExecutor(r ->
		{
			Thread t = new Thread(r, "root-reconcile");
			t.setDaemon(true);
			return t;
		});
	}

	/**
	 * Test constructor: replaces the production daemon {@link #rootReconcileExecutor} with a
	 * directly-executing one, so {@link #onRootConnected}'s scan-then-reconcile runs synchronously
	 * on the calling thread instead of a real background thread.
	 */
	PrinterSubsystem(PrinterManager printerManager, ServerManager serverManager,
			ServerDiscoveryService serverDiscoveryService,
			NetworkPrinterDiscoveryService networkPrinterDiscoveryService,
			RegisteredPrinterStore printerStore, RegisteredServerStore serverStore,
			ConnectivityPreferences connectivityPreferences, ExecutorService rootReconcileExecutorForTest)
	{
		this.printerManager = printerManager;
		this.serverManager = serverManager;
		this.serverDiscoveryService = serverDiscoveryService;
		this.networkPrinterDiscoveryService = networkPrinterDiscoveryService;
		this.printerStore = printerStore;
		this.serverStore = serverStore;
		this.connectivityPreferences = connectivityPreferences;
		this.onRootConnected = this::onRootConnected;
		this.onRootAlive = this::onRootAlive;
		this.onRootDisconnected = printerManager::disconnectPrintersFromServer;
		this.onRootForgotten = printerManager::forgetPrintersFromServer;
		this.rootReconcileExecutorFactory = () -> rootReconcileExecutorForTest;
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
		serverManager.addRootAliveListener(onRootAlive);
		serverManager.addNetworkStabilityListener(onNetworkStabilityChanged);
		serverManager.addRootDisconnectedListener(onRootDisconnected);
		serverManager.addRootForgottenListener(onRootForgotten);

		rootReconcileExecutor = rootReconcileExecutorFactory.get();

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
		serverManager.removeRootAliveListener(onRootAlive);
		serverManager.removeNetworkStabilityListener(onNetworkStabilityChanged);
		lastDeadPrinterRetryNanos.clear();
		serverManager.removeRootDisconnectedListener(onRootDisconnected);
		serverManager.removeRootForgottenListener(onRootForgotten);

		if (rootReconcileExecutor != null)
		{
			rootReconcileExecutor.shutdownNow();
			rootReconcileExecutor = null;
		}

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

	/**
	 * @return {@code true} if {@code dp} is already tracked — delegates to
	 *         {@link PrinterManager#isRegistered(DiscoveredPrinter)}. Intended for a discovery UI to
	 *         filter an already-registered printer out of a "discovered" list.
	 */
	public boolean isRegistered(DiscoveredPrinter dp)
	{
		return printerManager.isRegistered(dp);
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
	 * As {@link #addVirtualPrinter(String, String)}, fitting {@code headId} rather than the
	 * model's first compatible head — delegates to
	 * {@link PrinterManager#connectVirtual(String, String, String)}.
	 *
	 * @param headId print head id, or {@code null} for the model's default
	 * @throws IllegalArgumentException if {@code model} or {@code headId} is unknown, or the head
	 *                                  isn't compatible with the model
	 * @return the newly tracked printer
	 */
	public RegisteredPrinter addVirtualPrinter(String model, String displayName, String headId)
	{
		return printerManager.connectVirtual(model, displayName, headId);
	}

	/**
	 * Fits {@code headId} to a virtual printer — delegates to
	 * {@link PrinterManager#setVirtualHead}.
	 *
	 * @throws IllegalArgumentException if {@code printer} isn't a tracked virtual printer, or the
	 *                                  head is unknown or incompatible with its model
	 */
	public void setVirtualHead(RegisteredPrinter printer, String headId)
	{
		printerManager.setVirtualHead(printer, headId);
	}

	/**
	 * Loads {@code materialId} (or empties the reel, if {@code null}) on a virtual printer —
	 * delegates to {@link PrinterManager#setVirtualReel}, applying the caller's
	 * {@code enforceHardened} preference (see {@link PrintingPreferences}).
	 *
	 * @throws IllegalArgumentException if {@code printer} isn't a tracked virtual printer, the
	 *                                  material is unknown, or the hardened-head rule is violated
	 */
	public void setVirtualReel(RegisteredPrinter printer, int reelNumber, String materialId, boolean enforceHardened)
	{
		printerManager.setVirtualReel(printer, reelNumber, materialId, enforceHardened);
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

	// -------------------------------------------------------------------------
	// Camera
	// -------------------------------------------------------------------------

	/**
	 * The camera a printer can be watched through: the first camera its owning Root reported when
	 * it connected. A camera belongs to the Root, not the printer — every printer behind that Root
	 * shares it. Empty for a USB or virtual printer, a Root with no camera, and a Root that is not
	 * currently {@code CONNECTED} (its cameras are dropped when it leaves that state).
	 */
	public Optional<CameraInfo> camera(RegisteredPrinter printer)
	{
		RegisteredServer root = printer.getConnectedVia();
		if (root == null)
			return Optional.empty();
		return root.getCameras().stream().findFirst();
	}

	/**
	 * Takes one snapshot from the printer's {@linkplain #camera camera} at the given size.
	 *
	 * <p><b>Blocking</b> — up to ~20 s while the Root's camera script runs. Call it off the UI and
	 * event-dispatch threads.
	 *
	 * @return the JPEG bytes
	 * @throws IllegalStateException if the printer has no camera
	 * @throws IOException if the Root is unreachable or refuses (wrong PIN, camera unplugged, the
	 *         snapshot script failed — the Root answers a bare 500 for all of them)
	 */
	public byte[] takeCameraSnapshot(RegisteredPrinter printer, int width, int height) throws IOException
	{
		CameraInfo camera = camera(printer)
				.orElseThrow(() -> new IllegalStateException("Printer " + printer.getIdentity() + " has no camera"));
		return serverManager.takeCameraSnapshot(printer.getConnectedVia(), camera, width, height);
	}

	// -------------------------------------------------------------------------
	// Light commands
	// -------------------------------------------------------------------------

	/** Ambient LED payloads are bare {@code RRGGBB} (no {@code #}, no alpha) — see {@link SetAmbientLEDColour}. */
	private static final String LED_OFF = "000000";
	private static final String LED_WHITE = "FFFFFF";

	/** The head light is a plain gcode on/off; the printer neither acks state nor reports it. */
	private static final String HEAD_LIGHT_ON_GCODE = "M129";
	private static final String HEAD_LIGHT_OFF_GCODE = "M128";

	/**
	 * Sets the chamber (ambient LED) light. {@code on} lights it at the printer's own colour
	 * ({@link DiscoveredPrinter#getColourHex()}, white if the printer hasn't reported one);
	 * {@code on} with {@code daylight} lights it white; off is black. {@code daylight} is ignored
	 * when {@code on} is false.
	 *
	 * <p>The returned future carries the {@link LightState} now recorded for the printer, and
	 * completes only after the printer acknowledged the packet — the recorded state is not touched
	 * on a failed send. Fails with {@link IllegalStateException} (synchronously) if the printer
	 * isn't {@code CONNECTED}.
	 *
	 * @param printer the printer to command
	 * @param on      whether the chamber light should be on
	 * @param daylight whether, when on, it should be white rather than the printer's colour
	 */
	public CompletableFuture<LightState> setChamberLight(RegisteredPrinter printer, boolean on, boolean daylight)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);

		String printerColour = printer.getDiscoveredPrinter().getColourHex();
		String rgb = !on ? LED_OFF
				: daylight || printerColour == null || printerColour.isBlank() ? LED_WHITE
				: printerColour;
		SetAmbientLEDColour packet = (SetAmbientLEDColour) RoboxTxPacketFactory
				.createPacket(TxPacketTypeEnum.SET_AMBIENT_LED_COLOUR);
		packet.setLEDColour(rgb);

		return channel.send(packet).thenApply(response ->
		{
			if (response instanceof AckResponse ack && ack.isError())
				throw new CompletionException(new IllegalStateException(
						"Printer rejected the chamber light command: " + ack.getFirmwareErrors()));
			return printer.updateLights(lights -> lights.withChamber(on, daylight));
		});
	}

	/**
	 * Sets the print head's light ({@code M129}/{@code M128}). Same contract as
	 * {@link #setChamberLight}: the recorded {@link LightState} only changes once the send
	 * succeeded, and a printer that isn't {@code CONNECTED} fails synchronously with
	 * {@link IllegalStateException}.
	 *
	 * @param printer the printer to command
	 * @param on      whether the head light should be on
	 */
	public CompletableFuture<LightState> setHeadLight(RegisteredPrinter printer, boolean on)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);

		SendGCodeRequest packet = (SendGCodeRequest) RoboxTxPacketFactory
				.createPacket(TxPacketTypeEnum.EXECUTE_GCODE);
		packet.setMessagePayload((on ? HEAD_LIGHT_ON_GCODE : HEAD_LIGHT_OFF_GCODE) + "\n");

		return channel.send(packet).thenApply(response -> printer.updateLights(lights -> lights.withHead(on)));
	}

	// -------------------------------------------------------------------------
	// Heater commands
	// -------------------------------------------------------------------------

	/** Highest bed target the host will command; the head library has no equivalent of a nozzle's maximum. */
	static final int MAX_BED_TARGET_C = 150;

	/** Highest chamber target the host will command. */
	static final int MAX_AMBIENT_TARGET_C = 60;

	/**
	 * Sets one heater's target without changing whether it is on: {@code M104 S|T<t>} for a nozzle
	 * ({@code M103} while that nozzle is in {@code FIRST_LAYER} mode, so the adjustment lands on the
	 * target actually being held), {@code M140 S<t>} for the bed ({@code M139} in {@code FIRST_LAYER}
	 * — legacy always sent {@code M140} and so edited the wrong target), {@code M170 S<t>} for the
	 * chamber. A positive {@code celsius} is remembered as the heater's last target
	 * ({@link RegisteredPrinter#getLastHeaterTarget}) once the printer acked.
	 *
	 * <p>Fails synchronously with {@link IllegalStateException} if the printer isn't
	 * {@code CONNECTED} or isn't idle, and with {@link IllegalArgumentException} for a negative or
	 * over-limit target (a nozzle's limit is its head's {@code maximumTemperatureC}) or a nozzle the
	 * fitted head doesn't have.
	 *
	 * @param printer the printer to command
	 * @param heater  which heater
	 * @param celsius the target in degrees Celsius; 0 is accepted and leaves the heater with no target
	 */
	public CompletableFuture<Void> setHeaterTarget(RegisteredPrinter printer, Heater heater, int celsius)
	{
		PrinterCommsChannel channel = requireHeaterChannel(printer, heater, celsius);
		return sendHeaterTarget(channel, printer, heater, celsius);
	}

	/**
	 * Switches a nozzle or the bed on or off. Off is {@code M104 S0}/{@code T0}/{@code M140 S0}; on
	 * first sets {@code onTarget} (a legacy-style off zeroes the firmware's stored target, so a bare
	 * {@code M104 S} afterwards would "turn on" at 0°) and then sends the bare
	 * {@code M104 S}/{@code T}/{@code M140} that puts the heater in its normal mode.
	 *
	 * <p>Same failure contract as {@link #setHeaterTarget}; additionally {@link Heater#AMBIENT} is
	 * rejected with {@link IllegalArgumentException} (the chamber is automatic), and so is an
	 * {@code onTarget} that isn't positive when turning on.
	 *
	 * @param printer  the printer to command
	 * @param heater   a nozzle or the bed
	 * @param on       whether the heater should be on
	 * @param onTarget the target to heat to when turning on; ignored when turning off
	 */
	public CompletableFuture<Void> setHeaterOn(RegisteredPrinter printer, Heater heater, boolean on, int onTarget)
	{
		if (heater == Heater.AMBIENT)
			throw new IllegalArgumentException("The chamber has no on/off: it is automatic");
		if (on && onTarget <= 0)
			throw new IllegalArgumentException("No target to heat to: " + onTarget);

		PrinterCommsChannel channel = requireHeaterChannel(printer, heater, on ? onTarget : 0);
		if (!on)
			return sendGCode(channel, heaterGCode(heater, null, 0), "switch " + heater + " off")
					.thenRun(() -> printer.applyCommanded(state -> withHeaterMode(state, heater, HeaterMode.OFF, 0)));

		return sendHeaterTarget(channel, printer, heater, onTarget).thenCompose(ignored ->
				sendGCode(channel, heater == Heater.BED ? "M140" : heaterGCode(heater, null, -1), "switch " + heater + " on"))
				.thenRun(() -> printer.applyCommanded(state -> withHeaterMode(state, heater, HeaterMode.NORMAL, onTarget)));
	}

	private CompletableFuture<Void> sendHeaterTarget(PrinterCommsChannel channel, RegisteredPrinter printer,
			Heater heater, int celsius)
	{
		HeaterMode mode = heaterMode(printer.getState(), heater);
		return sendGCode(channel, heaterGCode(heater, mode, celsius), "set " + heater + " target")
				.thenRun(() ->
				{
					printer.recordHeaterTarget(heater, celsius);
					printer.applyCommanded(state -> withHeaterTarget(state, heater, mode, celsius));
				});
	}

	/**
	 * Validates a heater command and returns the channel to send it on. The argument checks that
	 * need only the arguments run first, then the connection/idle state, then those that need the
	 * fitted head.
	 */
	private static PrinterCommsChannel requireHeaterChannel(RegisteredPrinter printer, Heater heater, int celsius)
	{
		if (celsius < 0)
			throw new IllegalArgumentException("Target must not be negative: " + celsius);
		if (heater == Heater.BED && celsius > MAX_BED_TARGET_C)
			throw new IllegalArgumentException("Bed target above " + MAX_BED_TARGET_C + "°C: " + celsius);
		if (heater == Heater.AMBIENT && celsius > MAX_AMBIENT_TARGET_C)
			throw new IllegalArgumentException("Chamber target above " + MAX_AMBIENT_TARGET_C + "°C: " + celsius);

		PrinterCommsChannel channel = requireConnectedChannel(printer);
		PrinterState state = printer.getState();
		if (!state.isIdle())
			throw new IllegalStateException("Printer is not idle: " + printer.getIdentity());

		if (heater.isNozzle())
		{
			int index = heater == Heater.NOZZLE_0 ? 0 : 1;
			var heaters = state.getHead().getHead()
					.orElseThrow(() -> new IllegalStateException("No known print head fitted: " + printer.getIdentity()))
					.getNozzleHeaters();
			if (index >= heaters.size())
				throw new IllegalArgumentException("The fitted head has no " + heater);
			int max = heaters.get(index).getMaximumTemperatureC();
			if (celsius > max)
				throw new IllegalArgumentException(heater + " target above the head's " + max + "°C maximum: " + celsius);
		}
		return channel;
	}

	/** The state as the printer will report it once it has applied a new target — see {@link RegisteredPrinter#applyCommanded}. */
	private static PrinterState withHeaterTarget(PrinterState state, Heater heater, HeaterMode mode, int celsius)
	{
		boolean firstLayer = mode == HeaterMode.FIRST_LAYER;
		return switch (heater)
		{
			case NOZZLE_0 -> state.withNozzle0(retarget(state.getNozzle0(), firstLayer, celsius));
			case NOZZLE_1 -> state.withNozzle1(retarget(state.getNozzle1(), firstLayer, celsius));
			case BED -> state.withBed(retarget(state.getBed(), firstLayer, celsius));
			case AMBIENT -> state.withAmbientTargetTemperature(celsius);
		};
	}

	private static HeaterState retarget(HeaterState heater, boolean firstLayer, int celsius)
	{
		return firstLayer ? heater.withFirstLayerTarget(celsius) : heater.withTarget(celsius);
	}

	/** The state as the printer will report it once a nozzle or the bed is switched on or off. */
	private static PrinterState withHeaterMode(PrinterState state, Heater heater, HeaterMode mode, int target)
	{
		return switch (heater)
		{
			case NOZZLE_0 -> state.withNozzle0(state.getNozzle0().withMode(mode).withTarget(target));
			case NOZZLE_1 -> state.withNozzle1(state.getNozzle1().withMode(mode).withTarget(target));
			case BED -> state.withBed(state.getBed().withMode(mode).withTarget(target));
			case AMBIENT -> state;
		};
	}

	private static HeaterMode heaterMode(PrinterState state, Heater heater)
	{
		return switch (heater)
		{
			case NOZZLE_0 -> state.getNozzle0().getMode();
			case NOZZLE_1 -> state.getNozzle1().getMode();
			case BED -> state.getBed().getMode();
			case AMBIENT -> null;
		};
	}

	/**
	 * The gcode for one heater. A negative {@code celsius} means "no value" — the bare form that
	 * turns a nozzle on at its stored target.
	 */
	private static String heaterGCode(Heater heater, HeaterMode mode, int celsius)
	{
		String value = celsius < 0 ? "" : Integer.toString(celsius);
		boolean firstLayer = mode == HeaterMode.FIRST_LAYER;
		return switch (heater)
		{
			case NOZZLE_0 -> (firstLayer ? "M103 S" : "M104 S") + value;
			case NOZZLE_1 -> (firstLayer ? "M103 T" : "M104 T") + value;
			case BED -> (firstLayer ? "M139 S" : "M140 S") + value;
			case AMBIENT -> "M170 S" + value;
		};
	}

	// -------------------------------------------------------------------------
	// Filament eject
	// -------------------------------------------------------------------------

	/** {@code M121 <axis>} ejects the filament on one extruder — legacy {@code GCodeConstants.ejectFilament}. */
	private static final String EJECT_FILAMENT_GCODE = "M121";

	/** Extruder 0 is axis {@code E}, extruder 1 is axis {@code D} — legacy {@code HardwarePrinter}'s extruder list. */
	private static final String[] EXTRUDER_AXIS_LETTERS = { "E", "D" };

	/**
	 * Ejects the filament on one extruder ({@code M121 E} / {@code M121 D}). The firmware then
	 * reports {@code UNLOADING_FILAMENT_E}/{@code _D} as its busy status until it's done, which is
	 * how a host sees the eject in flight.
	 *
	 * <p>The returned future completes once the printer acknowledged the command — the eject itself
	 * is still running at that point — and fails if the ack carries a firmware error. Fails
	 * synchronously with {@link IllegalStateException} if the printer isn't {@code CONNECTED}, isn't
	 * idle, or that extruder has no filament loaded ({@link PrinterState#isFilamentLoaded}, legacy's
	 * {@code canEject}), and with {@link IllegalArgumentException} for an extruder other than 0/1.
	 *
	 * @param printer  the printer to command
	 * @param extruder 0 for the {@code E} extruder (reel 0), 1 for {@code D} (reel 1)
	 */
	public CompletableFuture<Void> ejectFilament(RegisteredPrinter printer, int extruder)
	{
		if (extruder < 0 || extruder >= EXTRUDER_AXIS_LETTERS.length)
			throw new IllegalArgumentException("No such extruder: " + extruder);

		PrinterCommsChannel channel = requireConnectedChannel(printer);
		PrinterState state = printer.getState();
		if (!state.isIdle())
			throw new IllegalStateException("Printer is not idle: " + printer.getIdentity());
		if (!state.isFilamentLoaded(extruder))
			throw new IllegalStateException("No filament loaded on extruder " + extruder + ": " + printer.getIdentity());

		SendGCodeRequest packet = (SendGCodeRequest) RoboxTxPacketFactory
				.createPacket(TxPacketTypeEnum.EXECUTE_GCODE);
		packet.setMessagePayload(EJECT_FILAMENT_GCODE + " " + EXTRUDER_AXIS_LETTERS[extruder] + "\n");
		return sendAcked(channel, packet, "eject filament on extruder " + extruder);
	}

	// -------------------------------------------------------------------------
	// Axis jog
	// -------------------------------------------------------------------------

	/**
	 * Moves one axis of the print head by a relative distance: {@code G91}, {@code G0 <axis><mm>},
	 * {@code G90}, each as its own {@code EXECUTE_GCODE} packet (legacy {@code HardwarePrinter#jogAxis}
	 * sent the first two and never switched back).
	 *
	 * <p>{@code G90} is sent <em>even if</em> the move was rejected, so a failed jog can never leave
	 * the firmware in relative mode; the returned future then fails with the move's own error (or
	 * {@code G90}'s, if the move succeeded). It completes once the printer acknowledged {@code G90} —
	 * the move itself is queued in the firmware and may still be running.
	 *
	 * <p>Fails synchronously with {@link IllegalStateException} if the printer isn't
	 * {@code CONNECTED} or isn't idle (a jog mid-job would corrupt the print), and with
	 * {@link IllegalArgumentException} for an axis other than X/Y/Z or a zero/non-finite distance.
	 * No travel limit is applied here — the firmware clamps to its own soft limits (untested on real
	 * hardware).
	 *
	 * @param printer the printer to command
	 * @param axis    {@code 'X'}, {@code 'Y'} or {@code 'Z'}, case-insensitive
	 * @param mm      the signed distance in millimetres
	 */
	public CompletableFuture<Void> jogAxis(RegisteredPrinter printer, char axis, double mm)
	{
		char letter = Character.toUpperCase(axis);
		if (letter != 'X' && letter != 'Y' && letter != 'Z')
			throw new IllegalArgumentException("No such axis: " + axis);
		if (!Double.isFinite(mm) || mm == 0)
			throw new IllegalArgumentException("Jog distance must be finite and non-zero: " + mm);

		PrinterCommsChannel channel = requireConnectedChannel(printer);
		if (!printer.getState().isIdle())
			throw new IllegalStateException("Printer is not idle: " + printer.getIdentity());

		String distance = java.math.BigDecimal.valueOf(mm).setScale(2, java.math.RoundingMode.HALF_UP)
				.stripTrailingZeros().toPlainString();
		String what = "jog " + letter + distance;

		CompletableFuture<Void> move = sendGCode(channel, "G91", what)
				.thenCompose(ignored -> sendGCode(channel, "G0 " + letter + distance, what))
				.thenRun(() -> markCommandPending(printer));
		return move.handle((ok, moveError) -> moveError).thenCompose(moveError ->
				sendGCode(channel, "G90", what).handle((ok, restoreError) ->
				{
					Throwable failure = moveError != null ? moveError : restoreError;
					if (failure != null)
						throw failure instanceof CompletionException ce ? ce : new CompletionException(failure);
					return null;
				}));
	}

	/**
	 * Marks a just-acked motion command as pending on {@code printer} — see
	 * {@link RegisteredPrinter#beginCommand()}. Skipped for a state-push printer (virtual): its pushed
	 * state is already authoritative and it is never polled, so a pending flag would never settle.
	 */
	private static void markCommandPending(RegisteredPrinter printer)
	{
		if (printer.getChannel().getConnection() instanceof IStatePushSource)
			return;
		printer.beginCommand();
	}

	/** Sends one gcode line as an {@code EXECUTE_GCODE} packet; fails if the ack carries a firmware error. */
	private static CompletableFuture<Void> sendGCode(PrinterCommsChannel channel, String gcode, String what)
	{
		SendGCodeRequest packet = (SendGCodeRequest) RoboxTxPacketFactory
				.createPacket(TxPacketTypeEnum.EXECUTE_GCODE);
		packet.setMessagePayload(gcode + "\n");
		return sendAcked(channel, packet, what + " (" + gcode + ")");
	}

	// -------------------------------------------------------------------------
	// Print jobs
	// -------------------------------------------------------------------------

	/** Printer identity → the cancel flag of its job transfer, while one is in flight. */
	private final Map<String, AtomicBoolean> transfersInFlight = new ConcurrentHashMap<>();

	/** Runs the blocking Root steps (SFTP upload, HTTP) of a network print job, off every printer's comms channel. */
	private final ExecutorService printJobExecutor = Executors.newCachedThreadPool(daemonThreads("print-job"));

	/** Polls for a cancelled print to settle; a core thread that times out, so an idle subsystem holds none. */
	private final ScheduledThreadPoolExecutor printJobScheduler = newTimedOutScheduler("print-job-wait");

	/** How long {@link #cancelPrint} waits for the printer to go idle after the abort. Package-visible test seam. */
	long cancelIdleTimeoutMillis = 60_000L;

	private static final long CANCEL_IDLE_POLL_MILLIS = 250L;

	/**
	 * Sends a sliced, post-processed job to a printer and starts it, the way legacy printed:
	 * <ul>
	 *   <li><b>USB / virtual:</b> {@link FilamentScalarNeutraliser}, {@link MaterialTemperatureLoader}, then
	 *       {@code SEND_PRINT_FILE_START}, the gcode as {@code DATA_FILE_CHUNK}s, {@code END_OF_DATA_FILE},
	 *       and {@code INITIATE_PRINT}.</li>
	 *   <li><b>Root:</b> the connection's {@link IRootPrintJobHost}: the statistics, then the whole file
	 *       over SFTP, then neutralisation and the material temperatures through the packet tunnel, then
	 *       {@code remoteControl/printJob}
	 *       — the Root then streams the file to its own printer. Streaming it through the tunnel instead
	 *       would cost one HTTP round trip per 512 characters.</li>
	 * </ul>
	 *
	 * <p>Unlike legacy, which sent {@code INITIATE_PRINT} once the second chunk was out so the
	 * printer printed while the rest was still arriving, the print is started only after the whole
	 * file is on the printer: a transfer that dies part-way can't starve a running print, so no
	 * resume-from-sequence logic is needed.
	 *
	 * <p>The returned future completes when the printer has been told to start (the print itself is
	 * then running); it fails with a {@link java.util.concurrent.CancellationException} if
	 * {@link #cancelPrint} stopped the transfer, and otherwise with the cause (a firmware error in
	 * an ack, an unreachable Root, an unreadable file). Fails synchronously with
	 * {@link IllegalStateException} if the printer isn't {@code CONNECTED}, isn't idle, or is already
	 * being sent a job. {@code progress} is called from a worker thread.
	 *
	 * @param printer  the printer to print on
	 * @param job      the job to send
	 * @param progress notified as the transfer advances
	 */
	public CompletableFuture<Void> startPrintJob(RegisteredPrinter printer, PrintJobRequest job,
			Consumer<PrintJobProgress> progress)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);
		if (!printer.getState().isIdle())
			throw new IllegalStateException("Printer is not idle: " + printer.getIdentity());

		AtomicBoolean cancelled = new AtomicBoolean();
		if (transfersInFlight.putIfAbsent(printer.getIdentity(), cancelled) != null)
			throw new IllegalStateException("A print job is already being sent to " + printer.getIdentity());

		CompletableFuture<Void> sent;
		try
		{
			sent = channel.getConnection() instanceof IRootPrintJobHost host
					? sendJobToRoot(printer, channel, host, job, cancelled, progress)
					: sendJobOverSerial(printer, channel, job, cancelled, progress);
		}
		catch (RuntimeException ex)
		{
			transfersInFlight.remove(printer.getIdentity(), cancelled);
			throw ex;
		}
		return sent.whenComplete((ok, error) -> transfersInFlight.remove(printer.getIdentity(), cancelled));
	}

	private CompletableFuture<Void> sendJobOverSerial(RegisteredPrinter printer, PrinterCommsChannel channel,
			PrintJobRequest job, AtomicBoolean cancelled, Consumer<PrintJobProgress> progress)
	{
		String what = "print job " + job.jobId();
		return neutralise(channel, job)
				.thenCompose(ignored -> loadMaterialTemperatures(printer, channel, job))
				.thenCompose(ignored -> streamJobFile(channel, job, cancelled, progress))
				.thenCompose(ignored ->
				{
					progress.accept(new PrintJobProgress(PrintJobProgress.Phase.STARTING, 1.0));
					return initiatePrint(channel, job.jobId(), what);
				})
				.thenRun(() -> markJobStarted(printer, job));
	}

	private static CompletableFuture<Void> streamJobFile(PrinterCommsChannel channel, PrintJobRequest job,
			AtomicBoolean cancelled, Consumer<PrintJobProgress> progress)
	{
		BufferedReader reader;
		try
		{
			// Latin-1: every byte maps to a char, so a stray non-UTF-8 byte in a comment can't fail the read.
			reader = Files.newBufferedReader(job.gcodeFile(), StandardCharsets.ISO_8859_1);
		}
		catch (IOException ex)
		{
			return CompletableFuture.failedFuture(ex);
		}

		try
		{
			return DataFileStreamer.stream(channel, TxPacketTypeEnum.SEND_PRINT_FILE_START, job.jobId(),
					"print job " + job.jobId(), reader.lines().iterator(), job.totalLines(), cancelled::get,
					fraction -> progress.accept(new PrintJobProgress(PrintJobProgress.Phase.TRANSFERRING, fraction)))
					.whenComplete((ok, error) -> closeQuietly(reader));
		}
		catch (RuntimeException ex)
		{
			closeQuietly(reader);
			throw ex;
		}
	}

	private CompletableFuture<Void> sendJobToRoot(RegisteredPrinter printer, PrinterCommsChannel channel,
			IRootPrintJobHost host, PrintJobRequest job, AtomicBoolean cancelled, Consumer<PrintJobProgress> progress)
	{
		if (job.statisticsJson() == null)
			throw new IllegalArgumentException("A job sent to a Root needs its statistics");

		return CompletableFuture.runAsync(() ->
		{
			try
			{
				long size = Files.size(job.gcodeFile());
				host.sendStatistics(job.statisticsJson());
				throwIfCancelled(cancelled, job);

				host.uploadJobFile(job.jobId(), job.gcodeFile(), bytes -> progress.accept(new PrintJobProgress(
						PrintJobProgress.Phase.TRANSFERRING, size > 0 ? Math.min(1.0, (double) bytes / size) : 1.0)),
						cancelled::get);
				throwIfCancelled(cancelled, job);

				neutralise(channel, job).join();
				loadMaterialTemperatures(printer, channel, job).join();
				throwIfCancelled(cancelled, job);

				progress.accept(new PrintJobProgress(PrintJobProgress.Phase.STARTING, 1.0));
				host.startPrintJob(job.jobId());
			}
			catch (PrinterConnectionException | IOException ex)
			{
				throwIfCancelled(cancelled, job);
				throw new CompletionException(ex);
			}
		}, printJobExecutor).thenRun(() -> markJobStarted(printer, job));
	}

	private static void throwIfCancelled(AtomicBoolean cancelled, PrintJobRequest job)
	{
		if (cancelled.get())
			throw new CancellationException("Print job " + job.jobId() + " cancelled");
	}

	/** Neutralises the firmware's own filament scalars — see {@link FilamentScalarNeutraliser}'s ordering contract. */
	private static CompletableFuture<Void> neutralise(PrinterCommsChannel channel, PrintJobRequest job)
	{
		return FilamentScalarNeutraliser.neutralise(channel,
				job.extruderE().diameterMm(), job.extruderE().fitted(),
				job.extruderD().diameterMm(), job.extruderD().fitted());
	}

	/** Loads the job's material temperatures — see {@link MaterialTemperatureLoader}'s ordering contract. */
	private static CompletableFuture<Void> loadMaterialTemperatures(RegisteredPrinter printer, PrinterCommsChannel channel,
			PrintJobRequest job)
	{
		return MaterialTemperatureLoader.load(channel, printer.getState(), job.extruderE(), job.extruderD());
	}

	/** The printer has been told to start: show the job as running at once, rather than at the next poll. */
	private static void markJobStarted(RegisteredPrinter printer, PrintJobRequest job)
	{
		printer.applyCommanded(state -> state.withRunningPrintJobID(job.jobId()));
		markCommandPending(printer);
	}

	private static void closeQuietly(BufferedReader reader)
	{
		try
		{
			reader.close();
		}
		catch (IOException ex)
		{
			LOGGER.debug("Closing print job file failed: {}", ex.getMessage());
		}
	}

	/**
	 * Pauses the running print ({@code PAUSE_RESUME_PRINT "1"}). Works the same over USB and a Root
	 * (the packet tunnels through). Fails synchronously with {@link IllegalStateException} if the
	 * printer isn't {@code CONNECTED}, has no job running, or is already paused.
	 */
	public CompletableFuture<Void> pausePrint(RegisteredPrinter printer)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);
		PrinterState state = printer.getState();
		boolean running = state.getRunningPrintJobID() != null && !state.getRunningPrintJobID().isBlank();
		boolean notPaused = state.getPauseStatus() == PauseStatus.NOT_PAUSED
				|| state.getPauseStatus() == PauseStatus.RESUME_PENDING;
		if (!running || !notPaused)
			throw new IllegalStateException("Printer can't be paused: " + printer.getIdentity());

		PausePrint packet = (PausePrint) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.PAUSE_RESUME_PRINT);
		packet.setPause();
		return sendAcked(channel, packet, "pause print").thenRun(() -> markCommandPending(printer));
	}

	/**
	 * Resumes a paused print ({@code PAUSE_RESUME_PRINT "0"}). Fails synchronously with
	 * {@link IllegalStateException} if the printer isn't {@code CONNECTED} or isn't paused. Unlike
	 * legacy's {@code canResume} this does not also require filament on every used extruder.
	 */
	public CompletableFuture<Void> resumePrint(RegisteredPrinter printer)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);
		PauseStatus pause = printer.getState().getPauseStatus();
		if (pause != PauseStatus.PAUSED && pause != PauseStatus.PAUSE_PENDING && pause != PauseStatus.SELFIE_PAUSE)
			throw new IllegalStateException("Printer isn't paused: " + printer.getIdentity());

		PausePrint packet = (PausePrint) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.PAUSE_RESUME_PRINT);
		packet.setResume();
		return sendAcked(channel, packet, "resume print").thenRun(() -> markCommandPending(printer));
	}

	/**
	 * Cancels a print — or a transfer still on its way to the printer — the way legacy did.
	 * Any {@link #startPrintJob} in flight for this printer is stopped first.
	 * <p>A print can only be cancelled once it is {@link PauseStatus#PAUSED}; a transfer still on its way
	 * to the printer has nothing to pause yet, so it is cancellable regardless. Fails synchronously with
	 * {@link IllegalStateException} (nothing sent) if the printer isn't {@code CONNECTED}, or isn't
	 * paused and has no transfer in flight.
	 * <ul>
	 *   <li><b>Root:</b> {@code remoteControl/cancel}; the Root runs the whole sequence itself.</li>
	 *   <li><b>USB / virtual:</b> bed and nozzle heaters off, {@code ABORT_PRINT}, wait for the printer
	 *       to report idle (bounded by {@link #cancelIdleTimeoutMillis}), then run the cancel macro as
	 *       an SD-card job.</li>
	 * </ul>
	 *
	 * @param printer         the printer to cancel on
	 * @param abortJobId      the cancel macro's 16-character job id (e.g. {@code MacroId#getMacroJobId()}
	 *                        for {@code abort_print}); unused for a Root
	 * @param abortMacroLines the expanded cancel macro; empty to skip it; unused for a Root
	 * @param safetyOn        whether safety features are enabled; only a Root needs it, to pick the macro variant
	 */
	public CompletableFuture<Void> cancelPrint(RegisteredPrinter printer, String abortJobId,
			List<String> abortMacroLines, boolean safetyOn)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);
		AtomicBoolean transfer = transfersInFlight.get(printer.getIdentity());
		if (transfer == null && printer.getState().getPauseStatus() != PauseStatus.PAUSED)
			throw new IllegalStateException("Print must be paused before it can be cancelled: " + printer.getIdentity());
		if (transfer != null)
			transfer.set(true);

		if (channel.getConnection() instanceof IRootPrintJobHost host)
			return CompletableFuture.runAsync(() ->
			{
				try
				{
					host.cancelPrint(safetyOn);
				}
				catch (PrinterConnectionException ex)
				{
					throw new CompletionException(ex);
				}
			}, printJobExecutor).thenRun(() -> markCommandPending(printer));

		CompletableFuture<Void> heatersOff = sendGCode(channel, "M140 S0", "cancel print")
				.thenCompose(ignored -> sendGCode(channel, "M104 S0", "cancel print"));
		if (printer.getState().getHead().getHead().map(head -> head.getNozzleHeaters().size() > 1).orElse(false))
			heatersOff = heatersOff.thenCompose(ignored -> sendGCode(channel, "M104 T0", "cancel print"));

		return heatersOff
				.thenCompose(ignored -> sendAcked(channel,
						RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.ABORT_PRINT), "abort print"))
				.thenRun(() -> markCommandPending(printer))
				.thenCompose(ignored -> awaitIdle(printer))
				.thenCompose(ignored -> abortMacroLines.isEmpty()
						? CompletableFuture.<Void>completedFuture(null)
						: runMacroJob(printer, abortJobId, abortMacroLines));
	}

	/** Completes once {@code printer} reports idle; fails with a {@link TimeoutException} after {@link #cancelIdleTimeoutMillis}. */
	private CompletableFuture<Void> awaitIdle(RegisteredPrinter printer)
	{
		CompletableFuture<Void> idle = new CompletableFuture<>();
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(cancelIdleTimeoutMillis);
		ScheduledFuture<?> poll = printJobScheduler.scheduleWithFixedDelay(() ->
		{
			if (printer.getState().isIdle())
				idle.complete(null);
			else if (System.nanoTime() > deadline)
				idle.completeExceptionally(
						new TimeoutException("Printer did not go idle after the abort: " + printer.getIdentity()));
		}, 0, CANCEL_IDLE_POLL_MILLIS, TimeUnit.MILLISECONDS);
		idle.whenComplete((ok, error) -> poll.cancel(false));
		return idle;
	}

	private static ThreadFactory daemonThreads(String name)
	{
		return runnable ->
		{
			Thread thread = new Thread(runnable, name);
			thread.setDaemon(true);
			return thread;
		};
	}

	private static ScheduledThreadPoolExecutor newTimedOutScheduler(String name)
	{
		ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(1, daemonThreads(name));
		scheduler.setKeepAliveTime(30, TimeUnit.SECONDS);
		scheduler.allowCoreThreadTimeOut(true);
		scheduler.setRemoveOnCancelPolicy(true);
		return scheduler;
	}

	// -------------------------------------------------------------------------
	// Macro jobs
	// -------------------------------------------------------------------------

	/**
	 * Runs a macro on the printer as an SD-card job: {@code START_OF_DATA_FILE}, the gcode in
	 * {@link DataFileStreamer#CHUNK_SIZE}-character {@code DATA_FILE_CHUNK}s, an {@code END_OF_DATA_FILE}
	 * carrying the remainder, then {@code INITIATE_PRINT}. The printer then reports {@code jobId}
	 * as its running print job until it finishes, which is how a host recognises a macro in flight
	 * (see {@code MacroId#forPrintJobId}). The same sequence works over USB and via a Root, so
	 * network printers need no separate file transfer (the legacy SFTP upload was only ever for
	 * full print jobs, never macros).
	 *
	 * <p>Unlike a print job this deliberately does <em>not</em> call
	 * {@link FilamentScalarNeutraliser}: macro gcode is not pre-scaled by the reel's filament
	 * multipliers, so the firmware applying its own once is correct.
	 *
	 * <p>Differences from the legacy {@code TransferGCodeToPrinterTask} path: any acknowledgement
	 * carrying a firmware error aborts the sequence and fails the returned future (legacy only
	 * failed the start on an SD card error, and its chunk check required every error flag at
	 * once, so it never fired), and {@code INITIATE_PRINT} is sent after the last chunk rather than
	 * once the first full chunk is out (identical for a macro that fits one or two chunks).
	 *
	 * <p>The future completes once the printer acknowledged {@code INITIATE_PRINT} — the job
	 * itself is still running at that point. Fails synchronously with
	 * {@link IllegalStateException} if the printer isn't {@code CONNECTED} or isn't idle, and with
	 * {@link IllegalArgumentException} if {@code lines} holds no executable gcode.
	 *
	 * @param printer the printer to command
	 * @param jobId   the 16-character job id, e.g. {@code MacroId#getMacroJobId()}
	 * @param lines   the expanded macro; comments and blank lines are stripped
	 */
	public CompletableFuture<Void> runMacroJob(RegisteredPrinter printer, String jobId, List<String> lines)
	{
		PrinterCommsChannel channel = requireConnectedChannel(printer);
		if (!printer.getState().isIdle())
			throw new IllegalStateException("Printer is not idle: " + printer.getIdentity());

		return DataFileStreamer.stream(channel, TxPacketTypeEnum.START_OF_DATA_FILE, jobId, "macro job " + jobId,
				lines.iterator(), 0, () -> false, fraction -> {})
				.thenCompose(ignored -> initiatePrint(channel, jobId, "macro job " + jobId))
				.thenRun(() ->
				{
					printer.applyCommanded(state -> state.withRunningPrintJobID(jobId));
					markCommandPending(printer);
				});
	}

	/** Sends {@code INITIATE_PRINT} for {@code jobId}; fails if the ack carries a firmware error. */
	private static CompletableFuture<Void> initiatePrint(PrinterCommsChannel channel, String jobId, String what)
	{
		RoboxTxPacket initiate = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.INITIATE_PRINT);
		initiate.setMessagePayload(jobId);
		return sendAcked(channel, initiate, "initiate " + what);
	}

	/** Sends one packet; the returned future fails if the printer's ack carries a firmware error. */
	static CompletableFuture<Void> sendAcked(PrinterCommsChannel channel, RoboxTxPacket packet, String what)
	{
		return channel.send(packet).thenAccept(response ->
		{
			if (response instanceof AckResponse ack && ack.isError())
				throw new CompletionException(new IllegalStateException(
						"Printer rejected " + what + ": " + ack.getFirmwareErrors()));
		});
	}

	/**
	 * @throws IllegalStateException if {@code printer} isn't connected, or is a restored network
	 *         printer still detached from its Root (no channel yet)
	 */
	private static PrinterCommsChannel requireConnectedChannel(RegisteredPrinter printer)
	{
		PrinterCommsChannel channel = printer.getChannel();
		if (channel == null || printer.getStatus() != ConnectionStatus.CONNECTED)
			throw new IllegalStateException("Printer is not connected: " + printer.getIdentity());
		return channel;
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

	/**
	 * Registers a listener notified when reading a reel's EEPROM added a material to the library
	 * (a new user material, or an override of a bundled default) — delegates directly to
	 * {@link PrinterManager#addReelMaterialListener}.
	 */
	public void addReelMaterialListener(java.util.function.Consumer<ReelMaterialEvent> listener)
	{
		printerManager.addReelMaterialListener(listener);
	}

	/** Removes a listener registered via {@link #addReelMaterialListener}. */
	public void removeReelMaterialListener(java.util.function.Consumer<ReelMaterialEvent> listener)
	{
		printerManager.removeReelMaterialListener(listener);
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

	/**
	 * Whether a Root's sole printer is auto-connected when the Root reaches
	 * {@code CONNECTED} — see {@link #autoConnectSolePrinter}. Delegates to
	 * {@link ConnectivityPreferences#isAutoConnectSolePrinter()}.
	 */
	public boolean isAutoConnectSolePrinter()
	{
		return connectivityPreferences.isAutoConnectSolePrinter();
	}

	/** Sets whether a Root's sole printer is auto-connected — see {@link #isAutoConnectSolePrinter()}. */
	public void setAutoConnectSolePrinter(boolean autoConnect)
	{
		connectivityPreferences.setAutoConnectSolePrinter(autoConnect);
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

	// -------------------------------------------------------------------------
	// Root-connected: scan, reconcile, auto-connect
	// -------------------------------------------------------------------------

	/**
	 * Fired by {@link ServerManager} when {@code root} reaches {@code CONNECTED} (first pairing,
	 * restore at startup, or heartbeat recovery). Hands off to {@link #rootReconcileExecutor}
	 * because everything below blocks: a Root's live {@code listPrinters} result is the only
	 * authority for its printers' current connection handles (see
	 * {@link PrinterManager#reconnectPrintersFromServer}'s own Javadoc), so nothing is connected
	 * until it has actually been fetched. This one listener replaces what used to be two
	 * independent root-connected listeners — reconnect from the persisted handle, and
	 * scan-then-auto-connect — which raced each other into two tracked entries for one physical
	 * printer.
	 *
	 * <p>Called on {@link ServerManager}'s event dispatcher — must not block, hence the handoff.
	 */
	private void onRootConnected(RegisteredServer root)
	{
		reconcileOnExecutor(root, true);
	}

	/**
	 * A Root answered a heartbeat. If printers it owns were declared dead during an earlier stall
	 * (their own poll liveness gave up, but the Root itself stayed {@code CONNECTED} so no
	 * Root-connected transition will ever re-fire), re-run the scan-then-reconcile for it — at most
	 * once per {@link #deadPrinterRetryMillis}. Retries tracked printers only: unlike a fresh
	 * Root-connect, no sole-printer auto-connect.
	 */
	/** A Root's network-stability flag flipped — its printers' summaries changed, so tell listeners. */
	private void onNetworkStabilityChanged(RegisteredServer root)
	{
		printerManager.notifyChanged();
	}

	private void onRootAlive(RegisteredServer root)
	{
		if (!printerManager.hasDisconnectedPrintersFrom(root))
			return;

		long now = System.nanoTime();
		Long last = lastDeadPrinterRetryNanos.get(root.getIdentity());
		if (last != null && now - last < TimeUnit.MILLISECONDS.toNanos(deadPrinterRetryMillis))
			return;

		lastDeadPrinterRetryNanos.put(root.getIdentity(), now);
		LOGGER.info("Root {} is reachable but owns disconnected printer(s) — retrying", root.getIdentity());
		reconcileOnExecutor(root, false);
	}

	/**
	 * Hands the blocking scan-then-reconcile for {@code root} to {@link #rootReconcileExecutor}.
	 *
	 * @param autoConnect whether the sole-printer auto-connect policy also runs afterwards — true
	 *                    for a Root that just connected, false for a retry on an already-connected one
	 */
	private void reconcileOnExecutor(RegisteredServer root, boolean autoConnect)
	{
		ExecutorService executor = rootReconcileExecutor;
		if (executor == null)
			return;

		executor.execute(() ->
		{
			String address = root.getDiscoveredRoot().getServerAddress();
			List<DiscoveredPrinter> live = scanWithRetry(new ServerTarget(address, root.getPin()));

			RegisteredServer via = serverManager.connectedRootForAddress(address);
			if (via == null)
			{
				LOGGER.debug("Root {} no longer connected — not reconciling", root.getIdentity());
				return;
			}

			List<DiscoveredPrinter> unclaimed = printerManager.reconnectPrintersFromServer(via, live);
			if (autoConnect)
				autoConnectSolePrinter(via, live, unclaimed);
		});
	}

	/**
	 * Retries {@link NetworkPrinterDiscoveryService#scanOnce} up to {@link #RECONCILE_SCAN_ATTEMPTS}
	 * times, {@link #reconcileScanRetryMillis} apart, stopping at the first non-empty result. A Root
	 * that has only just accepted our connection can briefly answer an empty {@code listPrinters}
	 * before its own printer table settles — without this, that empty answer would leave a printer
	 * disconnected until the Root's *next* connected transition, which for a Root that just stays up
	 * never comes. {@link #reconcileScanRetryMillis} set to {@code 0} (the test seam) disables the
	 * retry outright — one deterministic attempt, no sleep.
	 */
	private List<DiscoveredPrinter> scanWithRetry(ServerTarget target)
	{
		int attempts = reconcileScanRetryMillis > 0 ? RECONCILE_SCAN_ATTEMPTS : 1;
		List<DiscoveredPrinter> result = List.of();
		for (int attempt = 1; attempt <= attempts; attempt++)
		{
			result = networkPrinterDiscoveryService.scanOnce(target);
			if (!result.isEmpty() || attempt == attempts)
				break;
			try
			{
				Thread.sleep(reconcileScanRetryMillis);
			}
			catch (InterruptedException ie)
			{
				Thread.currentThread().interrupt();
				break;
			}
		}
		return result;
	}

	/**
	 * The sole-printer auto-connect policy — connect a Root's only printer automatically when
	 * nothing else already claimed it via {@link PrinterManager#reconnectPrintersFromServer}. Gated
	 * by {@link ConnectivityPreferences#isAutoConnectSolePrinter()} — that preference gates only
	 * this connect, never the scan in {@link #onRootConnected}, which is how a printer's live
	 * connection handle is learned at all (correctness, not convenience).
	 *
	 * @param via       the Root, confirmed still connected once the scan returned
	 * @param live      that Root's full {@code listPrinters} result
	 * @param unclaimed the subset of {@code live} {@link PrinterManager#reconnectPrintersFromServer}
	 *                  didn't already connect or rebind
	 */
	private void autoConnectSolePrinter(RegisteredServer via, List<DiscoveredPrinter> live,
			List<DiscoveredPrinter> unclaimed)
	{
		if (!connectivityPreferences.isAutoConnectSolePrinter())
			return;
		if (live.size() != 1 || unclaimed.isEmpty())
			return;

		DiscoveredPrinter sole = unclaimed.get(0);
		LOGGER.info("Root {} has a single printer — auto-connecting {}", via.getIdentity(), sole.getPrinterID());
		printerManager.connectNetwork(sole, via);
	}
}
