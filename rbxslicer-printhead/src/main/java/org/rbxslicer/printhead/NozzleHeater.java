package org.rbxslicer.printhead;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A nozzle heater's thermistor calibration and safety limit. {@code beta}/{@code tcal} are the
 * Steinhart-Hart-style thermistor constants used to convert a measured resistance to a
 * temperature; they are per-heater, not per-nozzle, matching the legacy {@code nozzleHeaters}
 * array in {@code .roboxhead} files.
 */
public final class NozzleHeater
{
	private final int maximumTemperatureC;
	private final float beta;
	private final float tcal;

	@JsonCreator
	public NozzleHeater(
			@JsonProperty("maximumTemperatureC") int maximumTemperatureC,
			@JsonProperty("beta") float beta,
			@JsonProperty("tcal") float tcal)
	{
		this.maximumTemperatureC = maximumTemperatureC;
		this.beta = beta;
		this.tcal = tcal;
	}

	public int getMaximumTemperatureC() { return maximumTemperatureC; }
	public float getBeta() { return beta; }
	public float getTcal() { return tcal; }

	@Override
	public String toString()
	{
		return "NozzleHeater{maximumTemperatureC=" + maximumTemperatureC + ", beta=" + beta + ", tcal=" + tcal + '}';
	}
}
