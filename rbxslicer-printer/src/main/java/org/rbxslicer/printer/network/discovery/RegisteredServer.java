package org.rbxslicer.printer.network.discovery;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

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
	 * Current status; safe to read from any thread without synchronization.
	 */
	private volatile ConnectionStatus statusValue = ConnectionStatus.DISCONNECTED;

	/**
	 * {@code true} while this Root's network looks flaky — set by {@link ServerManager} on any
	 * heartbeat that missed or answered slowly, cleared only after a sustained run of healthy ones.
	 * Deliberately independent of {@link #getStatus()}: a Root can be {@code CONNECTED} and
	 * unstable (the point of the heartbeat's miss tolerance), and the flag survives a
	 * disconnect/reconnect since it describes the network path, not the session.
	 */
	private volatile boolean networkUnstable;

	/**
	 * The cameras this Root reported when it connected — empty until then, and again whenever it
	 * leaves {@code CONNECTED}. Set by {@link ServerManager} in the same step that marks the Root
	 * connected, so listeners of the Root-connected event already see them.
	 */
	private volatile List<CameraInfo> cameras = List.of();

	/** Consecutive heartbeats with no answer; owned by {@link ServerManager}, guarded by its monitor. */
	private int consecutiveHeartbeatMisses;

	/** Consecutive prompt heartbeats; owned by {@link ServerManager}, guarded by its monitor. */
	private int consecutiveHealthyBeats;

	/** Listeners notified (with the new value) each time {@link #setStatus} changes it. */
	private final List<Consumer<ConnectionStatus>> statusListeners = new CopyOnWriteArrayList<>();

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

	/** @return the cameras attached to this Root, empty if none or not connected; safe from any thread */
	public List<CameraInfo> getCameras() { return cameras; }

	/** @return {@code true} if recent heartbeats missed or were slow — see {@link #networkUnstable}; safe from any thread */
	public boolean isNetworkUnstable() { return networkUnstable; }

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

	// -------------------------------------------------------------------------
	// Package-private mutation — only ServerManager calls these
	// -------------------------------------------------------------------------

	void setStatus(ConnectionStatus s)
	{
		// Cameras describe a live session: gone the moment the Root leaves CONNECTED.
		if (s != ConnectionStatus.CONNECTED)
			this.cameras = List.of();
		this.statusValue = s;
		for (Consumer<ConnectionStatus> listener : statusListeners)
			listener.accept(s);
	}

	void setCameras(List<CameraInfo> newCameras) { this.cameras = List.copyOf(newCameras); }

	void setNetworkUnstable(boolean unstable) { this.networkUnstable = unstable; }

	int getConsecutiveHeartbeatMisses() { return consecutiveHeartbeatMisses; }

	void setConsecutiveHeartbeatMisses(int n) { this.consecutiveHeartbeatMisses = n; }

	int getConsecutiveHealthyBeats() { return consecutiveHealthyBeats; }

	void setConsecutiveHealthyBeats(int n) { this.consecutiveHealthyBeats = n; }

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
