package org.rbxslicer.printer.manager;

import java.time.Duration;
import java.util.List;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.Heater;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;

/**
 * A Robox printer that is tracked by {@link PrinterManager}.
 *
 * <p>Created when a printer is first seen (USB auto-connect) or when the user calls
 * {@link PrinterManager#connectNetwork(DiscoveredPrinter, RegisteredServer)}.
 * The entry is retained even when the printer goes offline — status moves to
 * {@link ConnectionStatus#DISCONNECTED} and the printer reappears in the collection.
 *
 * <p>Status mutation and info refresh are package-private; only {@link PrinterManager} drives them.
 */
public class RegisteredPrinter
{
	private static final Logger LOGGER = LogManager.getLogger();

	/**
	 * Stable identifier derived from serial number (falls back to port/server address). For
	 * network printers, re-keyed once from the discovery-time opaque connection handle to the
	 * real device serial post-connect — see {@link PrinterManager#reidentify}.
	 */
	private volatile String identity;

	/** Most-recently seen discovery snapshot; refreshed by {@link PrinterManager#onUsbDiscovery}. */
	private volatile DiscoveredPrinter info;

	/**
	 * Serializes all I/O to this printer's connection onto one dedicated thread — the only path
	 * to the connection; never obtain the raw {@link IPrinterConnection} and call it directly.
	 *
	 * <p>{@code null} only for a restored network printer whose owning Root has not yet reconnected
	 * ("detached" — see {@link PrinterManager#restore}); no connection can be built without a live
	 * {@link RegisteredServer}. {@link #attachChannel} sets this once the Root reconnects.
	 */
	private volatile PrinterCommsChannel channel;

	/**
	 * Transport type. Mirrors {@code channel.getType()} once a channel exists, but is tracked here
	 * separately so {@link #getType()} still works for a detached restored network printer (see
	 * {@link #channel}) whose channel is {@code null}.
	 */
	private volatile ConnectionType type;

	/**
	 * NETWORK only, and only while {@link #channel} is {@code null}: identity of the Root this
	 * restored printer was last connected via, so {@link PrinterManager#reconnectPrintersFromServer}
	 * can adopt it once that Root reconnects. Cleared once {@link #attachChannel} runs.
	 */
	private volatile String pendingServerIdentity;

	/**
	 * VIRTUAL only: the config last used to bring this printer up, retained so
	 * {@link PrinterManager} can persist it (a {@link VirtualPrinterConfig} is not itself a
	 * discovery-time value — there is nowhere else to recover it from for a snapshot).
	 */
	private volatile VirtualPrinterConfig virtualConfig;

	/**
	 * Hardware definition resolved from {@code info}'s model code, or {@code null} if the model
	 * is unknown. Set at construction time; for network printers (whose discovery-time model is
	 * unknown — the Root {@code listPrinters} ID carries no hardware info) {@link PrinterManager}
	 * re-resolves and updates this via {@link #updateDefinition} once {@code READ_PRINTER_ID} is
	 * queried over the live connection post-connect.
	 */
	private volatile RbxPrinter definition;

	/**
	 * The Root server this printer was connected via, or {@code null} for USB printers.
	 * Used by {@link PrinterManager#disconnectPrintersFromServer} /
	 * {@link PrinterManager#forgetPrintersFromServer} to cascade Root lifecycle events.
	 */
	private volatile RegisteredServer connectedVia;

	/**
	 * Current status; safe to read from any thread without synchronization.
	 */
	private volatile ConnectionStatus statusValue = ConnectionStatus.DISCONNECTED;

	/** Listeners notified (with the new value) each time {@link #setStatus} changes it. */
	private final List<Consumer<ConnectionStatus>> statusListeners = new CopyOnWriteArrayList<>();

	/**
	 * Listeners notified whenever {@link #updateInfo}, {@link #updateDefinition} or
	 * {@link #updateIdentity} changes this printer's discovery info, resolved definition, or
	 * identity — the non-status half of what a host needs to know a tracked printer actually
	 * changed (e.g. a network printer's connection handle being rebound, or its identity being
	 * re-keyed onto its real device serial). A separate list from {@link #statusListeners} since
	 * there is no changed-value payload to pass.
	 */
	private final List<Runnable> infoListeners = new CopyOnWriteArrayList<>();

