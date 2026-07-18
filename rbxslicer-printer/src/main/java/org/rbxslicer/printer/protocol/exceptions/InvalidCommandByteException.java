package org.rbxslicer.printer.protocol.exceptions;

public class InvalidCommandByteException extends Exception
{
	public InvalidCommandByteException() {}

	public InvalidCommandByteException(String msg)
	{
		super(msg);
	}
}
