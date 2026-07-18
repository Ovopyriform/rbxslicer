package org.rbxslicer.printer.network.discovery;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

/**
 * A Robox Root print server that has been (or is being) connected by the user.
 *
 * <p>Mirrors {@link org.rbxslicer.printer.manager.RegisteredPrinter}. Status transitions are
 * driven exclusively by {@link ServerManager} — external callers use read-only access only.
 */
public class RegisteredServer
{
	/** Stable key for this Root — rootUUID if available, else serverAddress. */
	private final String identity;

	/** Most-recently seen discovery info; refreshed on each discovery tick. */
	private volatile DiscoveredServer info;

	/** Wire protocol to use when sending commands to printers on this server. */
	private final PrinterServerProtocol protocol;

	/** PIN used to authenticate to this Root. Remembered across disconnect/reconnect. */
	private volatile String pin;

	/**
	 * Rebuilt on reconnect when the PIN changes; {@code volatile} so the heartbeat task and worker
	 * threads always see the latest instance.
	 */
	private volatile ServerConnection connection;

	/**
	 * Volatile mirror of the {@link #status} property value. Read by heartbeat background threads;
	 * {@link SimpleObjectProperty#get()} is non-volatile so cannot be safely read off the FX thread.
	 */
	private volatile ConnectionStatus statusValue = ConnectionStatus.DISCONNECTED;

	private final SimpleObjectProperty<ConnectionStatus> status =
			new SimpleObjectProperty<>(ConnectionStatus.DISCONNECTED);

	RegisteredServer(String identity, DiscoveredServer info, String pin, ServerConnection connection,
			PrinterServerProtocol protocol)
	{
		this.identity = identity;
		this.info = info;
		this.pin = pin;
		this.connection = connection;
		this.protocol = protocol;
	}

	/** @return stable identity key (rootUUID preferred, serverAddress fallback) */
	public String getIdentity() { return identity; }

	/** @return the most-recently known discovery info for this Root */
	public DiscoveredServer getDiscoveredRoot() { return info; }

	/** @return the PIN used to authenticate to this Root */
	public String getPin() { return pin; }

	/** @return the underlying connection object */
	ServerConnection getConnection() { return connection; }

	/** @return the command wire protocol to use for printers on this server */
	public PrinterServerProtocol getProtocol() { return protocol; }

	/** @return current connection status; safe to call from any thread */
	public ConnectionStatus getStatus() { return statusValue; }

	/** @return live status property, suitable for UI binding */
	public ReadOnlyObjectProperty<ConnectionStatus> statusProperty()
	{
		return status;
	}

	// -------------------------------------------------------------------------
	// Package-private mutation — only ServerManager calls these
	// -------------------------------------------------------------------------

	void setStatus(ConnectionStatus s)
	{
		this.statusValue = s;
		status.set(s);
	}

	void updateInfo(DiscoveredServer newInfo) { this.info = newInfo; }

	void updatePin(String newPin) { this.pin = newPin; }

	/**
	 * Replaces the connection object when the PIN changes on reconnect. The old connection is
	 * discarded; {@link ServerManager} is responsible for closing it before calling this.
	 */
	void updateConnection(ServerConnection newConnection) { this.connection = newConnection; }

	@Override
	public String toString()
	{
		return "RegisteredRoot{identity=" + identity + ", status=" + getStatus() + "}";
	}
}