	/**
	 * Current runtime state; safe to read from any thread without synchronization. Refreshed by
	 * {@code PrinterStatePoll} via {@link #updateState}.
	 */
	private volatile PrinterState stateValue = PrinterState.UNKNOWN;

	/**
	 * What the host last commanded the printer's lights to — see {@link LightState}. {@code null}
	 * until the first light command, and again whenever the printer leaves {@code CONNECTED}.
	 */
	private volatile LightState lights;

	/**
	 * The last non-zero target each heater was seen at — either reported by the printer's own
	 * status or commanded by the host. A legacy-style off ({@code M104 S0}) zeroes the firmware's
	 * stored target, so this is what a later "on" restores. Cleared whenever the printer leaves
	 * {@code CONNECTED}. Guarded by itself.
	 */
	private final Map<Heater, Integer> lastHeaterTargets = new EnumMap<>(Heater.class);

	/** Bumped by every {@link #applyCommanded}; lets {@link #updateState} spot a poll that predates one. */
	private final AtomicLong commandEpoch = new AtomicLong();

	/** Listeners notified (with the new value) each time {@link #updateState} changes it. */
	private final List<Consumer<PrinterState>> stateListeners = new CopyOnWriteArrayList<>();

	/**
	 * {@code true} while the head/reel identity in {@link #stateValue} is only what this printer
	 * was last <em>remembered</em> to have — restored from a previous session, or carried over from
	 * before the printer last went offline — rather than confirmed by a poll of the live
	 * connection. The remembered values are what lets an offline printer still display and slice for
	 * its last-known head and materials; this flag is what stops {@code PrinterStatePoll} trusting
	 * them as a "no need to re-read the EEPROM" shortcut after reconnect, since the user may have
	 * swapped head or reel while it was away. Cleared by the next {@link #updateState}.
	 */
	private volatile boolean loadedUnverified;

	/** Idle polls, with no busy poll in between, after which a pending command is taken as settled. */
	static final int SETTLE_IDLE_POLLS_WITHOUT_BUSY = 3;

	/** Settle bookkeeping for {@link #beginCommand()} — guarded by {@code this}. */
	private boolean pendingCommand;
	private boolean pendingSawBusy;
	private int pendingIdlePolls;

	/**
	 * Listeners notified when {@link #updateState} changes which head or reels are loaded (not on
	 * any other state change) — what {@link PrinterManager} persists.
	 */
	private final List<Runnable> loadedListeners = new CopyOnWriteArrayList<>();

	/**
	 * Guards against {@code PrinterStatePoll} tick pile-up: {@code true} while a poll sequence
	 * for this printer is in flight on its channel. A slow printer's next tick is skipped rather
	 * than queuing more sends behind the ones already outstanding.
	 */
	private final AtomicBoolean pollInFlight = new AtomicBoolean(false);

	// -------------------------------------------------------------------------
	// PrinterStatePollService bookkeeping — package-private, driven by PrinterStatePoll /
	// PrinterStatePollService only. Reset to a clean slate whenever this printer moves to
	// CONNECTED (see setStatus).
	// -------------------------------------------------------------------------

	/**
	 * Millis timestamp (see the clock {@code PrinterStatePollService} is constructed with) this
	 * printer's state first became idle, or {@code null} if not currently idle. Deliberately not
	 * started by the pre-first-poll {@link PrinterState#UNKNOWN} placeholder — see
	 * {@link #updateState(PrinterState, long)} — so a freshly connected printer polls fast until
	 * it has actually been observed idle.
	 */
	private volatile Long idleSince;

	/** Millis timestamp of this printer's last successful poll, or {@code null} before the first one. */
	private volatile Long lastSuccessfulPollAt;

	/** Reset to {@code 0} on every successful poll; incremented on every failed one. */
	private final AtomicInteger consecutivePollFailures = new AtomicInteger(0);

	/** Millis timestamp this printer is next due to be polled, evaluated against the current tick's clock. */
	private volatile long nextPollDueAt;

	RegisteredPrinter(String identity, DiscoveredPrinter info, PrinterCommsChannel channel,
			RbxPrinter definition)
	{
		this(identity, info, channel, definition, null);
	}

	RegisteredPrinter(String identity, DiscoveredPrinter info, PrinterCommsChannel channel,
			RbxPrinter definition, RegisteredServer connectedVia)
	{
		this.identity = identity;
		this.info = info;
		this.channel = channel;
		this.type = channel.getType();
		this.definition = definition;
		this.connectedVia = connectedVia;
	}

