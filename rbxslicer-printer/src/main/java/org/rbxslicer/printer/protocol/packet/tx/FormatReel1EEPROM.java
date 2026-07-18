package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Erase and format filament reel 1 EEPROM.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.FormatReel1EEPROM}.
 */
public class FormatReel1EEPROM extends RoboxTxPacket
{
	public FormatReel1EEPROM()
	{
		super(TxPacketTypeEnum.FORMAT_REEL_1_EEPROM, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
