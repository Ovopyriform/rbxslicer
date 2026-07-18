package org.rbxslicer.printer.protocol.packet.tx;

/** TX command 0xB2 — reads printer identity block. Response: PRINTER_ID_RESPONSE (0xE5). */
public class ReadPrinterID extends RoboxTxPacket
{
	public ReadPrinterID()
	{
		super(TxPacketTypeEnum.READ_PRINTER_ID, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