	/**
	 * Restore constructor for a detached NETWORK printer — see {@link #channel}. Always
	 * {@link ConnectionStatus#DISCONNECTED} (the default); {@link PrinterManager#restore} does not
	 * change that.
	 */
	RegisteredPrinter(String identity, DiscoveredPrinter info, RbxPrinter definition, ConnectionType type,
			String pendingServerIdentity)
	{
		this.identity = identity;
		this.info = info;
		this.channel = null;
		this.type = type;
		this.definition = definition;
		this.connectedVia = null;
		this.pendingServerIdentity = pendingServerIdentity;
	}

	/**
	 * @return the stable identifier for this printer (serial number, or transport address as fallback)
	 */
	public String getIdentity()
	{
		return identity;
	}

	/**
	 * @return the most-recently seen {@link DiscoveredPrinter} snapshot for this printer
	 */
	public DiscoveredPrinter getDiscoveredPrinter()
	{
		return info;
	}

	/**
	 * @return the serializing comms channel for this printer's connection — the only path for
	 *         sending commands to it; {@code null} for a detached restored network printer whose
	 *         owning Root has not yet reconnected (see {@link #channel})
	 */
	public PrinterCommsChannel getChannel()
	{
		return channel;
	}

	/**
	 * @return the transport type for this printer's connection
	 */
	public ConnectionType getType()
	{
		return type;
	}

	/**
	 * Attaches a freshly-built channel to a detached restored network printer once its owning Root
	 * reconnects. Package-private — only {@link PrinterManager#reconnectPrintersFromServer} calls
	 * this.
	 */
	void attachChannel(PrinterCommsChannel channel)
	{
		this.channel = channel;
	}

	/**
	 * @return the Root identity this detached restored network printer is waiting to be adopted
	 *         by, or {@code null} once a channel is attached (or if never detached)
	 */
	String getPendingServerIdentity()
	{
		return pendingServerIdentity;
	}

	/** Package-private — cleared by {@link PrinterManager#reconnectPrintersFromServer} on adopt. */
	void setPendingServerIdentity(String identity)
	{
		this.pendingServerIdentity = identity;
	}

	/**
	 * @return the config this VIRTUAL printer was last brought up with, for persistence; {@code
	 *         null} for non-VIRTUAL printers
	 */
	VirtualPrinterConfig getVirtualConfig()
	{
		return virtualConfig;
	}

	/** Package-private — only {@link PrinterManager#connectVirtual} sets this. */
	void setVirtualConfig(VirtualPrinterConfig config)
	{
		this.virtualConfig = config;
	}

	/**
	 * @return the hardware definition for this printer's model, or empty if the model code
	 *         (from {@link #getDiscoveredPrinter()}) is not in the definition library
	 */
	public Optional<RbxPrinter> getDefinition()
	{
		return Optional.ofNullable(definition);
	}

	/**
	 * The Root server this printer was connected via, or {@code null} for USB printers.
	 *
	 * @return the owning Root, or {@code null}
	 */
	public RegisteredServer getConnectedVia()
	{
		return connectedVia;
	}

	/** Package-private — set by {@link PrinterManager} on reconnect. */
	void setConnectedVia(RegisteredServer root)
	{
		this.connectedVia = root;
	}

	/**
	 * @return current connection status; safe to call from any thread
	 */
	public ConnectionStatus getStatus()
	{
		return statusValue;
	}

	/**
	 * Registers a listener notified (with the new status) on every status change.
	 *
	 * @param listener called synchronously on whatever thread {@link #setStatus} runs on
	 */
	public void addStatusListener(Consumer<ConnectionStatus> listener)
	{
		statusListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addStatusListener}. */
	public void removeStatusListener(Consumer<ConnectionStatus> listener)
	{
		statusListeners.remove(listener);
	}

	/**
	 * Registers a listener notified on every {@link #updateInfo}/{@link #updateDefinition}/
	 * {@link #updateIdentity} change — see {@link #infoListeners}.
	 *
	 * @param listener called synchronously on whatever thread the change runs on
	 */
	public void addInfoListener(Runnable listener)
	{
		infoListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addInfoListener}. */
	public void removeInfoListener(Runnable listener)
	{
		infoListeners.remove(listener);
	}

	private void fireInfoChanged()
	{
		for (Runnable listener : infoListeners)
			listener.run();
	}

