package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Factory for Robox TX packet instances.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.RoboxTxPacketFactory}.
 *
 * <p>All TX packet types are now wired. Previously deferred WRITE_PRINTER_ID, WRITE_REEL_0_EEPROM,
 * and WRITE_REEL_1_EEPROM are now supported. SHOW_SD_CARD_STATE, WRITE_HOURS_COUNTER,
 * SET_HEAD_POWER, MEMORY_RW, READ_BENS_INFO, RESET, and FORMAT_SD_CARD were added to bring this
 * factory to parity with the full firmware command set in {@code Robox-Firmware/src/command.h}.
 */
public final class RoboxTxPacketFactory
{
	private RoboxTxPacketFactory() {}

	/**
	 * @param packetType the desired command type
	 * @return a new uninitialised packet instance, or {@code null} if not yet supported
	 */
	public static RoboxTxPacket createPacket(TxPacketTypeEnum packetType)
	{
		return switch (packetType)
		{
			case STATUS_REQUEST -> new StatusRequest();
			case EXECUTE_GCODE -> new SendGCodeRequest();
			case START_OF_DATA_FILE -> new SendDataFileStart();
			case SEND_PRINT_FILE_START -> new SendPrintFileStart();
			case DATA_FILE_CHUNK -> new SendDataFileChunk();
			case END_OF_DATA_FILE -> new SendDataFileEnd();
			case INITIATE_PRINT -> new InitiatePrint();
			case ABORT_PRINT -> new AbortPrint();
			case PAUSE_RESUME_PRINT -> new PausePrint();
			case REPORT_ERRORS -> new ReportErrors();
			case RESET_ERRORS -> new SendResetErrors();
			case QUERY_FIRMWARE_VERSION -> new QueryFirmwareVersion();
			case UPDATE_FIRMWARE -> new UpdateFirmware();
			case READ_PRINTER_ID -> new ReadPrinterID();
			case WRITE_HEAD_EEPROM -> new WriteHeadEEPROM();
			case READ_REEL_0_EEPROM -> new ReadReel0EEPROM();
			case READ_REEL_1_EEPROM -> new ReadReel1EEPROM();
			case READ_HEAD_EEPROM -> new ReadHeadEEPROM();
			case FORMAT_REEL_0_EEPROM -> new FormatReel0EEPROM();
			case FORMAT_REEL_1_EEPROM -> new FormatReel1EEPROM();
			case FORMAT_HEAD_EEPROM -> new FormatHeadEEPROM();
			case SET_AMBIENT_LED_COLOUR -> new SetAmbientLEDColour();
			case SET_REEL_LED_COLOUR -> new SetReelLEDColour();
			case SET_TEMPERATURES -> new SetTemperatures();
			case SET_E_FEED_RATE_MULTIPLIER -> new SetEFeedRateMultiplier();
			case SET_D_FEED_RATE_MULTIPLIER -> new SetDFeedRateMultiplier();
			case SET_E_FILAMENT_INFO -> new SetEFilamentInfo();
			case SET_D_FILAMENT_INFO -> new SetDFilamentInfo();
			case LIST_FILES -> new ListFiles();
			case READ_SEND_FILE_REPORT -> new ReadSendFileReport();
			case READ_HOURS_COUNTER -> new ReadHoursCounter();
			case READ_DEBUG_DATA -> new ReadDebugData();
			case WRITE_PRINTER_ID -> new WritePrinterID();
			case WRITE_REEL_0_EEPROM -> new WriteReel0EEPROM();
			case WRITE_REEL_1_EEPROM -> new WriteReel1EEPROM();
			case SHOW_SD_CARD_STATE -> new ShowSDCardState();
			case WRITE_HOURS_COUNTER -> new WriteHoursCounter();
			case SET_HEAD_POWER -> new SetHeadPower();
			case MEMORY_RW -> new MemoryReadWrite();
			case READ_BENS_INFO -> new ReadBensInfo();
			case RESET -> new ResetPrinter();
			case FORMAT_SD_CARD -> new FormatSDCard();
			default -> null;
		};
	}
}
