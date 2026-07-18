package org.rbxslicer.printer.protocol.packet.rx;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

import org.rbxslicer.printer.protocol.exceptions.InvalidCommandByteException;
import org.rbxslicer.printer.protocol.exceptions.UnableToGenerateRoboxPacketException;
import org.rbxslicer.printer.protocol.exceptions.UnknownPacketTypeException;

/**
 * Factory for Robox RX packet instances.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.RoboxRxPacketFactory}.
 *
 * <p>All RX packet types are now wired. Previously deferred STATUS_RESPONSE, HEAD_EEPROM_DATA,
 * REEL_0_EEPROM_DATA, and REEL_1_EEPROM_DATA are now fully supported. SD_CARD_STATE and MEMORY_RW
 * were added to bring this factory to parity with the full firmware report set in
 * {@code Robox-Firmware/src/command.h}. BENS_INFO is registered for recognition only — see
 * {@link BensInfoResponse}.
 */
public final class RoboxRxPacketFactory
{
	/** Pass as {@code requiredFirmwareVersion} when firmware version is not yet known. */
	public static final float USE_LATEST_FIRMWARE_VERSION = -1;

	/** MSB must be set on all RX command bytes. */
	public static final byte COMMAND_BYTE_MASK = (byte) 0x80;

	/**
	 * One constructor reference per supported RX type, shared by the template-instance lookup
	 * ({@link #createPacket(RxPacketTypeEnum)}) and the byte-parsing lookup
	 * ({@link #createPacket(byte[], float)}) — keeps the type→class mapping in one place instead
	 * of two parallel switches.
	 */
	private static final Map<RxPacketTypeEnum, Supplier<RoboxRxPacket>> TEMPLATE_SUPPLIERS = new EnumMap<>(RxPacketTypeEnum.class);
	static
	{
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.NULL_PACKET, NullPacket::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.FIRMWARE_RESPONSE, FirmwareResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.PRINTER_ID_RESPONSE, PrinterIDResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.ACK_WITH_ERRORS, AckResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.GCODE_RESPONSE, GCodeDataResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.LIST_FILES_RESPONSE, ListFilesResponseImpl::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.SEND_FILE, SendFile::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.HOURS_COUNTER, HoursCounterResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.DEBUG_DATA, DebugDataResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.STATUS_RESPONSE, StatusResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.HEAD_EEPROM_DATA, HeadEEPROMDataResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.REEL_0_EEPROM_DATA, ReelEEPROM0DataResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.REEL_1_EEPROM_DATA, ReelEEPROM1DataResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.SD_CARD_STATE, SDCardStateResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.MEMORY_RW, MemoryRWResponse::new);
		TEMPLATE_SUPPLIERS.put(RxPacketTypeEnum.BENS_INFO, BensInfoResponse::new);
	}

	private RoboxRxPacketFactory() {}

	/**
	 * Create a {@link NullPacket} sentinel.
	 *
	 * @return a new uninitialised {@code NullPacket}
	 */
	public static RoboxRxPacket createNullPacket()
	{
		return new NullPacket();
	}

	/**
	 * Create an empty (unpopulated) template packet for the given type.
	 * Used to query {@link RoboxRxPacket#packetLength} before reading payload bytes.
	 *
	 * @param packetType the desired type
	 * @return a new uninitialised instance, or {@code null} if unsupported/deferred
	 */
	public static RoboxRxPacket createPacket(RxPacketTypeEnum packetType)
	{
		if (packetType == null) return null;
		Supplier<RoboxRxPacket> supplier = TEMPLATE_SUPPLIERS.get(packetType);
		return supplier == null ? null : supplier.get();
	}

	/**
	 * Parse a raw byte buffer into a typed, populated RX packet.
	 *
	 * @param inputBytes              full buffer; {@code inputBytes[0]} is the command byte
	 * @param requiredFirmwareVersion pass {@link #USE_LATEST_FIRMWARE_VERSION} when unknown
	 * @return parsed packet
	 * @throws InvalidCommandByteException          if {@code inputBytes[0]} has MSB clear
	 * @throws UnknownPacketTypeException           if the command byte is not a recognised or supported response
	 * @throws UnableToGenerateRoboxPacketException if population fails
	 */
	public static RoboxRxPacket createPacket(byte[] inputBytes, float requiredFirmwareVersion)
			throws InvalidCommandByteException, UnknownPacketTypeException, UnableToGenerateRoboxPacketException
	{
		if ((inputBytes[0] & COMMAND_BYTE_MASK) != COMMAND_BYTE_MASK)
			throw new InvalidCommandByteException("RX command byte has MSB clear: 0x" + String.format("%02X", inputBytes[0]));

		RxPacketTypeEnum packetType = RxPacketTypeEnum.getEnumForCommand(inputBytes[0]);
		if (packetType == null || packetType == RxPacketTypeEnum.NULL_PACKET || packetType == RxPacketTypeEnum.PRINTER_NOT_FOUND)
			throw new UnknownPacketTypeException("Unknown RX command byte: 0x" + String.format("%02X", inputBytes[0]));

		Supplier<RoboxRxPacket> supplier = TEMPLATE_SUPPLIERS.get(packetType);
		if (supplier == null)
			throw new UnknownPacketTypeException("Unsupported response type: " + packetType);

		RoboxRxPacket packet = supplier.get();
		if (packet == null)
			throw new UnableToGenerateRoboxPacketException("Factory returned null for type: " + packetType);

		packet.populatePacket(inputBytes, requiredFirmwareVersion);
		return packet;
	}

	/** Convenience overload — uses {@link #USE_LATEST_FIRMWARE_VERSION}. */
	public static RoboxRxPacket createPacket(byte[] inputBytes)
			throws InvalidCommandByteException, UnknownPacketTypeException, UnableToGenerateRoboxPacketException
	{
		return createPacket(inputBytes, USE_LATEST_FIRMWARE_VERSION);
	}
}
