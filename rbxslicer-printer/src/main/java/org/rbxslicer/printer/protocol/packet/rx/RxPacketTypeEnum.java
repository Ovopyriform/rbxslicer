package org.rbxslicer.printer.protocol.packet.rx;

/**
 * Robox RX packet type enum — command bytes with MSB set (printer → host).
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.RxPacketTypeEnum}.
 *
 * <p>Note: {@code PRINTER_NOT_FOUND} and {@code NULL_PACKET} both use command byte {@code 0x00}
 * and are sentinel objects — never parsed from the wire. {@link #getEnumForCommand} returns
 * {@code NULL_PACKET} for byte {@code 0} because it is declared first.
 */
public enum RxPacketTypeEnum
{
	NULL_PACKET((byte) 0, false, 0, 0),
	STATUS_RESPONSE((byte) 0xE1, false, 0, 0),
	FIRMWARE_RESPONSE((byte) 0xE4, false, 0, 0),
	ACK_WITH_ERRORS((byte) 0xE3, false, 0, 0),
	PRINTER_ID_RESPONSE((byte) 0xE5, false, 0, 0),
	REEL_0_EEPROM_DATA((byte) 0xE6, false, 0, 0),
	REEL_1_EEPROM_DATA((byte) 0xE8, false, 0, 0),
	HEAD_EEPROM_DATA((byte) 0xE2, false, 0, 0),
	/** Length field is a byte count of the trailing GCode text. */
	GCODE_RESPONSE((byte) 0xE7, true, 4, 1),
	/** Length field is a count of 16-byte print-job IDs, not a byte count. */
	LIST_FILES_RESPONSE((byte) 0xE0, true, 2, 16),
	SEND_FILE((byte) 0xE9, false, 0, 0),
	HOURS_COUNTER((byte) 0xEA, false, 0, 0),
	DEBUG_DATA((byte) 0xEF, false, 0, 0),
	SD_CARD_STATE((byte) 0xEB, false, 0, 0),
	MEMORY_RW((byte) 0xF0, false, 0, 0),
	/**
	 * Debug-only, free-form ASCII dump with no length field and no fixed size — see class
	 * javadoc on {@link BensInfoResponse}. Recognised so a stray {@code 0xFB} byte doesn't throw
	 * {@code UnknownPacketTypeException}, but not synchronously readable by
	 * {@code RoboxSerialExchange}; {@code READ_BENS_INFO} is not wired into any production flow.
	 */
	BENS_INFO((byte) 0xFB, false, 0, 0),
	/** Sentinel — not a wire type; shares byte 0x00 with NULL_PACKET. Created programmatically. */
	PRINTER_NOT_FOUND((byte) 0, false, 0, 0);

	private final byte commandByte;
	private final boolean containsLengthField;
	private final int lengthFieldSize;
	private final int lengthUnitBytes;

	private RxPacketTypeEnum(byte commandByte, boolean containsLengthField, int lengthFieldSize,
			int lengthUnitBytes)
	{
		this.commandByte = commandByte;
		this.containsLengthField = containsLengthField;
		this.lengthFieldSize = lengthFieldSize;
		this.lengthUnitBytes = lengthUnitBytes;
	}

	public byte getCommandByte()
	{
		return commandByte;
	}

	public boolean containsLengthField()
	{
		return containsLengthField;
	}

	public int getLengthFieldSize()
	{
		return lengthFieldSize;
	}

	/**
	 * @return the number of payload bytes per unit of the decoded length-field value
	 *         (e.g. {@code 16} for {@link #LIST_FILES_RESPONSE}, whose length field counts
	 *         fixed-size IDs rather than bytes); {@code 0} for types with no length field
	 */
	public int getLengthUnitBytes()
	{
		return lengthUnitBytes;
	}

	/**
	 * @param commandByte the raw command byte from the wire
	 * @return matching enum constant, or {@code null} if unknown
	 */
	public static RxPacketTypeEnum getEnumForCommand(byte commandByte)
	{
		for (RxPacketTypeEnum type : RxPacketTypeEnum.values())
		{
			if (type.getCommandByte() == commandByte)
				return type;
		}
		return null;
	}
}
