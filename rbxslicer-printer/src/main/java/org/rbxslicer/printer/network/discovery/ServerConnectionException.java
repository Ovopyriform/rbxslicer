package org.rbxslicer.printer.network.discovery;

/**
 * Thrown when a connection to a Robox Root print server fails.
 *
 * <p>Common causes: server unreachable, wrong PIN (HTTP 401).
 * Mirrors {@link org.rbxslicer.printer.manager.PrinterConnectionException}.
 */
public class ServerConnectionException extends Exception
{
	private final boolean authRejected;

	public ServerConnectionException(String message)
	{
		this(message, false);
	}

	/**
	 * @param authRejected {@code true} only when the Root answered and refused the PIN — the one
	 *                     failure that needs user action rather than a retry
	 */
	public ServerConnectionException(String message, boolean authRejected)
	{
		super(message);
		this.authRejected = authRejected;
	}

	public ServerConnectionException(String message, Throwable cause)
	{
		super(message, cause);
		this.authRejected = false;
	}

	/** @return {@code true} if the Root rejected the PIN (HTTP 401); {@code false} for any other failure */
	public boolean isAuthRejected()
	{
		return authRejected;
	}
}
