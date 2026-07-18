package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

/**
 * Write the printer's cumulative running-hours counter.
 *
 * <p>Firmware {@code COMMAND_WRITE_HOURS_COUNTER} (0xC6); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from. Payload format
 * (8-char fixed-decimal float text) matches what {@link org.rbxslicer.printer.protocol.packet.rx.HoursCounterResponse}
 * expects when reading it back.
 */
public class WriteHoursCounter extends RoboxTxPacket
{
	public WriteHoursCounter()
	{
		super(TxPacketTypeEnum.WRITE_HOURS_COUNTER, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/**
	 * @param hours cumulative running-hours value to write
	 */
	public void setHours(float hours)
	{
		this.setMessagePayload(new FixedDecimalFloatFormat().format(hours));
	}
}
