package org.rbxslicer.printer.state;

/**
 * One of a printer's independently targetable heaters. Nozzle indices follow the firmware's own
 * heater order (index 0 is {@code S}, index 1 is {@code T} in {@code M104}/{@code M103}).
 */
public enum Heater
{
	NOZZLE_0,
	NOZZLE_1,
	BED,
	/** The chamber; its target is automatic-controlled, so it has no on/off. */
	AMBIENT;

	/** @return true for {@link #NOZZLE_0}/{@link #NOZZLE_1} */
	public boolean isNozzle()
	{
		return this == NOZZLE_0 || this == NOZZLE_1;
	}
}
