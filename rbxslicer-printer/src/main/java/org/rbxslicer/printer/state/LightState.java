package org.rbxslicer.printer.state;

/**
 * What the host last <em>told</em> a printer's two lights to do. The printer never reports light
 * state back ({@code SetAmbientLEDColour} and the head-light gcode are write-only), so this is
 * the host's record of its own last successful command, not a reading — it is {@code null} on a
 * {@link org.rbxslicer.printer.manager.RegisteredPrinter} until the first command, and again after
 * the printer disconnects (a power cycle resets both lights).
 *
 * @param chamber  the chamber (ambient LED) light is on — at the printer's own colour, or white
 *                 when {@code daylight}
 * @param daylight the chamber light was set to white; only ever {@code true} with {@code chamber}
 * @param head     the print head's light is on
 */
public record LightState(boolean chamber, boolean daylight, boolean head)
{
	/** @return a copy with the chamber light set; {@code daylight} is dropped when it's off */
	public LightState withChamber(boolean on, boolean daylight)
	{
		return new LightState(on, on && daylight, head);
	}

	/** @return a copy with the head light set */
	public LightState withHead(boolean on)
	{
		return new LightState(chamber, daylight, on);
	}
}
