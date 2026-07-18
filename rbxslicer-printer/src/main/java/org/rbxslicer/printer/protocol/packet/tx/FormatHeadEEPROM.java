package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Erase and format the print-head EEPROM.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.FormatHeadEEPROM}.
 */
public class FormatHeadEEPROM extends RoboxTxPacket
{
	public FormatHeadEEPROM()
	{
		super(TxPacketTypeEnum.FORMAT_HEAD_EEPROM, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
