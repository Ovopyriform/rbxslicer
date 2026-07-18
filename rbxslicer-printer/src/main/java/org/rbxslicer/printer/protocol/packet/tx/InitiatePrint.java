package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Start printing a previously uploaded job.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.InitiatePrint}.
 */
public class InitiatePrint extends RoboxTxPacket
{
	public InitiatePrint()
	{
		super(TxPacketTypeEnum.INITIATE_PRINT, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
