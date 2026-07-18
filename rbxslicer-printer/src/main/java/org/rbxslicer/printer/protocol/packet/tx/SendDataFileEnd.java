package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Terminate a chunked data-file upload.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SendDataFileEnd}.
 */
public class SendDataFileEnd extends RoboxTxPacket
{
	public SendDataFileEnd()
	{
		super(TxPacketTypeEnum.END_OF_DATA_FILE, true, true);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}
}
