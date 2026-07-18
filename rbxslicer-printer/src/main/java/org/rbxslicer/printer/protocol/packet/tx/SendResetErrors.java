package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Clear all firmware error flags on the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SendResetErrors}.
 */
public class SendResetErrors extends RoboxTxPacket
{
	public SendResetErrors()
	{
		super(TxPacketTypeEnum.RESET_ERRORS, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
