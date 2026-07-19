package org.rbxslicer.printer.network.discovery;

import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Serializable snapshot of a {@link RegisteredServer} for {@link RegisteredServerStore}.
 *
 * <p><b>Security:</b> {@link #getPin()} is written to the backing store as plain text (see
 * {@link PreferencesRegisteredServerStore} for the on-disk location). This mirrors legacy
 * AutoMaker's behaviour and is an accepted trade-off for auto-reconnecting without re-prompting the
 * user each session. Never log this value.
 *
 * <p>Does not carry {@link org.rbxslicer.printer.ConnectionStatus} — every Root is restored
 * {@link org.rbxslicer.printer.ConnectionStatus#DISCONNECTED} and reconnected by the heartbeat's
 * recovery path; see {@link ServerManager#restore}.
 */
public final class PersistedServer
{
	private final DiscoveredServer discovered;
	private final String pin;
	private final PrinterServerProtocol protocol;

	@JsonCreator
	public PersistedServer(
			@JsonProperty("discovered") DiscoveredServer discovered,
			@JsonProperty("pin") String pin,
			@JsonProperty("protocol") PrinterServerProtocol protocol)
	{
		this.discovered = discovered;
		this.pin = pin;
		this.protocol = protocol;
	}

	public DiscoveredServer getDiscovered() { return discovered; }
	public String getPin() { return pin; }
	public PrinterServerProtocol getProtocol() { return protocol; }
}
