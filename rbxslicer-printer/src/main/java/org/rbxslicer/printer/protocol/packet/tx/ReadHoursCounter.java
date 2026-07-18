package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Request the printer's cumulative running-hours counter.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReadHoursCounter}.
 */
public class ReadHoursCounter extends RoboxTxPacket
{
	public ReadHoursCounter()
	{
		super(TxPacketTypeEnum.READ_HOURS_COUNTER, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
