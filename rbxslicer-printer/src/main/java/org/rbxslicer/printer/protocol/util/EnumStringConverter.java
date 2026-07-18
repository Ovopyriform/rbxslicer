package org.rbxslicer.printer.protocol.util;

import java.nio.charset.StandardCharsets;

/**
 * Converts small integers to/from single-character ASCII strings for on-wire encoding.
 * Uses an offset of 65 ('A') so 0 maps to 'A', 1 to 'B', etc.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.EnumStringConverter}.
 */
public final class EnumStringConverter
{
	private static final int CHAR_A_VAL = 65;

	private EnumStringConverter() {}

	/**
	 * Convert an int (must be &lt; 256 − 65) to a single-character string.
	 *
	 * @param intVal the value to encode
	 * @return single-character string
	 * @throws IllegalArgumentException if {@code intVal} would encode to a byte &gt;= 256
	 */
	public static String intToString(int intVal)
	{
		if (intVal < 0 || intVal >= 256 - CHAR_A_VAL)
			throw new IllegalArgumentException("intVal out of range: " + intVal);
		byte[] bytes = new byte[1];
		bytes[0] = (byte) (intVal + CHAR_A_VAL);
		// ISO-8859-1 is a 1:1 byte<->char mapping for all 256 byte values — required here since the
		// encoded byte may be >= 0x80, which UTF-8 would not round-trip as a single byte.
		return new String(bytes, StandardCharsets.ISO_8859_1);
	}

	/**
	 * Convert a string encoded by {@link #intToString} back to an int.
	 *
	 * @param valString encoded string
	 * @return decoded int
	 */
	public static int stringToInt(String valString)
	{
		byte[] vals = valString.getBytes(StandardCharsets.ISO_8859_1);
		// Mask to unsigned before subtracting — a decoded byte >= 0x80 is negative as a Java byte,
		// and sign-extending it here (rather than treating it as 0-255) would give the wrong int.
		return (vals[0] & 0xFF) - CHAR_A_VAL;
	}
}
