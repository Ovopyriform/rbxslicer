package org.rbxslicer.printer.manager;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.state.PrinterState;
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
	 * Current runtime state; safe to read from any thread without synchronization. Refreshed by
	 * {@code PrinterStatePoll} via {@link #updateState}.
	 */
	private volatile PrinterState stateValue = PrinterState.UNKNOWN;

	/** Listeners notified (with the new value) each time {@link #updateState} changes it. */
	private final List<Consumer<PrinterState>> stateListeners = new CopyOnWriteArrayList<>();

	/**
	 * Guards against {@code PrinterStatePoll} tick pile-up: {@code true} while a poll sequence
	 * for this printer is in flight on its channel. A slow printer's next tick is skipped rather
	 * than queuing more sends behind the ones already outstanding.
	 */
	private final AtomicBoolean pollInFlight = new AtomicBoolean(false);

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

	/** Package-private — only {@link PrinterManager} drives status transitions. */
	void setStatus(ConnectionStatus newStatus)
	{
		LOGGER.debug("{}: {} → {}", identity, statusValue, newStatus);
		this.statusValue = newStatus;
		for (Consumer<ConnectionStatus> listener : statusListeners)
			listener.accept(newStatus);
	}

	/** Package-private — only {@link PrinterManager} refreshes discovery info between ticks. */
	void updateInfo(DiscoveredPrinter newInfo)
	{
		this.info = newInfo;
	}

	/**
	 * Package-private — only {@link PrinterManager} refreshes the resolved hardware definition,
	 * after re-resolving it from an updated model code.
	 */
	void updateDefinition(RbxPrinter newDefinition)
	{
		this.definition = newDefinition;
	}

	/** Package-private — only {@link PrinterManager#reidentify} re-keys this printer's identity. */
	void updateIdentity(String newIdentity)
	{
		this.identity = newIdentity;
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

	/** Package-private — only {@code PrinterStatePoll} refreshes polled runtime state. */
	void updateState(PrinterState newState)
	{
		this.stateValue = newState;
		for (Consumer<PrinterState> listener : stateListeners)
			listener.accept(newState);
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
