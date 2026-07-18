package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Read the print-head EEPROM contents.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReadHeadEEPROM}.
 */
public class ReadHeadEEPROM extends RoboxTxPacket
{
	public ReadHeadEEPROM()
	{
		super(TxPacketTypeEnum.READ_HEAD_EEPROM, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
