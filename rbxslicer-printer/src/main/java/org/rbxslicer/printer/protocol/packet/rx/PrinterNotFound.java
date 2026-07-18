package org.rbxslicer.printer.protocol.packet.rx;

/**
 * Sentinel used when remote comms determines the requested printer does not exist.
 * Not a wire-protocol packet — it is created programmatically, never parsed from bytes.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.PrinterNotFound}.
 */
public class PrinterNotFound extends RoboxRxPacket
{
	public PrinterNotFound()
	{
		// Legacy: base type uses SEND_FILE intentionally as a sentinel type.
		super(RxPacketTypeEnum.SEND_FILE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);
		return true;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 0;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append(">>>>>>>>>>\n");
		outputString.append("Packet type:");
		outputString.append(getPacketType().name());
		outputString.append("\n");
		outputString.append(">>>>>>>>>>\n");

		return outputString.toString();
	}
}
