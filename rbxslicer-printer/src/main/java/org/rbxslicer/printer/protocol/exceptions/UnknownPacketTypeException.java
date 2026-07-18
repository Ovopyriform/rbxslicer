package org.rbxslicer.printer.protocol.exceptions;

public class UnknownPacketTypeException extends Exception
{
	public UnknownPacketTypeException() {}

	public UnknownPacketTypeException(String msg)
	{
		super(msg);
	}
}
