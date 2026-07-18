package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Begin a chunked data-file upload to the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SendDataFileStart}.
 */
public class SendDataFileStart extends RoboxTxPacket
{
	public SendDataFileStart()
	{
		super(TxPacketTypeEnum.START_OF_DATA_FILE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}
}
