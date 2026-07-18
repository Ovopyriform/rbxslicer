package org.rbxslicer.printer.network.discovery;

/**
 * Thrown when a connection to a Robox Root print server fails.
 *
 * <p>Common causes: server unreachable, wrong PIN (HTTP 401).
 * Mirrors {@link org.rbxslicer.printer.manager.PrinterConnectionException}.
 */
public class ServerConnectionException extends Exception
{
	public ServerConnectionException(String message)
	{
		super(message);
	}

	public ServerConnectionException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
