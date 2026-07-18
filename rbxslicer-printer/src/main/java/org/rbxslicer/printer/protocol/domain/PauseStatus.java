package org.rbxslicer.printer.protocol.domain;

/**
 * Printer pause state.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.PauseStatus}.
 */
public enum PauseStatus
{
	NOT_PAUSED(0, null),
	PAUSE_PENDING(1, "printerStatus.pausing"),
	PAUSED(2, "printerStatus.paused"),
	RESUME_PENDING(3, "printerStatus.resuming"),
	SELFIE_PAUSE(4, "printerStatus.selfie");

	public static PauseStatus modeFromValue(Integer valueOf)
	{
		for (PauseStatus mode : PauseStatus.values())
		{
			if (mode.getValue() == valueOf)
				return mode;
		}
		return null;
	}

	private final int value;
	private final String i18nString;

	private PauseStatus(int value, String i18nString)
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

	@Override
	public String toString()
	{
		return getI18nString();
	}
}
