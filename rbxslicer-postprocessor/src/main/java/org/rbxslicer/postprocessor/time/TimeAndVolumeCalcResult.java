package org.rbxslicer.postprocessor.time;

/**
 * The three duration/volume buckets {@code TimeAndVolumeCalc.calculateVolumeAndTime} produces:
 * E-feedrate-dependent, D-feedrate-dependent, and feedrate-independent. Ported verbatim from the
 * legacy {@code timeCalc.TimeAndVolumeCalcResult}.
 */
public class TimeAndVolumeCalcResult
{
	private final ExtruderTimeAndVolumeCalcComponent extruderEStats;
	private final ExtruderTimeAndVolumeCalcComponent extruderDStats;
	private final TimeCalcComponent feedrateIndependentDuration;

	public TimeAndVolumeCalcResult(
			ExtruderTimeAndVolumeCalcComponent extruderEStats,
			ExtruderTimeAndVolumeCalcComponent extruderDStats,
			TimeCalcComponent feedrateIndependentDuration)
	{
		this.extruderEStats = extruderEStats;
		this.extruderDStats = extruderDStats;
		this.feedrateIndependentDuration = feedrateIndependentDuration;
	}

	public ExtruderTimeAndVolumeCalcComponent getExtruderEStats()
	{
		return extruderEStats;
	}

	public ExtruderTimeAndVolumeCalcComponent getExtruderDStats()
	{
		return extruderDStats;
	}

	public TimeCalcComponent getFeedrateIndependentDuration()
	{
		return feedrateIndependentDuration;
	}
}
