package org.rbxslicer.printer.protocol.domain;

/**
 * Byte-width constants for the PRINTER_ID_RESPONSE (0xE5) payload.
 * Total: 256 payload bytes + 1 command byte = 257 bytes on the wire.
 *
 * Copied from {@code celtech.roboxbase.comms.remote.PrinterIDDataStructure}.
 */
public final class PrinterIDDataStructure
{
	public static final int modelBytes = 5;
	public static final int editionBytes = 2;
	public static final int weekOfManufactureBytes = 2;
	public static final int yearOfManufactureBytes = 2;
	public static final int poNumberBytes = 7;
	public static final int serialNumberBytes = 4;
	public static final int checkByteBytes = 1;
	public static final int electronicsVersionBytes = 1;
	public static final int firstPadBytes = 40;
	public static final int printerFriendlyNameBytes = 100;
	public static final int secondPadBytes = 86;
	public static final int colourBytes = 6;

	private PrinterIDDataStructure() {}
}
