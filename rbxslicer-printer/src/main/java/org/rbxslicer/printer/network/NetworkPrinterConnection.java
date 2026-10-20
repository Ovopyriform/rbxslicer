package org.rbxslicer.printer.network;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.IPrinterConnection;
import org.rbxslicer.printer.manager.IRootPrintJobHost;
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
public class NetworkPrinterConnection implements IPrinterConnection, IRootPrintJobHost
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

	/** Print-job file transfer to the Root; created on first use so no key material loads until a job is sent. */
	private volatile RootSftpUploader uploader;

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
		this(server, printerID, codec, new RootHttpClient(
				() -> server.getDiscoveredRoot().getServerAddress(), objectMapper), null);
	}

	/**
	 * Test seam: a caller-built HTTP client (e.g. aimed at a stub Root on a free port) and, optionally,
	 * an uploader other than the one using the bundled SSH identity.
	 */
	NetworkPrinterConnection(RegisteredServer server, String printerID, CommandCodec codec,
			RootHttpClient client, RootSftpUploader uploader)
	{
		this.server = server;
		this.printerID = printerID;
		this.codec = codec;
		this.client = client;
		this.uploader = uploader;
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
	// IRootPrintJobHost — hand the Root a whole job instead of streaming it
	// -------------------------------------------------------------------------

	/** Root takes a cancel synchronously (heaters off, abort, cancel macro), so allow it longer than a poll. */
	private static final int CANCEL_READ_TIMEOUT_MS = 15_000;

	@Override
	public void uploadJobFile(String jobId, Path gcodeFile, LongConsumer bytesTransferred,
			BooleanSupplier cancelled) throws PrinterConnectionException
	{
		uploader().upload(server.getDiscoveredRoot().getServerAddress(), jobId, gcodeFile,
				bytesTransferred, cancelled);
	}

	@Override
	public void sendStatistics(String statisticsJson) throws PrinterConnectionException
	{
		postToRoot("/api/" + printerID + "/printerControl/sendStatistics", jsonEscape(statisticsJson),
				HTTP_DEFAULT_READ_TIMEOUT_MS, "send job statistics");
	}

	@Override
	public void startPrintJob(String jobId) throws PrinterConnectionException
	{
		// The body is the bare id: Root strips quotes if present, but never needs them.
		postToRoot("/api/" + printerID + "/remoteControl/printJob", jobId,
				HTTP_DEFAULT_READ_TIMEOUT_MS, "start print job " + jobId);
	}

	@Override
	public void cancelPrint(boolean safetyOn) throws PrinterConnectionException
	{
		// Unlike printJob, Root's cancel endpoint only parses the boolean when it arrives quoted
		// (legacy RemoteClient: "Not sure why this needs to be in quotes, but it doesn't work without").
		postToRoot("/api/" + printerID + "/remoteControl/cancel/", "\"" + safetyOn + "\"",
				CANCEL_READ_TIMEOUT_MS, "cancel print");
	}

	// -------------------------------------------------------------------------
	// Internals
	// -------------------------------------------------------------------------

	private static final int HTTP_DEFAULT_READ_TIMEOUT_MS = 5000;

	private RootSftpUploader uploader()
	{
		RootSftpUploader current = uploader;
		if (current == null)
		{
			current = new RootSftpUploader(RootSshCredentials.bundled());
			uploader = current;
		}
		return current;
	}

	/** POSTs {@code body} to a Root print-job endpoint; any non-2xx or I/O failure becomes a {@link PrinterConnectionException}. */
	private void postToRoot(String path, String body, int readTimeoutMs, String what) throws PrinterConnectionException
	{
		String address = server.getDiscoveredRoot().getServerAddress();
		try
		{
			String response = client.postForBody(path, RootBasicAuth.header(server.getPin()), body, readTimeoutMs);
			if (response == null)
				throw new PrinterConnectionException(
						"Root at " + address + " refused to " + what + " on printer " + printerID);
		}
		catch (java.io.IOException ex)
		{
			throw new PrinterConnectionException(
					"Root at " + address + " unreachable when asked to " + what + " on printer "
							+ printerID + ": " + ex.getMessage(), ex);
		}
	}

	/**
	 * Escapes every character above 0x7F as a four-hex-digit JSON unicode escape (backslash, 'u',
	 * digits), as legacy's {@code SystemUtils.jsonEscape} did, so the body is pure ASCII whatever
	 * encoding Root decodes it with. Valid JSON is unaffected: those characters only occur inside
	 * strings, where the escape means the same character.
	 */
	static String jsonEscape(String json)
	{
		StringBuilder escaped = new StringBuilder(json.length());
		for (int i = 0; i < json.length(); i++)
		{
			char c = json.charAt(i);
			if (c > 0x7F)
				escaped.append(String.format("\\u%04x", (int) c));
			else
				escaped.append(c);
		}
		return escaped.toString();
	}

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
