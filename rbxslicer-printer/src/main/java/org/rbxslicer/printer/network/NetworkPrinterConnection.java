package org.rbxslicer.printer.network;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.IPrinterConnection;
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.network.discovery.RootBasicAuth;
import org.rbxslicer.printer.network.discovery.RootHttpClient;
import org.rbxslicer.printer.protocol.json.CommandCodec;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Logical connection to a Robox printer attached to a Robox Root network print server.
 *
 * <p>Uses per-printer Root REST endpoints for session management:
 * <ul>
 *   <li>{@link #open()} — {@code POST /api/{printerID}/printerControl/connect}</li>
 *   <li>{@link #close()} — {@code POST /api/{printerID}/printerControl/disconnect}</li>
 *   <li>{@link #isAlive()} — re-issues the connect POST; the server-side is idempotent</li>
 * </ul>
 *
 * <p>The Root server address and PIN are resolved live from the {@link RegisteredServer} on
 * every request, so an IP address change caused by a DHCP lease renewal is handled
 * transparently — no rebuild is required.
 *
 * <p>User-initiated: the {@link org.rbxslicer.printer.manager.PrinterManager} creates this
 * connection only when the user explicitly calls
 * {@link org.rbxslicer.printer.manager.PrinterManager#connectNetwork(org.rbxslicer.printer.DiscoveredPrinter, RegisteredServer)};
 * network printers are never auto-connected.
 *
 * <p><b>Threading:</b> {@code open()} and {@code isAlive()} perform blocking HTTP I/O —
 * run them on a worker thread, never the JavaFX Application Thread.
 */
public class NetworkPrinterConnection implements IPrinterConnection
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Root server this printer is attached to. Address and PIN resolved live per call. */
	private final RegisteredServer server;

	/**
	 * Full printer ID from the Root {@code listPrinters} response, e.g.
	 * {@code "RBX01-sm-1426-RBX-0001-C"}. Used as the URL path segment for printer-specific
	 * Root API endpoints.
	 */
	private final String printerID;

	/**
	 * HTTP transport. The address supplier is backed by the live {@link RegisteredServer} so
	 * DHCP address changes are picked up automatically.
	 */
	private final RootHttpClient client;

	/**
	 * Codec that serialises TX packets to JSON and deserialises JSON RX responses.
	 * The codec is selected by {@link org.rbxslicer.printer.manager.PrinterConnectionFactory}
	 * based on the server's {@link org.rbxslicer.printer.protocol.json.PrinterServerProtocol}.
	 */
	private final CommandCodec codec;

	/**
	 * @param server    the Root server this printer is attached to; address and PIN are read live
	 * @param printerID full printer ID from {@code listPrinters}, e.g. {@code "RBX01-sm-1426-RBX-0001-C"}
	 * @param codec     command codec appropriate for this server's protocol version
	 */
	public NetworkPrinterConnection(RegisteredServer server, String printerID, CommandCodec codec)
	{
		this(server, printerID, codec, new ObjectMapper());
	}

	/**
	 * @param server       the Root server this printer is attached to; address and PIN are read live
	 * @param printerID    full printer ID from {@code listPrinters}, e.g. {@code "RBX01-sm-1426-RBX-0001-C"}
	 * @param codec        command codec appropriate for this server's protocol version
	 * @param objectMapper shared mapper for the underlying {@link RootHttpClient} — inject the
	 *                     application's single instance in production
	 */
	public NetworkPrinterConnection(RegisteredServer server, String printerID, CommandCodec codec,
			ObjectMapper objectMapper)
	{
		this.server = server;
		this.printerID = printerID;
		this.codec = codec;
		this.client = new RootHttpClient(
				() -> server.getDiscoveredRoot().getServerAddress(), objectMapper);
	}

	/**
	 * Connects the printer by calling the Root {@code printerControl/connect} endpoint.
	 * The Root server-side is idempotent — safe to call on a printer that is already connected.
	 *
	 * @throws PrinterConnectionException if the Root server is unreachable or returns a non-2xx code
	 */
	@Override
	public void open() throws PrinterConnectionException
	{
		String address = server.getDiscoveredRoot().getServerAddress();
		LOGGER.info("Opening network connection to printer {} via Root {}", printerID, address);
		try
		{
			int code = client.post(connectPath(), RootBasicAuth.header(server.getPin()));
			if (code >= 200 && code < 300)
			{
				LOGGER.info("Network connection established to printer {} via Root {}",
						printerID, address);
				return;
			}
			throw new PrinterConnectionException(
					"Root at " + address + " returned HTTP " + code
							+ " for printer connect (" + printerID + ")");
		}
		catch (java.io.IOException ex)
		{
			throw new PrinterConnectionException(
					"Root at " + address + " unreachable when connecting printer "
							+ printerID + ": " + ex.getMessage(), ex);
		}
	}

	/**
	 * Disconnects the printer by calling the Root {@code printerControl/disconnect} endpoint.
	 * Swallows all failures so this method is always idempotent, as required by
	 * {@link IPrinterConnection}.
	 */
	@Override
	public void close()
	{
		String address = server.getDiscoveredRoot().getServerAddress();
		LOGGER.debug("Closing network connection to printer {} via Root {}", printerID, address);
		try
		{
			client.post(disconnectPath(), RootBasicAuth.header(server.getPin()));
		}
		catch (Exception ex)
		{
			LOGGER.debug("disconnect call failed for printer {} on Root {}: {}",
					printerID, address, ex.getMessage());
		}
	}

	/**
	 * Returns {@code true} if the Root server accepts the printer-connect POST (2xx response).
	 * The connect endpoint is idempotent on the server — calling it on an already-connected
	 * printer has no side effect.
	 *
	 * @return {@code true} if the server responded with 2xx; {@code false} on any failure
	 */
	@Override
	public boolean isAlive()
	{
		try
		{
			int code = client.post(connectPath(), RootBasicAuth.header(server.getPin()));
			return code >= 200 && code < 300;
		}
		catch (Exception ex)
		{
			LOGGER.debug("isAlive check failed for printer {} on Root {}: {}",
					printerID, server.getDiscoveredRoot().getServerAddress(), ex.getMessage());
			return false;
		}
	}

	/**
	 * Sends a command to the printer via the Root {@code printerControl/writeData} endpoint.
	 * The TX packet is encoded by the connection's {@link CommandCodec} and the JSON response
	 * is decoded back into a typed RX packet by the same codec.
	 *
	 * @param command the TX packet to send
	 * @return the printer's parsed RX response packet
	 * @throws PrinterConnectionException if encoding fails, the Root server is unreachable,
	 *                                    returns a non-2xx code, or the response cannot be decoded
	 */
	@Override
	public RoboxRxPacket send(RoboxTxPacket command) throws PrinterConnectionException
	{
		String address = server.getDiscoveredRoot().getServerAddress();
		try
		{
			String body = codec.encode(command);
			String responseJson = client.postForBody(
					writeDataPath(), RootBasicAuth.header(server.getPin()), body);

			if (responseJson == null)
				throw new PrinterConnectionException(
						"Root at " + address + " returned non-2xx for writeData ("
								+ command.getPacketType() + ") on printer " + printerID);

			return codec.decode(responseJson);
		}
		catch (PrinterConnectionException ex)
		{
			throw ex;
		}
		catch (java.io.IOException ex)
		{
			throw new PrinterConnectionException(
					"Root at " + address + " unreachable when sending "
							+ command.getPacketType() + " to printer " + printerID
							+ ": " + ex.getMessage(), ex);
		}
	}

	@Override
	public ConnectionType getType()
	{
		return ConnectionType.NETWORK;
	}

	// -------------------------------------------------------------------------
	// Internals
	// -------------------------------------------------------------------------

	private String connectPath()
	{
		return "/api/" + printerID + "/printerControl/connect";
	}

	private String disconnectPath()
	{
		return "/api/" + printerID + "/printerControl/disconnect";
	}

	private String writeDataPath()
	{
		return "/api/" + printerID + "/printerControl/writeData";
	}
}
