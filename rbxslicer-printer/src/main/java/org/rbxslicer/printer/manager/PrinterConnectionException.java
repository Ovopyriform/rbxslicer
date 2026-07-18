package org.rbxslicer.printer.manager;

/**
 * Thrown by {@link IPrinterConnection#open()} when a connection cannot be established.
 * Wraps lower-level transport exceptions (serial I/O, HTTP) so callers need only catch one type.
 */
public class PrinterConnectionException extends Exception
{
	public PrinterConnectionException(String message)
	{
		super(message);
	}

	public PrinterConnectionException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
