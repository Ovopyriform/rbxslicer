package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Begin sending a print job file to the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SendPrintFileStart}.
 */
public class SendPrintFileStart extends RoboxTxPacket
{
	public SendPrintFileStart()
	{
		super(TxPacketTypeEnum.SEND_PRINT_FILE_START, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}
}