	/**
	 * Package-private — only {@link PrinterManager} drives status transitions. Moving to
	 * {@link ConnectionStatus#CONNECTED} resets every {@code PrinterStatePollService} bookkeeping
	 * field to a clean slate ({@link #idleSince}/{@link #lastSuccessfulPollAt}/
	 * {@link #consecutivePollFailures} cleared, {@link #nextPollDueAt} set to poll immediately on
	 * the next tick) — a reconnect must not carry forward a previous connection's idle clock or
	 * failure count.
	 */
	void setStatus(ConnectionStatus newStatus)
	{
		LOGGER.debug("{}: {} -> {}", identity, statusValue, newStatus);
		this.statusValue = newStatus;
		if (newStatus != ConnectionStatus.CONNECTED)
		{
			lights = null;
			synchronized (this)
			{
				pendingCommand = false;
				stateValue = stateValue.withCommandPending(false);
			}
			synchronized (lastHeaterTargets)
			{
				lastHeaterTargets.clear();
			}
			loadedUnverified = true;
		}
		if (newStatus == ConnectionStatus.CONNECTED)
		{
			idleSince = null;
			lastSuccessfulPollAt = null;
			consecutivePollFailures.set(0);
			nextPollDueAt = 0L;
		}
		for (Consumer<ConnectionStatus> listener : statusListeners)
			listener.accept(newStatus);
	}

	/**
	 * @return what the host last commanded the lights to, or empty if no light command has been
	 *         sent since this printer last connected — see {@link LightState}
	 */
	public Optional<LightState> getLights()
	{
		return Optional.ofNullable(lights);
	}

	/**
	 * Package-private — only {@link PrinterSubsystem}'s light commands record what they sent.
	 * Atomic read-modify-write so a chamber and a head command completing together can't lose
	 * each other's half of the state.
	 *
	 * @param change applied to the current state, or to all-off if none is recorded yet
	 * @return the new state
	 */
	synchronized LightState updateLights(UnaryOperator<LightState> change)
	{
		LightState next = change.apply(lights != null ? lights : new LightState(false, false, false));
		lights = next;
		return next;
	}

	/**
	 * @return the last non-zero target the given heater was seen or commanded at since this
	 *         printer last connected, or empty if it has never had one
	 */
	public OptionalInt getLastHeaterTarget(Heater heater)
	{
		synchronized (lastHeaterTargets)
		{
			Integer target = lastHeaterTargets.get(heater);
			return target == null ? OptionalInt.empty() : OptionalInt.of(target);
		}
	}

	/** Package-private — records a target (ignored unless positive; zero means "off", not a target). */
	void recordHeaterTarget(Heater heater, int celsius)
	{
		if (celsius <= 0)
			return;
		synchronized (lastHeaterTargets)
		{
			lastHeaterTargets.put(heater, celsius);
		}
	}

	/** Package-private — only {@link PrinterManager} refreshes discovery info between ticks. */
	void updateInfo(DiscoveredPrinter newInfo)
	{
		this.info = newInfo;
		fireInfoChanged();
	}

	/**
	 * Package-private — only {@link PrinterManager} refreshes the resolved hardware definition,
	 * after re-resolving it from an updated model code.
	 */
	void updateDefinition(RbxPrinter newDefinition)
	{
		this.definition = newDefinition;
		fireInfoChanged();
	}

	/** Package-private — only {@link PrinterManager#reidentify} re-keys this printer's identity. */
	void updateIdentity(String newIdentity)
	{
		this.identity = newIdentity;
		fireInfoChanged();
	}

	/**
	 * @return the most recently polled runtime state (temperatures, attached head, loaded
	 *         materials, job status), or {@link PrinterState#UNKNOWN} before the first successful
	 *         poll; safe to call from any thread
	 */
	public PrinterState getState()
	{
		return stateValue;
	}

	/**
	 * Package-private — only {@link PrinterManager#restore} seeds a printer with the head and reels
	 * it was last known to have. Everything else in the state stays at its
	 * {@link PrinterState#UNKNOWN} placeholder value. Marks them {@linkplain #loadedUnverified
	 * unverified} so the next poll re-reads the EEPROMs rather than trusting them.
	 *
	 * @param head  remembered head, {@link HeadState#ABSENT} if none
	 * @param reel0 remembered reel 0, {@link ReelState#absent} if none
	 * @param reel1 remembered reel 1, {@link ReelState#absent} if none
	 */
	void restoreLoaded(HeadState head, ReelState reel0, ReelState reel1)
	{
		this.stateValue = PrinterState.UNKNOWN.withHead(head).withReel0(reel0).withReel1(reel1);
		this.loadedUnverified = true;
	}

