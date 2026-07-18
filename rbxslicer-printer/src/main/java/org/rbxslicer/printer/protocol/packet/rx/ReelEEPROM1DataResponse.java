package org.rbxslicer.printer.protocol.packet.rx;

/**
 * RX REEL_1_EEPROM_DATA response.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.ReelEEPROM1DataResponse}.
 */
public class ReelEEPROM1DataResponse extends ReelEEPROMDataResponse
{
	public ReelEEPROM1DataResponse()
	{
		super(RxPacketTypeEnum.REEL_1_EEPROM_DATA, false, false);
	}
}
