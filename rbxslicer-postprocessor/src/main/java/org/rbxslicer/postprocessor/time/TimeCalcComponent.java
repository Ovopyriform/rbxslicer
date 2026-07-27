package org.rbxslicer.postprocessor.time;

import java.util.HashMap;
import java.util.Map;

/**
 * Accumulates a running duration total plus a per-layer breakdown. Ported verbatim from the
 * legacy {@code timeCalc.TimeCalcComponent}.
 */
public class TimeCalcComponent
{
	private double totalDuration;
	private final Map<Integer, Double> layerNumberToPredictedDuration = new HashMap<>();

	public double getTotalDuration()
	{
		return totalDuration;
	}

	public Map<Integer, Double> getLayerNumberToPredictedDuration()
	{
		return layerNumberToPredictedDuration;
	}

	public void incrementDuration(int layerNumber, double duration)
	{
		totalDuration += duration;
		layerNumberToPredictedDuration.merge(layerNumber, duration, Double::sum);
	}
}
