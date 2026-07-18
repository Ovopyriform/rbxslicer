package org.rbxslicer.printer.protocol.packet.rx;

/**
 * RX REEL_0_EEPROM_DATA response.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.ReelEEPROM0DataResponse}.
 */
public class ReelEEPROM0DataResponse extends ReelEEPROMDataResponse
{
	public ReelEEPROM0DataResponse()
	{
		super(RxPacketTypeEnum.REEL_0_EEPROM_DATA, false, false);
	}
}
