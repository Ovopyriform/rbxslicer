package org.rbxslicer.printer.protocol.packet.rx;

/**
 * Response to READ_BENS_INFO — ad hoc firmware debug dump.
 *
 * <p>Firmware {@code REPORT_BENS_INFO} (0xFB); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 *
 * <p><strong>Not synchronously readable.</strong> Firmware documents this payload as free-form
 * {@code sprintf}-built ASCII debug text with no length field and a format that "changes without
 * notice" — unlike every other RX type in this library, its wire length cannot be known ahead of
 * time from either a length prefix or a fixed size. {@link RoboxRxPacketFactory#createPacket}
 * still resolves the {@code 0xFB} command byte to this class (so a stray byte isn't reported as
 * an unknown packet type), but {@link #packetLength} deliberately throws rather than guess a
 * length that {@code RoboxSerialExchange} would use to read a fixed number of bytes off the wire
 * — a wrong guess would desynchronise the stream for every subsequent exchange. This class exists
 * to model the command byte, not to support sending {@code READ_BENS_INFO} through this library's
 * synchronous exchange.
 */
public class BensInfoResponse extends RoboxRxPacket
{
	public BensInfoResponse()
	{
		super(RxPacketTypeEnum.BENS_INFO, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		throw new UnsupportedOperationException(
				"REPORT_BENS_INFO (0xFB) has no length field and no fixed size; it cannot be "
				+ "parsed generically. See class javadoc.");
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		throw new UnsupportedOperationException(
				"REPORT_BENS_INFO (0xFB) has no length field and no fixed size; RoboxSerialExchange "
				+ "cannot frame it. See class javadoc.");
	}
}
