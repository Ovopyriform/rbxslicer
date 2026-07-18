package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Request whether an SD card is present in the printer.
 *
 * <p>Firmware {@code COMMAND_SHOW_SD_CARD_STATE} (0xBB); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 */
public class ShowSDCardState extends RoboxTxPacket
{
	public ShowSDCardState()
	{
		super(TxPacketTypeEnum.SHOW_SD_CARD_STATE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
