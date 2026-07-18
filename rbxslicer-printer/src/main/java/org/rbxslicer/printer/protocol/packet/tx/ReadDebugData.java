package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Request raw firmware debug data from the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReadDebugData}.
 */
public class ReadDebugData extends RoboxTxPacket
{
	public ReadDebugData()
	{
		super(TxPacketTypeEnum.READ_DEBUG_DATA, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
