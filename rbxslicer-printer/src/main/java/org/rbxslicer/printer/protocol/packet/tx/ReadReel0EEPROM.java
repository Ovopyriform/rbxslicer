package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Read filament reel 0 EEPROM contents.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReadReel0EEPROM}.
 */
public class ReadReel0EEPROM extends RoboxTxPacket
{
	public ReadReel0EEPROM()
	{
		super(TxPacketTypeEnum.READ_REEL_0_EEPROM, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
