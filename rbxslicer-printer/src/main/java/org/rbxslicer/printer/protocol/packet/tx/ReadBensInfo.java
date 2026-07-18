package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Request the ad hoc "Ben's info" debug dump.
 *
 * <p>Firmware {@code COMMAND_READ_BENS_INFO} (0xFB); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 *
 * <p><strong>Not wired into any production flow.</strong> The reply,
 * {@link org.rbxslicer.printer.protocol.packet.rx.RxPacketTypeEnum#BENS_INFO}, is free-form
 * ASCII with no length field and no fixed size — its format "changes without notice" per
 * firmware's own documentation, and {@code RoboxSerialExchange} cannot frame a response with
 * neither a length field nor a known fixed length. This class exists so the command byte is
 * modelled, not so it can be safely sent over this library's synchronous exchange.
 */
public class ReadBensInfo extends RoboxTxPacket
{
	public ReadBensInfo()
	{
		super(TxPacketTypeEnum.READ_BENS_INFO, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
