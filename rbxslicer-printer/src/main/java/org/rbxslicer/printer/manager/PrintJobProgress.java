package org.rbxslicer.printer.manager;

/**
 * Progress of getting a print job onto a printer, reported by
 * {@link PrinterSubsystem#startPrintJob}. Once the job is running, progress is the printer's own
 * line number (see {@code PrinterState#getPrintJobLineNumber}), not this.
 *
 * @param phase    what the sender is doing
 * @param fraction how far through {@code phase} it is, 0..1
 */
public record PrintJobProgress(Phase phase, double fraction)
{
	/** The stages of sending a job. */
	public enum Phase
	{
		/** Moving the gcode to the printer (or its Root). */
		TRANSFERRING,
		/** The gcode is there; telling the printer to start. */
		STARTING
	}
}
