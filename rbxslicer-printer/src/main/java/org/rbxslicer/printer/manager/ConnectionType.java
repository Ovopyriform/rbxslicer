package org.rbxslicer.printer.manager;

/**
 * Transport type for a printer connection.
 *
 * <p>Typed counterpart to the {@code "USB"} / {@code "NETWORK"} strings in
 * {@link org.rbxslicer.printer.DiscoveredPrinter#getConnectionType()}.
 */
public enum ConnectionType
{
	/** Direct serial (USB CDC) connection via JSerialComm. */
	USB,

	/** Logical HTTP connection through a Robox Root network print server. */
	NETWORK;

	/**
	 * Parse the string from {@link org.rbxslicer.printer.DiscoveredPrinter#getConnectionType()}.
	 *
	 * @param s {@code "USB"} or {@code "NETWORK"}
	 * @return matching enum constant
	 * @throws IllegalArgumentException if {@code s} is not a recognised type
	 */
	public static ConnectionType fromString(String s)
	{
		if ("USB".equals(s))
			return USB;
		if ("NETWORK".equals(s))
			return NETWORK;
		throw new IllegalArgumentException("Unknown connection type: " + s);
	}
}
