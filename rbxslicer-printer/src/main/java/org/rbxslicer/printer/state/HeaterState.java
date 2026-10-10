package org.rbxslicer.printer.state;

import org.rbxslicer.printer.protocol.domain.HeaterMode;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable snapshot of a single heater (nozzle 0, nozzle 1, or bed) from a {@code StatusResponse}
 * poll. Nozzle and bed heaters share this shape; ambient (build chamber) does not have a
 * {@link HeaterMode} or first-layer target, so it is represented as plain fields on
 * {@link PrinterState} instead.
 */
public final class HeaterState
{
	/** Default value before the first successful poll, or when a heater is reported off. */
	public static final HeaterState OFF = new HeaterState(HeaterMode.OFF, 0, 0, 0);

	private final HeaterMode mode;
	private final int currentTemperature;
	private final int targetTemperature;
	private final int firstLayerTargetTemperature;

	@JsonCreator
	public HeaterState(
			@JsonProperty("mode") HeaterMode mode,
			@JsonProperty("currentTemperature") int currentTemperature,
			@JsonProperty("targetTemperature") int targetTemperature,
			@JsonProperty("firstLayerTargetTemperature") int firstLayerTargetTemperature)
	{
		this.mode = mode;
		this.currentTemperature = currentTemperature;
		this.targetTemperature = targetTemperature;
		this.firstLayerTargetTemperature = firstLayerTargetTemperature;
	}

	public HeaterMode getMode() { return mode; }
	public int getCurrentTemperature() { return currentTemperature; }
	public int getTargetTemperature() { return targetTemperature; }
	public int getFirstLayerTargetTemperature() { return firstLayerTargetTemperature; }

	/** @return a copy with {@code target} as the target temperature (the first-layer target is unchanged) */
	public HeaterState withTarget(int target)
	{
		return new HeaterState(mode, currentTemperature, target, firstLayerTargetTemperature);
	}

	/** @return a copy with {@code target} as the first-layer target temperature */
	public HeaterState withFirstLayerTarget(int target)
	{
		return new HeaterState(mode, currentTemperature, targetTemperature, target);
	}

	/** @return a copy in {@code newMode} */
	public HeaterState withMode(HeaterMode newMode)
	{
		return new HeaterState(newMode, currentTemperature, targetTemperature, firstLayerTargetTemperature);
	}

	@Override
	public String toString()
	{
		return "HeaterState{mode=" + mode
				+ ", current=" + currentTemperature
				+ ", target=" + targetTemperature
				+ ", firstLayerTarget=" + firstLayerTargetTemperature
				+ '}';
	}
}
