package org.rbxslicer.printer.network.discovery;

/**
 * Protocol constants for the Robox Root print-server discovery protocol.
 *
 * <p>Extracted from {@code NetworkPrinterDiscoveryService} and {@code NetworkPrinterConnection}
 * so that both the Root-discovery and network-printer subsystems share a single source of truth.
 */
public final class ServerProtocol
{
	private ServerProtocol() {}

	/** UDP multicast address used by Robox Root for server discovery. */
	public static final String MULTICAST_ADDRESS = "224.0.0.1";

	/** UDP port that Robox Root listens on for discovery probes. */
	public static final int MULTICAST_PORT = 6889;

	/** HTTP port of the Robox Root REST API. */
	public static final int HTTP_PORT = 8080;

	/** Discovery probe message sent by the client. */
	public static final String DISCOVER_MESSAGE = "Ello?";

	/** Response message sent by a Robox Root that received the probe. */
	public static final String RESPOND_MESSAGE = "IAmHere";
}
