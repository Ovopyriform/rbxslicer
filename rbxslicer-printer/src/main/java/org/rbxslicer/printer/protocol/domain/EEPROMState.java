package org.rbxslicer.printer.protocol.domain;

/**
 * EEPROM presence and programming state.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.EEPROMState}.
 */
public enum EEPROMState
{
	NOT_PRESENT(0),
	NOT_PROGRAMMED(1),
	PROGRAMMED(2);

	public static EEPROMState modeFromValue(Integer valueOf)
	{
		for (EEPROMState mode : EEPROMState.values())
		{
			if (mode.getValue() == valueOf)
				return mode;
		}
		return null;
	}

	private final int value;

	private EEPROMState(int value)
	{
		this.value = value;
	}

	public int getValue()
	{
		return value;
	}
}
