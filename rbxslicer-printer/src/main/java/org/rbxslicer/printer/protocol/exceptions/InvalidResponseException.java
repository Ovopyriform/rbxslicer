package org.rbxslicer.printer.protocol.exceptions;

/** Thrown when a printer response packet type does not match the expected type for the command sent. */
public class InvalidResponseException extends Exception
{
	public InvalidResponseException() {}

	public InvalidResponseException(String msg)
	{
		super(msg);
	}
}
