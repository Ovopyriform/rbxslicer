package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.protocol.packet.rx.RxPacketTypeEnum;

/**
 * Robox TX packet type enum — command bytes with MSB clear (host → printer).
 *
 * Adapted from {@code celtech.roboxbase.comms.tx.TxPacketTypeEnum}.
 * Full protocol command set preserved for completeness; only QUERY_FIRMWARE_VERSION
 * and READ_PRINTER_ID are used by the discovery service.
 */
public enum TxPacketTypeEnum
{
	STATUS_REQUEST((byte) 0xB0, 1, false, RxPacketTypeEnum.STATUS_RESPONSE),
	EXECUTE_GCODE((byte) 0x95, 1, true, RxPacketTypeEnum.GCODE_RESPONSE),
	START_OF_DATA_FILE((byte) 0x90, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SEND_PRINT_FILE_START((byte) 0x97, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	DATA_FILE_CHUNK((byte) 0x91, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	END_OF_DATA_FILE((byte) 0x92, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	INITIATE_PRINT((byte) 0x94, 17, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	ABORT_PRINT((byte) 0xFF, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	PAUSE_RESUME_PRINT((byte) 0x98, 2, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	REPORT_ERRORS((byte) 0xB3, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	RESET_ERRORS((byte) 0xC0, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	QUERY_FIRMWARE_VERSION((byte) 0xB4, 1, false, RxPacketTypeEnum.FIRMWARE_RESPONSE),
	/** Payload is the 16-byte id of a firmware file already transferred to the SD card. */
	UPDATE_FIRMWARE((byte) 0x8F, 17, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	WRITE_PRINTER_ID((byte) 0xC1, 257, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	READ_PRINTER_ID((byte) 0xB2, 1, false, RxPacketTypeEnum.PRINTER_ID_RESPONSE),
	WRITE_REEL_0_EEPROM((byte) 0xA2, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	WRITE_REEL_1_EEPROM((byte) 0xA4, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	WRITE_HEAD_EEPROM((byte) 0xA0, 1, true, RxPacketTypeEnum.ACK_WITH_ERRORS),
	READ_REEL_0_EEPROM((byte) 0xA3, 5, false, RxPacketTypeEnum.REEL_0_EEPROM_DATA),
	READ_REEL_1_EEPROM((byte) 0xA5, 5, false, RxPacketTypeEnum.REEL_1_EEPROM_DATA),
	READ_HEAD_EEPROM((byte) 0xA1, 5, false, RxPacketTypeEnum.HEAD_EEPROM_DATA),
	FORMAT_REEL_0_EEPROM((byte) 0xF9, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	FORMAT_REEL_1_EEPROM((byte) 0xFA, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	FORMAT_HEAD_EEPROM((byte) 0xF8, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_AMBIENT_LED_COLOUR((byte) 0xC2, 7, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_REEL_LED_COLOUR((byte) 0xC5, 7, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_TEMPERATURES((byte) 0xC3, 57, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_E_FEED_RATE_MULTIPLIER((byte) 0xC7, 9, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_D_FEED_RATE_MULTIPLIER((byte) 0xC4, 9, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_E_FILAMENT_INFO((byte) 0xC8, 17, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_D_FILAMENT_INFO((byte) 0xC9, 17, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	LIST_FILES((byte) 0x96, 1, false, RxPacketTypeEnum.LIST_FILES_RESPONSE),
	READ_SEND_FILE_REPORT((byte) 0x93, 1, false, RxPacketTypeEnum.SEND_FILE),
	READ_HOURS_COUNTER((byte) 0xB6, 1, false, RxPacketTypeEnum.HOURS_COUNTER),
	READ_DEBUG_DATA((byte) 0xFC, 1, false, RxPacketTypeEnum.DEBUG_DATA),
	SHOW_SD_CARD_STATE((byte) 0xBB, 1, false, RxPacketTypeEnum.SD_CARD_STATE),
	WRITE_HOURS_COUNTER((byte) 0xC6, 9, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	SET_HEAD_POWER((byte) 0xCA, 2, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	/** Variable payload: {@code addr[8 hex]} + {@code len[4 hex]} + hex data. Debug-only backdoor — unrestricted read/write of any 32-bit address in the printer's address space. */
	MEMORY_RW((byte) 0xF0, 1, false, RxPacketTypeEnum.MEMORY_RW),
	/** Debug-only; see {@link RxPacketTypeEnum#BENS_INFO} — not wired into any production flow. */
	READ_BENS_INFO((byte) 0xFB, 1, false, RxPacketTypeEnum.BENS_INFO),
	/** Board resets after the ack finishes transmitting; no further reply follows. */
	RESET((byte) 0xFD, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS),
	FORMAT_SD_CARD((byte) 0xFE, 1, false, RxPacketTypeEnum.ACK_WITH_ERRORS);

	private final byte commandByte;
	private final int packetSize;
	private final boolean containsLengthField;
	private final RxPacketTypeEnum expectsResponse;

	private TxPacketTypeEnum(byte commandByte, int packetSize, boolean containsLengthField, RxPacketTypeEnum expectsResponse)
	{
		this.commandByte = commandByte;
		this.packetSize = packetSize;
		this.containsLengthField = containsLengthField;
		this.expectsResponse = expectsResponse;
	}

	public byte getCommandByte()
	{
		return commandByte;
	}

	public int getPacketSize()
	{
		return packetSize;
	}

	public boolean containsLengthField()
	{
		return containsLengthField;
	}

	/** @return the {@link RxPacketTypeEnum} this command expects in reply */
	public RxPacketTypeEnum getExpectedResponse()
	{
		return expectsResponse;
	}

	public static TxPacketTypeEnum getEnumForCommand(byte commandByte)
	{
		for (TxPacketTypeEnum type : TxPacketTypeEnum.values())
		{
			if (type.getCommandByte() == commandByte)
				return type;
		}
		return null;
	}
}
