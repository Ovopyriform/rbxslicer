package org.rbxslicer.printer;

import java.util.Locale;

/**
 * The one definition of how a display colour is spelled inside rbxslicer: a bare, uppercase
 * {@code RRGGBB} string with no {@code #}, no {@code 0x} and no alpha — the same form the wire
 * protocol carries and the bridge contract documents. A {@code #} belongs only at the CSS render
 * edge in the web UI.
 *
 * <p>{@link #normalise} is the tolerant ingress used wherever a colour enters from a foreign
 * spelling (a legacy CSS string, a JavaFX {@code Color#toString()}); {@link #requireBare} is the
 * strict guard used before a colour leaves on the wire.
 */
public final class ColourHex
{
	private static final int RGB_LENGTH = 6;
	private static final int RGBA_LENGTH = 8;

	private ColourHex()
	{
	}

	/**
	 * Converts a colour in any recognised spelling to bare uppercase {@code RRGGBB}. Accepts an
	 * optional {@code #} or {@code 0x} prefix, either case, and a trailing alpha pair
	 * ({@code RRGGBBAA}, as JavaFX writes it), which is dropped.
	 *
	 * @param raw the colour in any spelling; may be {@code null}
	 * @return bare uppercase {@code RRGGBB}, or {@code ""} if {@code raw} is null, blank or not a hex colour
	 */
	public static String normalise(String raw)
	{
		if (raw == null)
			return "";

		String hex = raw.trim();
		if (hex.startsWith("#"))
			hex = hex.substring(1);
		else if (hex.startsWith("0x") || hex.startsWith("0X"))
			hex = hex.substring(2);

		if (hex.length() != RGB_LENGTH && hex.length() != RGBA_LENGTH)
			return "";
		if (!isHex(hex))
			return "";

		return hex.substring(0, RGB_LENGTH).toUpperCase(Locale.ROOT);
	}

	/**
	 * Strict wire guard: {@code colour} must already be exactly six hex digits.
	 *
	 * @param colour the colour about to be written to a packet
	 * @return {@code colour} uppercased
	 * @throws IllegalArgumentException if {@code colour} is null, carries a {@code #}/{@code 0x} prefix or alpha, or isn't six hex digits
	 */
	public static String requireBare(String colour)
	{
		if (colour == null || colour.length() != RGB_LENGTH || !isHex(colour))
			throw new IllegalArgumentException("Colour must be a bare 6-digit RRGGBB hex string, got: " + colour);
		return colour.toUpperCase(Locale.ROOT);
	}

	private static boolean isHex(String s)
	{
		for (int i = 0; i < s.length(); i++)
			if (Character.digit(s.charAt(i), 16) < 0)
				return false;
		return true;
	}
}