	/** @return {@code true} if the head/reels in {@link #getState()} are remembered, not yet re-read — see {@link #loadedUnverified} */
	boolean isLoadedUnverified()
	{
		return loadedUnverified;
	}

	/** Registers a listener notified when the loaded head or reels change — see {@link #loadedListeners}. */
	void addLoadedListener(Runnable listener)
	{
		loadedListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addLoadedListener}. */
	void removeLoadedListener(Runnable listener)
	{
		loadedListeners.remove(listener);
	}

	private static boolean sameLoaded(PrinterState a, PrinterState b)
	{
		return a.getHead().getTypeCode().equals(b.getHead().getTypeCode())
				&& a.getHead().getUniqueId().equals(b.getHead().getUniqueId())
				&& a.getReel0().getFilamentId().equals(b.getReel0().getFilamentId())
				&& a.getReel1().getFilamentId().equals(b.getReel1().getFilamentId());
	}

	/**
	 * Registers a listener notified (with the new state) on every state change.
	 *
	 * @param listener called synchronously on whatever thread {@link #updateState} runs on
	 */
	public void addStateListener(Consumer<PrinterState> listener)
	{
		stateListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addStateListener}. */
	public void removeStateListener(Consumer<PrinterState> listener)
	{
		stateListeners.remove(listener);
	}

	/**
	 * Package-private — only {@code PrinterStatePoll} refreshes polled runtime state.
	 *
	 * <p>Tracks {@link #idleSince} directly off {@code newState} rather than off any transition
	 * from the previous {@link #stateValue}: a non-idle state always clears it, an idle state sets
	 * it only if it wasn't already running (so a continuous idle stretch keeps its original start
	 * time). This is what makes the pre-first-poll {@link PrinterState#UNKNOWN} placeholder inert
	 * for this purpose — {@code UNKNOWN} is never passed here as {@code newState}, so the clock
	 * never starts before a real poll result has been seen.
	 *
	 * @param nowMillis the clock {@code PrinterStatePollService} was constructed with, sampled by
	 *                  {@code PrinterStatePoll} at the moment this update is applied
	 */
	void updateState(PrinterState newState, long nowMillis)
	{
		updateState(newState, nowMillis, commandEpoch.get());
	}

	/**
	 * As {@link #updateState(PrinterState, long)}, for a poll that began when {@link #commandEpoch}
	 * was {@code epochAtPollStart}. If a command has been applied since ({@link #applyCommanded}),
	 * the polled snapshot predates it and would roll the applied change back, so it is dropped — the
	 * next poll reads the printer's own view of it.
	 */
	void updateState(PrinterState polled, long nowMillis, long epochAtPollStart)
	{
		PrinterState newState;
		synchronized (this)
		{
			if (epochAtPollStart != commandEpoch.get())
			{
				LOGGER.debug("{}: dropping a poll result that predates a commanded state change", identity);
				return;
			}
			newState = settlePending(polled);
		}

		if (newState.isIdle())
		{
			if (idleSince == null)
				idleSince = nowMillis;
		}
		else
		{
			idleSince = null;
		}

		PrinterState previous = this.stateValue;
		this.stateValue = newState;
		this.loadedUnverified = false;
		recordHeaterTarget(Heater.NOZZLE_0, newState.getNozzle0().getTargetTemperature());
		recordHeaterTarget(Heater.NOZZLE_1, newState.getNozzle1().getTargetTemperature());
		recordHeaterTarget(Heater.BED, newState.getBed().getTargetTemperature());
		recordHeaterTarget(Heater.AMBIENT, newState.getAmbientTargetTemperature());
		for (Consumer<PrinterState> listener : stateListeners)
			listener.accept(newState);
		if (!sameLoaded(previous, newState))
			for (Runnable listener : loadedListeners)
				listener.run();
	}

