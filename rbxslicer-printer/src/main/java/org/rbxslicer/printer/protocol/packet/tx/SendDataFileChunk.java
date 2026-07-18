package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Send one chunk of a data file upload (includes sequence number).
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SendDataFileChunk}.
 */
public class SendDataFileChunk extends RoboxTxPacket
{
	public SendDataFileChunk()
	{
		super(TxPacketTypeEnum.DATA_FILE_CHUNK, true, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}
}
