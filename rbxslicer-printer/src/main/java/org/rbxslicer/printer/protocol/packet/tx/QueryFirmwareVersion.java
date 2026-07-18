package org.rbxslicer.printer.protocol.packet.tx;

/** TX command 0xB4 — queries firmware version. Response: FIRMWARE_RESPONSE (0xE4). */
public class QueryFirmwareVersion extends RoboxTxPacket
{
	public QueryFirmwareVersion()
	{
		super(TxPacketTypeEnum.QUERY_FIRMWARE_VERSION, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