	/**
	 * Package-private — a successful command folds what it just did into the state, so listeners (and
	 * so the UI) see it on the ack instead of on the next poll. The printer's own report replaces it
	 * at the next poll. Not a poll: leaves the idle clock, loaded-unverified flag and poll bookkeeping
	 * alone. Bumps {@link #commandEpoch} so a poll already in flight (which predates the command) is
	 * discarded rather than rolling the change back.
	 *
	 * @param change applied to the current state
	 */
	void applyCommanded(UnaryOperator<PrinterState> change)
	{
		PrinterState next;
		synchronized (this)
		{
			next = change.apply(stateValue);
			stateValue = next;
			commandEpoch.incrementAndGet();
		}
		for (Consumer<PrinterState> listener : stateListeners)
			listener.accept(next);
	}

	/**
	 * Package-private — marks a command that was just acked (a jog or macro job) as pending: the
	 * printer reads as non-idle ({@link PrinterState#isCommandPending()}) until a poll has seen it go
	 * busy and then idle again, or {@link #SETTLE_IDLE_POLLS_WITHOUT_BUSY} consecutive idle polls
	 * passed without ever catching busy (a move shorter than the poll interval). Bumps
	 * {@link #commandEpoch} so a poll already in flight, which predates the command, is discarded.
	 */
	void beginCommand()
	{
		PrinterState next;
		synchronized (this)
		{
			pendingCommand = true;
			pendingSawBusy = false;
			pendingIdlePolls = 0;
			next = stateValue.withCommandPending(true);
			stateValue = next;
			commandEpoch.incrementAndGet();
		}
		for (Consumer<PrinterState> listener : stateListeners)
			listener.accept(next);
	}

	/** Applies the pending-command settle rule to a polled state — see {@link #beginCommand()}. Caller holds {@code this}. */
	private PrinterState settlePending(PrinterState polled)
	{
		if (!pendingCommand)
			return polled;

		if (!polled.isIdle())
			pendingSawBusy = true;
		else if (pendingSawBusy || ++pendingIdlePolls >= SETTLE_IDLE_POLLS_WITHOUT_BUSY)
			pendingCommand = false;

		return polled.withCommandPending(pendingCommand);
	}

	/** @return the number of commanded state changes applied so far — see {@link #applyCommanded} */
	long commandEpoch()
	{
		return commandEpoch.get();
	}

	/**
	 * @param nowMillis current time, from the same clock {@link #idleSince} was stamped with
	 * @return how long this printer's state has been continuously idle, or {@link Duration#ZERO}
	 *         if it is not currently idle
	 */
	Duration idleFor(long nowMillis)
	{
		Long since = idleSince;
		return since == null ? Duration.ZERO : Duration.ofMillis(Math.max(0, nowMillis - since));
	}

	/**
	 * @return millis timestamp of this printer's last successful poll since it last became
	 *         {@link ConnectionStatus#CONNECTED}, or {@code null} if it hasn't had one yet
	 */
	Long getLastSuccessfulPollAt()
	{
		return lastSuccessfulPollAt;
	}

	/** @return how many consecutive polls have failed since this printer last became {@link ConnectionStatus#CONNECTED} */
	int getConsecutivePollFailures()
	{
		return consecutivePollFailures.get();
	}

	/** @return millis timestamp this printer is next due to be polled */
	long getNextPollDueAt()
	{
		return nextPollDueAt;
	}

	/** Package-private — only {@link PrinterStatePollService} schedules this printer's next tick. */
	void setNextPollDueAt(long dueAtMillis)
	{
		this.nextPollDueAt = dueAtMillis;
	}

	/** Records a successful poll — clears the failure count and stamps the liveness deadline's origin. */
	void recordPollSuccess(long nowMillis)
	{
		lastSuccessfulPollAt = nowMillis;
		consecutivePollFailures.set(0);
	}

	/** Records a failed poll (exception, or an unexpected response type). */
	void recordPollFailure()
	{
		consecutivePollFailures.incrementAndGet();
	}

	/**
	 * Attempts to claim this printer for a new state-poll tick.
	 *
	 * @return {@code true} if claimed (caller must call {@link #endPoll()} when done),
	 *         {@code false} if a previous poll is still in flight — the caller should skip this tick
	 */
	boolean beginPoll()
	{
		return pollInFlight.compareAndSet(false, true);
	}

	/** Releases the claim taken by {@link #beginPoll()}. */
	void endPoll()
	{
		pollInFlight.set(false);
	}

	@Override
	public String toString()
	{
		return "RegisteredPrinter{identity='" + identity + '\''
				+ ", status=" + getStatus()
				+ ", type=" + getType()
				+ '}';
	}
}
