package org.rbxslicer.printer.virtual;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.rbxslicer.printer.state.HeadPosition;

/**
 * Minimal motion model for a {@link VirtualPrinterConnection}: tracks the head's X/Y/Z from the
 * gcode it is sent, so a jog or a home macro visibly moves a virtual printer. Understands
 * {@code G90}/{@code G91}, {@code G0}/{@code G1} with X/Y/Z words and {@code G28 [X][Y][Z]}
 * (no axes = all); everything else — feed rates, extrusion, temperatures — is ignored.
 *
 * <p>Positions are clamped to {@code [0, max]} per axis — the model's print volume from its
 * {@code .rbxprinter} definition. With no definition to read, the limits fall back to the largest
 * Robox travel (RoboxPRO).
 *
 * <p>Not thread-safe: like the rest of the connection it is only touched from the printer's one
 * comms thread.
 */
final class VirtualMotion
{
	static final float DEFAULT_MAX_X = 300f;
	static final float DEFAULT_MAX_Y = 210f;
	static final float DEFAULT_MAX_Z = 400f;

	private static final Pattern WORD = Pattern.compile("([A-Z])\\s*(-?\\d*\\.?\\d+)?");

	private final float maxX;
	private final float maxY;
	private final float maxZ;
	private float x;
	private float y;
	private float z;
	private boolean relative;

	VirtualMotion()
	{
		this(DEFAULT_MAX_X, DEFAULT_MAX_Y, DEFAULT_MAX_Z);
	}

	/** @param maxX/maxY/maxZ the travel along each axis, in mm */
	VirtualMotion(float maxX, float maxY, float maxZ)
	{
		this.maxX = maxX;
		this.maxY = maxY;
		this.maxZ = maxZ;
	}

	HeadPosition position()
	{
		return new HeadPosition(x, y, z);
	}

	/**
	 * Applies every line of {@code gcode} (split on any newline/carriage return).
	 *
	 * @return whether the head position changed
	 */
	boolean apply(String gcode)
	{
		if (gcode == null)
			return false;
		HeadPosition before = position();
		for (String line : gcode.split("[\\r\\n]+"))
			applyLine(line);
		return !before.equals(position());
	}

	private void applyLine(String raw)
	{
		String line = raw.replaceFirst(";.*$", "").strip().toUpperCase(Locale.ROOT);
		if (line.isEmpty())
			return;

		Matcher words = WORD.matcher(line);
		if (!words.find() || !words.group(1).equals("G") || words.group(2) == null)
			return;

		switch ((int) Float.parseFloat(words.group(2)))
		{
			case 90 -> relative = false;
			case 91 -> relative = true;
			case 0, 1 -> move(words);
			case 28 -> home(words);
			default -> { }
		}
	}

	private void move(Matcher words)
	{
		while (words.find())
		{
			if (words.group(2) == null)
				continue;
			float v = Float.parseFloat(words.group(2));
			switch (words.group(1))
			{
				case "X" -> x = clamp(relative ? x + v : v, maxX);
				case "Y" -> y = clamp(relative ? y + v : v, maxY);
				case "Z" -> z = clamp(relative ? z + v : v, maxZ);
				default -> { }
			}
		}
	}

	private void home(Matcher words)
	{
		boolean any = false;
		while (words.find())
		{
			switch (words.group(1))
			{
				case "X" -> { x = 0; any = true; }
				case "Y" -> { y = 0; any = true; }
				case "Z" -> { z = 0; any = true; }
				default -> { }
			}
		}
		if (!any)
			x = y = z = 0;
	}

	private static float clamp(float v, float max)
	{
		return Math.max(0f, Math.min(max, v));
	}
}
