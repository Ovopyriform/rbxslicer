package org.rbxslicer.printer.protocol.util;

import java.io.UnsupportedEncodingException;
import java.util.Base64;

/**
 * Encodes arbitrary strings as MIME Base64 so all characters have byte values &lt; 0x7F,
 * suitable for Robox ASCII wire fields.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.StringToBase64Encoder}.
 */
public final class StringToBase64Encoder
{
	private StringToBase64Encoder() {}

	/**
	 * Encode as MIME Base64.
	 *
	 * @param plainString input
	 * @return Base64-encoded string
	 */
	public static String encode(String plainString) throws UnsupportedEncodingException
	{
		return Base64.getMimeEncoder().encodeToString(plainString.getBytes("UTF-8"));
	}

	/**
	 * Decode a MIME Base64 string to UTF-8.
	 *
	 * @param encodedString Base64 input
	 * @return decoded string
	 */
	public static String decode(String encodedString) throws UnsupportedEncodingException
	{
		byte[] decodedData = Base64.getMimeDecoder().decode(encodedString);
		return new String(decodedData, "UTF-8");
	}

	/**
	 * Encode as MIME Base64 but trim the input if needed so the encoded result fits within
	 * {@code maxEncodedLength} US-ASCII bytes.
	 *
	 * @param plainString      input
	 * @param maxEncodedLength maximum allowed length of the encoded byte array
	 * @return encoded string that fits within the limit
	 */
	public static String encode(String plainString, int maxEncodedLength) throws UnsupportedEncodingException
	{
		while (encode(plainString).getBytes("US-ASCII").length > maxEncodedLength)
			plainString = plainString.substring(0, plainString.length() - 1);
		return encode(plainString);
	}

	/**
	 * Test whether a string is valid MIME Base64 data by round-tripping it.
	 *
	 * @param testString candidate string
	 * @return {@code true} if it decodes and re-encodes to the same value
	 */
	public static boolean isEncodedData(String testString) throws UnsupportedEncodingException
	{
		try
		{
			String decodedData = decode(testString);
			String encodedData = encode(decodedData);
			return encodedData.equals(testString);
		}
		catch (Exception ex)
		{
			return false;
		}
	}
}
