package org.rbxslicer.printer.protocol.domain;

/**
 * Reason the printer is waiting before resuming operation.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.WhyAreWeWaitingState}.
 */
public enum WhyAreWeWaitingState
{
	NOT_WAITING(0),
	COOLING(1),
	BED_HEATING(2),
	NOZZLE_HEATING(3);

	public static WhyAreWeWaitingState modeFromValue(Integer valueOf)
	{
		for (WhyAreWeWaitingState mode : WhyAreWeWaitingState.values())
		{
			if (mode.getValue() == valueOf)
				return mode;
		}
		return null;
	}

	private final int value;

	private WhyAreWeWaitingState(int value)
	{
		this.value = value;
	}

	public int getValue()
	{
		return value;
	}
}
