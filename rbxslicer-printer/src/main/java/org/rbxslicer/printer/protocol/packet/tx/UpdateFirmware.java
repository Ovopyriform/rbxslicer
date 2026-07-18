package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Initiate a firmware update on the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.UpdateFirmware}.
 *
 * <p>Payload is the 16-byte id of a firmware file already transferred to the SD card via the
 * usual file-transfer commands ({@code START_OF_DATA_FILE}/{@code DATA_FILE_CHUNK}/
 * {@code END_OF_DATA_FILE}) — the caller must set it via the inherited
 * {@link #setMessagePayload(String)} before sending, the same convention used by
 * {@link InitiatePrint} and {@link SendPrintFileStart} for their job ids. Firmware
 * (`command.c`) waits for the full 17-byte command before acting; a shorter payload leaves it
 * waiting indefinitely rather than replying with an error.
 */
public class UpdateFirmware extends RoboxTxPacket
{
	public UpdateFirmware()
	{
		super(TxPacketTypeEnum.UPDATE_FIRMWARE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
