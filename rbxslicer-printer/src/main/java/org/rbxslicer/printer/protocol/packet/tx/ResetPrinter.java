package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Reset the printer's processor.
 *
 * <p>Firmware {@code COMMAND_RESET} (0xFD); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 *
 * <p>Firmware waits for the {@code ACK_WITH_ERRORS} reply to finish transmitting, then resets —
 * no further reply is sent after that, and the USB connection will drop.
 */
public class ResetPrinter extends RoboxTxPacket
{
	public ResetPrinter()
	{
		super(TxPacketTypeEnum.RESET, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
