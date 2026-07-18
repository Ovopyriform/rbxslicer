package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Erase and format filament reel 0 EEPROM.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.FormatReel0EEPROM}.
 */
public class FormatReel0EEPROM extends RoboxTxPacket
{
	public FormatReel0EEPROM()
	{
		super(TxPacketTypeEnum.FORMAT_REEL_0_EEPROM, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
