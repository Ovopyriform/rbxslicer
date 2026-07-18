package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Request a list of print jobs stored on the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ListFiles}.
 */
public class ListFiles extends RoboxTxPacket
{
	public ListFiles()
	{
		super(TxPacketTypeEnum.LIST_FILES, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
