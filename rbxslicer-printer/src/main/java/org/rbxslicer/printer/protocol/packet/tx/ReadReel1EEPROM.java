package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Read filament reel 1 EEPROM contents.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReadReel1EEPROM}.
 */
public class ReadReel1EEPROM extends RoboxTxPacket
{
	public ReadReel1EEPROM()
	{
		super(TxPacketTypeEnum.READ_REEL_1_EEPROM, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
