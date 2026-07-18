package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Format the printer's SD card.
 *
 * <p>Firmware {@code COMMAND_FORMAT_SD_CARD} (0xFE); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 */
public class FormatSDCard extends RoboxTxPacket
{
	public FormatSDCard()
	{
		super(TxPacketTypeEnum.FORMAT_SD_CARD, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
