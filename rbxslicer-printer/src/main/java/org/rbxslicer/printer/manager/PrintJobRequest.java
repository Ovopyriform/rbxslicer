package org.rbxslicer.printer.manager;

import java.nio.file.Path;

/**
 * Everything needed to send one sliced, post-processed print job to a printer.
 *
 * @param jobId          the 16-character job id the post-processor stamped into the gcode and its
 *                       statistics — what the printer reports as its running job
 * @param gcodeFile      the post-processed gcode on local disk
 * @param statisticsJson the job's {@code PrintJobStatistics} serialised as legacy did (sent to a
 *                       Root alongside the gcode; unused for a directly-connected printer)
 * @param totalLines     how many lines {@code gcodeFile} holds, for transfer progress; {@code 0}
 *                       if unknown
 * @param extruderE      the filament fitted on extruder E, for {@link FilamentScalarNeutraliser}
 * @param extruderD      the filament fitted on extruder D, likewise
 */
public record PrintJobRequest(String jobId, Path gcodeFile, String statisticsJson, int totalLines,
		FilamentFit extruderE, FilamentFit extruderD)
{
	/** Length of a Robox print job id. */
	public static final int JOB_ID_LENGTH = 16;

	public PrintJobRequest
	{
		if (jobId == null || jobId.length() != JOB_ID_LENGTH)
			throw new IllegalArgumentException("A print job id is exactly " + JOB_ID_LENGTH + " characters: " + jobId);
		if (gcodeFile == null)
			throw new IllegalArgumentException("A print job needs a gcode file");
		if (extruderE == null || extruderD == null)
			throw new IllegalArgumentException("A print job needs both extruders' filament (use FilamentFit.ABSENT)");
	}

	/**
	 * One extruder's loaded filament, as {@link FilamentScalarNeutraliser#neutralise} and
	 * {@link MaterialTemperatureLoader#load} need it.
	 *
	 * @param fitted       whether the extruder is fitted
	 * @param diameterMm   the real filament diameter (mm); ignored when not {@code fitted}
	 * @param temperatures the material's heater targets to print at, or {@code null} to leave the
	 *                     firmware's own (reel EEPROM) targets for this extruder alone — also the
	 *                     right value for an extruder the job doesn't print with, so that it takes
	 *                     no part in the shared bed and chamber targets
	 */
	public record FilamentFit(boolean fitted, double diameterMm, MaterialTemperatures temperatures)
	{
		/** No extruder fitted. */
		public static final FilamentFit ABSENT = new FilamentFit(false, 0);

		/** A fitted-or-not extruder whose reel temperatures are left as the firmware loaded them. */
		public FilamentFit(boolean fitted, double diameterMm)
		{
			this(fitted, diameterMm, null);
		}
	}

	/**
	 * The heater targets (°C) a material prints at — the library's values, which may differ from the
	 * ones on the physical reel's EEPROM after the user edited the material.
	 *
	 * @param nozzleC           nozzle target after the first layer
	 * @param firstLayerNozzleC nozzle target for the first layer
	 * @param bedC              bed target after the first layer
	 * @param firstLayerBedC    bed target for the first layer
	 * @param ambientC          chamber target
	 */
	public record MaterialTemperatures(int nozzleC, int firstLayerNozzleC, int bedC, int firstLayerBedC, int ambientC)
	{
	}
}
