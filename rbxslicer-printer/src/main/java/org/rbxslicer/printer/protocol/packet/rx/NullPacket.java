package org.rbxslicer.printer.protocol.packet.rx;

/**
 * Sentinel/placeholder packet — zero length, no command byte.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.NullPacket}.
 */
public class NullPacket extends RoboxRxPacket
{
	public NullPacket()
	{
		super(RxPacketTypeEnum.NULL_PACKET, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		return true;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 0;
	}
}
