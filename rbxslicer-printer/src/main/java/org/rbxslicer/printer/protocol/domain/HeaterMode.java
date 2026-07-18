package org.rbxslicer.printer.protocol.domain;

/**
 * Nozzle or bed heater operating mode.
 *
 * <p>Adapted from {@code org.openautomaker.base.printerControl.model.HeaterMode}.
 */
public enum HeaterMode
{
	OFF(0),
	NORMAL(1),
	FIRST_LAYER(2),
	FILAMENT_EJECT(3);

	public static HeaterMode modeFromValue(Integer valueOf)
	{
		for (HeaterMode mode : HeaterMode.values())
		{
			if (mode.getValue() == valueOf)
				return mode;
		}
		return null;
	}

	private final int value;

	private HeaterMode(int value)
	{
		this.value = value;
	}

	public int getValue()
	{
		return value;
	}
}
