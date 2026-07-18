package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Abort the current print job.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.AbortPrint}.
 */
public class AbortPrint extends RoboxTxPacket
{
	public AbortPrint()
	{
		super(TxPacketTypeEnum.ABORT_PRINT, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
