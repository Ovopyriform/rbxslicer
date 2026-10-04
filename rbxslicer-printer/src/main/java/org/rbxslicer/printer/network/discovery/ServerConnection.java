package org.rbxslicer.printer.network.discovery;

import java.io.IOException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Logical connection to a Robox Root print server.
 *
 * <p>HTTP is stateless — no socket is held open. The "session" is logical:
 * {@link #open()} validates the PIN by calling the authenticated {@code listPrinters} endpoint;
 * {@link #isAlive()} does an unauthenticated {@code whoareyou} probe.
 *
 * <p>HTTP transport is delegated to {@link RootHttpClient}.
 *
 * <p><b>Threading:</b> {@code open()} and {@code isAlive()} perform blocking HTTP I/O —
 * run them on a worker thread, never the JavaFX Application Thread.
 */
class ServerConnection
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final String serverAddress;
	private final String pin;
	private final RootHttpClient client;

	ServerConnection(String serverAddress, String pin, ObjectMapper mapper)
	{
		this.serverAddress = serverAddress;
		this.pin = pin;
		this.client = new RootHttpClient(serverAddress, mapper);
	}

	/**
	 * Validates the PIN by calling the authenticated {@code listPrinters} endpoint.
	 *
	 * <ul>
	 *   <li>{@code 200} → connected.</li>
	 *   <li>{@code 401} → {@link ServerConnectionException} (wrong PIN).</li>
	 *   <li>I/O error → {@link ServerConnectionException} (unreachable).</li>
	 * </ul>
	 *
	 * @throws ServerConnectionException on auth failure or network error
	 */
	void open() throws ServerConnectionException
	{
		LOGGER.info("Opening Root connection to {} (validating PIN)", serverAddress);
		try
		{
			int code = client.getCode("/api/discovery/listPrinters", RootBasicAuth.header(pin));
			if (code == 200)
			{
				LOGGER.info("Root connection established to {}", serverAddress);
				return;
			}
			if (code == 401)
				throw new ServerConnectionException("Root at " + serverAddress + " rejected PIN (401)", true);
			throw new ServerConnectionException("Root at " + serverAddress + " returned HTTP " + code);
		}
		catch (IOException ex)
		{
			throw new ServerConnectionException(
					"Root at " + serverAddress + " unreachable: " + ex.getMessage(), ex);
		}
	}

	/** No-op — HTTP is stateless; no socket is held. */
	void close()
	{
		LOGGER.debug("Root connection closed for {} (no-op — HTTP is stateless)", serverAddress);
	}

	/**
	 * Returns {@code true} if the Root server responds to an unauthenticated {@code whoareyou}
	 * probe. No PIN required.
	 *
	 * @return {@code true} if responding, {@code false} on any failure
	 */
	boolean isAlive()
	{
		return client.whoAreYou() != null;
	}
}
