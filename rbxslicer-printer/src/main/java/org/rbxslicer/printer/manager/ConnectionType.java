package org.rbxslicer.printer.manager;

/**
 * Transport type for a printer connection.
 *
 * <p>Typed counterpart to the {@code "USB"} / {@code "NETWORK"} / {@code "VIRTUAL"} strings in
 * {@link org.rbxslicer.printer.DiscoveredPrinter#getConnectionType()}.
 */
public enum ConnectionType
{
	/** Direct serial (USB CDC) connection via JSerialComm. */
	USB,

	/** Logical HTTP connection through a Robox Root network print server. */
	NETWORK,

	/** In-process stand-in printer — no hardware or network involved. */
	VIRTUAL;

	/**
	 * Parse the string from {@link org.rbxslicer.printer.DiscoveredPrinter#getConnectionType()}.
	 *
	 * @param s {@code "USB"}, {@code "NETWORK"}, or {@code "VIRTUAL"}
	 * @return matching enum constant
	 * @throws IllegalArgumentException if {@code s} is not a recognised type
	 */
	public static ConnectionType fromString(String s)
	{
		if ("USB".equals(s))
			return USB;
		if ("NETWORK".equals(s))
			return NETWORK;
		if ("VIRTUAL".equals(s))
			return VIRTUAL;
		throw new IllegalArgumentException("Unknown connection type: " + s);
	}
}
