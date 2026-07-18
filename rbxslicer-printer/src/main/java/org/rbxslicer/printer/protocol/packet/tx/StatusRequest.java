package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Poll the printer for a full status update.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.StatusRequest}.
 */
public class StatusRequest extends RoboxTxPacket
{
	public StatusRequest()
	{
		super(TxPacketTypeEnum.STATUS_REQUEST, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
