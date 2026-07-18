package org.rbxslicer.printer.protocol.packet.rx;

/**
 * Response to SHOW_SD_CARD_STATE — whether an SD card is present in the printer.
 *
 * <p>Firmware {@code REPORT_SD_CARD_STATE} (0xEB); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 */
public class SDCardStateResponse extends RoboxRxPacket
{
	private boolean cardPresent;

	public SDCardStateResponse()
	{
		super(RxPacketTypeEnum.SD_CARD_STATE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		// Firmware: '1' = card absent (card-detect switch open), '0' = present.
		this.cardPresent = byteData[1] == '0';

		return true;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 2;
	}

	/**
	 * @return {@code true} if an SD card is present in the printer
	 */
	public boolean isCardPresent()
	{
		return cardPresent;
	}

	@Override
	public String toString()
	{
		return ">>>---<<<\nPacket type: " + getPacketType().name()
				+ "\nSD card present: " + cardPresent + "\n>>>---<<<";
	}
}
