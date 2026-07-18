package org.rbxslicer.printer.protocol.domain;

/**
 * Printer busy state.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.BusyStatus}.
 */
public enum BusyStatus
{
	NOT_BUSY(0, null),
	BUSY(1, null),
	LOADING_FILAMENT_E(2, "printerStatus.loadingFilamentE"),
	UNLOADING_FILAMENT_E(3, "printerStatus.ejectingFilamentE"),
	LOADING_FILAMENT_D(4, "printerStatus.loadingFilamentD"),
	UNLOADING_FILAMENT_D(5, "printerStatus.ejectingFilamentD");

	public static BusyStatus modeFromValue(Integer valueOf)
	{
		for (BusyStatus mode : BusyStatus.values())
		{
			if (mode.getValue() == valueOf)
				return mode;
		}
		return null;
	}

	private final int value;
	private final String i18nString;

	private BusyStatus(int value, String i18nString)
	{
		this.value = value;
		this.i18nString = i18nString;
	}

	public int getValue()
	{
		return value;
	}

	public String getI18nString()
	{
		return i18nString;
	}
}
