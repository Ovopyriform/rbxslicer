package org.rbxslicer.postprocessor.time;

/**
 * One extruder's accumulated volume + duration breakdown. Ported verbatim from the legacy
 * {@code timeCalc.ExtruderTimeAndVolumeCalcComponent}.
 */
public class ExtruderTimeAndVolumeCalcComponent
{
	private double volume;
	private final TimeCalcComponent duration = new TimeCalcComponent();

	public void incrementVolume(double increment)
	{
		volume += increment;
	}

	public double getVolume()
	{
		return volume;
	}

	public TimeCalcComponent getDuration()
	{
		return duration;
	}
}
