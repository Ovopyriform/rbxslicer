package org.rbxslicer.printer.network.discovery;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Builds the HTTP Basic {@code Authorization} header for Robox Root REST API requests.
 *
 * <p>Root uses HTTP Basic auth with the fixed username {@code root} and a 4-digit PIN as the
 * password. Only authenticated endpoints require the header — {@code /api/discovery/whoareyou}
 * is open. A {@code 401} response means the PIN is wrong.
 *
 * <p>Mirrors {@code celtech.roboxbase.comms.remote.StringToBase64Encoder} +
 * {@code PrintServerConnection.getData()} from {@code openautomaker-base}.
 */
public final class RootBasicAuth
{
	private RootBasicAuth() {}

	/**
	 * Builds the value for the {@code Authorization} HTTP request header.
	 *
	 * @param pin the Root server PIN, e.g. {@code "0000"}
	 * @return {@code "Basic <MIME-Base64("root:<pin>")>"}
	 */
	public static String header(String pin)
	{
		byte[] bytes = ("root:" + pin).getBytes(StandardCharsets.UTF_8);
		// Standard (non-MIME) encoder — no 76-char line wrapping, which would otherwise be able to
		// embed a CRLF into this HTTP header value for a long enough credential.
		return "Basic " + Base64.getEncoder().encodeToString(bytes);
	}
}
