package org.rbxslicer.postprocessor.nozzle;

/**
 * Thrown when a close strategy cannot find enough extrusion volume to close over. Ported
 * verbatim from the legacy {@code postprocessor.NotEnoughAvailableExtrusionException} — the only
 * one of the four legacy close-related checked exceptions that is ever actually thrown (§6 of
 * {@code GCODE_POSTPROCESSING.md}). {@code CannotCloseFromPerimeterException},
 * {@code NoPerimeterToCloseOverException}, and {@code PostProcessingError} are dropped per that
 * section's verdict — dead, never thrown anywhere in the legacy pipeline.
 */
public class NotEnoughAvailableExtrusionException extends Exception
{
	public NotEnoughAvailableExtrusionException(String message)
	{
		super(message);
	}
}
