package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Query the current file-upload progress report.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReadSendFileReport}.
 */
public class ReadSendFileReport extends RoboxTxPacket
{
	public ReadSendFileReport()
	{
		super(TxPacketTypeEnum.READ_SEND_FILE_REPORT, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
