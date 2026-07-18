package org.rbxslicer.printer.manager;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.state.PrinterState;

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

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
	 */
	private final PrinterCommsChannel channel;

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
	 * Volatile mirror of the {@link #status} property value. Read by heartbeat background threads;
	 * {@link SimpleObjectProperty#get()} is non-volatile so cannot be safely read off the FX thread.
	 */
	private volatile ConnectionStatus statusValue = ConnectionStatus.DISCONNECTED;

	private final SimpleObjectProperty<ConnectionStatus> status =
			new SimpleObjectProperty<>(ConnectionStatus.DISCONNECTED);

	/**
	 * Volatile mirror of the {@link #state} property value, following the same pattern as
	 * {@link #statusValue}. Refreshed by {@code PrinterStatePoll} via {@link #updateState}.
	 */
	private volatile PrinterState stateValue = PrinterState.UNKNOWN;

	private final SimpleObjectProperty<PrinterState> state =
			new SimpleObjectProperty<>(PrinterState.UNKNOWN);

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
		this.definition = definition;
		this.connectedVia = connectedVia;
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
	 *         sending commands to it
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
		return channel.getType();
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
	 * Observable property for UI binding.
	 *
	 * @return read-only view of the status property
	 */
	public ReadOnlyObjectProperty<ConnectionStatus> statusProperty()
	{
		return status;
	}

	/** Package-private — only {@link PrinterManager} drives status transitions. */
	void setStatus(ConnectionStatus newStatus)
	{
		LOGGER.debug("{}: {} → {}", identity, statusValue, newStatus);
		this.statusValue = newStatus;
		status.set(newStatus);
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
	 * Observable property for UI binding.
	 *
	 * @return read-only view of the state property
	 */
	public ReadOnlyObjectProperty<PrinterState> stateProperty()
	{
		return state;
	}

	/** Package-private — only {@code PrinterStatePoll} refreshes polled runtime state. */
	void updateState(PrinterState newState)
	{
		this.stateValue = newState;
		state.set(newState);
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
