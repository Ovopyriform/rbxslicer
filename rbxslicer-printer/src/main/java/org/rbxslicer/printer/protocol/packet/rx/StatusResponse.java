package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;
import java.text.ParseException;

import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.domain.WhyAreWeWaitingState;
import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * RX STATUS_RESPONSE packet. Firmware-version-dependent packet length (211–222 bytes).
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.StatusResponse}.
 */
public class StatusResponse extends RoboxRxPacket
{
	private boolean dataIsValid = false;

	@JsonIgnore
	private final String charsetToUse = "US-ASCII";
	@JsonIgnore
	private final int runningPrintJobIDBytes = 16;
	@JsonIgnore
	private final int printJobLineNumberBytes = 8;
	@JsonIgnore
	private final int decimalFloatFormatBytes = 8;

	private String runningPrintJobID = null;
	private String printJobLineNumberString = null;
	private int printJobLineNumber = 0;
	private boolean xSwitchStatus = false;
	private boolean ySwitchStatus = false;
	private boolean zSwitchStatus = false;
	private PauseStatus pauseStatus = PauseStatus.NOT_PAUSED;
	private BusyStatus busyStatus = BusyStatus.NOT_BUSY;
	private boolean filament1SwitchStatus = false;
	private boolean filament2SwitchStatus = false;
	private boolean nozzleSwitchStatus = false;
	private boolean doorOpen = false;
	private boolean reelButtonPressed = false;
	private boolean EIndexStatus = false;
	private boolean DIndexStatus = false;
	private boolean topZSwitchStatus = false;
	private boolean extruderEPresent = false;
	private boolean extruderDPresent = false;
	private HeaterMode nozzle0HeaterMode = HeaterMode.OFF;
	private String nozzle0HeaterModeString = null;
	private String nozzle0TemperatureString = null;
	private int nozzle0Temperature = 0;
	private String nozzle0TargetTemperatureString = null;
	private int nozzle0TargetTemperature = 0;
	private String nozzle0FirstLayerTargetTemperatureString = null;
	private int nozzle0FirstLayerTargetTemperature = 0;
	private HeaterMode nozzle1HeaterMode = HeaterMode.OFF;
	private String nozzle1HeaterModeString = null;
	private String nozzle1TemperatureString = null;
	private int nozzle1Temperature = 0;
	private String nozzle1TargetTemperatureString = null;
	private int nozzle1TargetTemperature = 0;
	private String nozzle1FirstLayerTargetTemperatureString = null;
	private int nozzle1FirstLayerTargetTemperature = 0;
	private HeaterMode bedHeaterMode = HeaterMode.OFF;
	private String bedHeaterModeString = null;
	private String bedTemperatureString = null;
	private int bedTemperature = 0;
	private String bedTargetTemperatureString = null;
	private int bedTargetTemperature = 0;
	private String bedFirstLayerTargetTemperatureString = null;
	private int bedFirstLayerTargetTemperature = 0;
	private boolean ambientFanOn = false;
	private String ambientTemperatureString = null;
	private int ambientTemperature = 0;
	private String ambientTargetTemperatureString = null;
	private int ambientTargetTemperature = 0;
	private boolean headFanOn = false;
	private WhyAreWeWaitingState whyAreWeWaitingState = WhyAreWeWaitingState.NOT_WAITING;
	private EEPROMState headEEPROMState = EEPROMState.NOT_PRESENT;
	private EEPROMState reel0EEPROMState = EEPROMState.NOT_PRESENT;
	private EEPROMState reel1EEPROMState = EEPROMState.NOT_PRESENT;
	private boolean dualReelAdaptorPresent = false;
	private boolean sdCardPresent = false;
	private float headXPosition = 0;
	private float headYPosition = 0;
	private float headZPosition = 0;
	private float BPosition = 0;
	private int nozzleInUse = 0;
	private float EFilamentDiameter = 0;
	private float EFilamentMultiplier = 0;
	private float DFilamentDiameter = 0;
	private float DFilamentMultiplier = 0;
	private float feedRateEMultiplier = 0;
	private float feedRateDMultiplier = 0;
	private boolean headPowerOn = false;
	private int hardwareRev = 0;

	public StatusResponse()
	{
		super(RxPacketTypeEnum.STATUS_RESPONSE, false, false);
	}

	/**
	 * Normalises the 16-byte wire field into either a real job ID or {@code ""}. Firmware pads the
	 * field when no job is running; legacy read that as "not printing" via
	 * {@code PrinterUtils.printJobIDIndicatesPrinting} (NUL-leading, empty or null). Doing it here
	 * instead means every consumer can just use {@link String#isBlank()} — which does not treat
	 * {@code '\0'} as whitespace.
	 */
	private static String normalisePrintJobID(String raw)
	{
		if (raw == null)
			return "";
		int nulIndex = raw.indexOf('\0');
		String truncated = nulIndex >= 0 ? raw.substring(0, nulIndex) : raw;
		return truncated.strip();
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		boolean success = false;
		FixedDecimalFloatFormat decimalFloatFormatter = new FixedDecimalFloatFormat();

		try
		{
			int byteOffset = 1;

			this.runningPrintJobID = normalisePrintJobID(new String(byteData, byteOffset, runningPrintJobIDBytes, charsetToUse));
			byteOffset += runningPrintJobIDBytes;

			this.printJobLineNumberString = new String(byteData, byteOffset, printJobLineNumberBytes, charsetToUse);
			byteOffset += printJobLineNumberBytes;

			this.printJobLineNumber = Integer.valueOf(printJobLineNumberString, 16);

			String pauseStatusString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.pauseStatus = PauseStatus.modeFromValue(Integer.valueOf(pauseStatusString, 16));

			String busyStatusString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.busyStatus = BusyStatus.modeFromValue(Integer.valueOf(busyStatusString, 16));

			this.xSwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.ySwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.zSwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.filament1SwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.filament2SwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.nozzleSwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.doorOpen = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			// reelButtonPressed: active-low — button pressed when bit is CLEAR
			this.reelButtonPressed = (byteData[byteOffset] & 1) == 0;
			byteOffset += 1;
			this.EIndexStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.DIndexStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.topZSwitchStatus = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.extruderEPresent = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.extruderDPresent = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;

			// Left (0) nozzle
			this.nozzle0HeaterModeString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.nozzle0HeaterMode = HeaterMode.modeFromValue(Integer.valueOf(nozzle0HeaterModeString, 16));

			this.nozzle0TemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.nozzle0Temperature = Math.round(decimalFloatFormatter.parse(nozzle0TemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle temperature - " + nozzle0TemperatureString); }

			this.nozzle0TargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.nozzle0TargetTemperature = Math.round(decimalFloatFormatter.parse(nozzle0TargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle target temperature - " + nozzle0TargetTemperatureString); }

			this.nozzle0FirstLayerTargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.nozzle0FirstLayerTargetTemperature = Math.round(decimalFloatFormatter.parse(nozzle0FirstLayerTargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle first layer target temperature - " + nozzle0FirstLayerTargetTemperatureString); }

			// Right (1) nozzle
			this.nozzle1HeaterModeString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.nozzle1HeaterMode = HeaterMode.modeFromValue(Integer.valueOf(nozzle1HeaterModeString, 16));

			this.nozzle1TemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.nozzle1Temperature = Math.round(decimalFloatFormatter.parse(nozzle1TemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle temperature - " + nozzle1TemperatureString); }

			this.nozzle1TargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.nozzle1TargetTemperature = Math.round(decimalFloatFormatter.parse(nozzle1TargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle target temperature - " + nozzle1TargetTemperatureString); }

			this.nozzle1FirstLayerTargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.nozzle1FirstLayerTargetTemperature = Math.round(decimalFloatFormatter.parse(nozzle1FirstLayerTargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle first layer target temperature - " + nozzle1FirstLayerTargetTemperatureString); }

			// Bed
			this.bedHeaterModeString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.bedHeaterMode = HeaterMode.modeFromValue(Integer.valueOf(bedHeaterModeString, 16));

			this.bedTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.bedTemperature = Math.round(decimalFloatFormatter.parse(bedTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse bed temperature - " + bedTemperatureString); }

			this.bedTargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.bedTargetTemperature = Math.round(decimalFloatFormatter.parse(bedTargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse bed target temperature - " + bedTargetTemperatureString); }

			this.bedFirstLayerTargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.bedFirstLayerTargetTemperature = Math.round(decimalFloatFormatter.parse(bedFirstLayerTargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse bed first layer target temperature - " + bedFirstLayerTargetTemperatureString); }

			this.ambientFanOn = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;

			this.ambientTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.ambientTemperature = Math.round(decimalFloatFormatter.parse(ambientTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse ambient temperature - " + ambientTemperatureString); }

			this.ambientTargetTemperatureString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.ambientTargetTemperature = Math.round(decimalFloatFormatter.parse(ambientTargetTemperatureString).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse ambient target temperature - " + ambientTargetTemperatureString); }

			this.headFanOn = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;

			String whyAreWeWaitingStateString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.whyAreWeWaitingState = WhyAreWeWaitingState.modeFromValue(Integer.valueOf(whyAreWeWaitingStateString, 16));

			String headEEPROMStateString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.headEEPROMState = EEPROMState.modeFromValue(Integer.valueOf(headEEPROMStateString, 16));

			String reel0EEPROMStateString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.reel0EEPROMState = EEPROMState.modeFromValue(Integer.valueOf(reel0EEPROMStateString, 16));

			String reel1EEPROMStateString = new String(byteData, byteOffset, 1, charsetToUse);
			byteOffset += 1;
			this.reel1EEPROMState = EEPROMState.modeFromValue(Integer.valueOf(reel1EEPROMStateString, 16));

			this.dualReelAdaptorPresent = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;
			this.sdCardPresent = (byteData[byteOffset] & 1) > 0;
			byteOffset += 1;

			String headXPositionString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.headXPosition = decimalFloatFormatter.parse(headXPositionString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse head X position - " + headXPositionString); }

			String headYPositionString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.headYPosition = decimalFloatFormatter.parse(headYPositionString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse head Y position - " + headYPositionString); }

			String headZPositionString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.headZPosition = decimalFloatFormatter.parse(headZPositionString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse head Z position - " + headZPositionString); }

			String BPositionString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.BPosition = decimalFloatFormatter.parse(BPositionString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse B position - " + BPositionString); }

			if (requiredFirmwareVersion >= 701)
			{
				String nozzleInUseString = new String(byteData, byteOffset, 1, charsetToUse);
				try { this.nozzleInUse = Math.round(decimalFloatFormatter.parse(nozzleInUseString).floatValue()); }
				catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle in use - " + nozzleInUseString); }
				byteOffset += 1;
			}

			// E filament
			String filamentDiameterString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.EFilamentDiameter = decimalFloatFormatter.parse(filamentDiameterString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse filament diameter - " + filamentDiameterString); }

			String filamentMultiplierString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.EFilamentMultiplier = decimalFloatFormatter.parse(filamentMultiplierString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse filament multiplier - " + filamentMultiplierString); }

			// D filament
			String DfilamentDiameterString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.DFilamentDiameter = decimalFloatFormatter.parse(DfilamentDiameterString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse filament diameter - " + DfilamentDiameterString); }

			String DfilamentMultiplierString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.DFilamentMultiplier = decimalFloatFormatter.parse(DfilamentMultiplierString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse filament multiplier - " + DfilamentMultiplierString); }

			String feedRateDMultiplierString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { this.feedRateDMultiplier = decimalFloatFormatter.parse(feedRateDMultiplierString).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse D feed rate multiplier - " + feedRateDMultiplierString); }

			if (requiredFirmwareVersion >= 740)
			{
				String feedRateEMultiplierString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
				byteOffset += decimalFloatFormatBytes;
				try { this.feedRateEMultiplier = decimalFloatFormatter.parse(feedRateEMultiplierString).floatValue(); }
				catch (ParseException ex) { LOGGER.error("Couldn't parse E feed rate multiplier - " + feedRateEMultiplierString); }
			}

			if (requiredFirmwareVersion >= 724)
			{
				this.headPowerOn = (byteData[byteOffset] & 1) > 0;
				byteOffset += 1;
			}

			if (requiredFirmwareVersion >= 768)
			{
				String hardwareRevString = new String(byteData, byteOffset, 1, charsetToUse);
				byteOffset += 1;
				try { this.hardwareRev = Math.round(decimalFloatFormatter.parse(hardwareRevString).floatValue()); }
				catch (ParseException ex) { LOGGER.error("Couldn't parse hardware revision - " + hardwareRevString); }
			}

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to convert byte array to Status Response");
		}

		this.dataIsValid = success;
		return success;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		if (requiredFirmwareVersion >= 768 || requiredFirmwareVersion == RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION)
			return 222;
		if (requiredFirmwareVersion >= 740)
			return 221;
		else if (requiredFirmwareVersion >= 724)
			return 213;
		else if (requiredFirmwareVersion >= 701)
			return 212;
		else
			return 211;
	}

	@Override
	public String toString()
	{
		StringBuilder sb = new StringBuilder();
		sb.append(">>>>>>>>>>\n");
		sb.append("Packet type: ").append(getPacketType().name()).append("\n");
		sb.append("Print job ID: '").append(runningPrintJobID).append("'\n");
		sb.append("Print line number: ").append(printJobLineNumber).append("\n");
		sb.append("Pause status: ").append(pauseStatus).append("\n");
		sb.append("Busy status: ").append(busyStatus).append("\n");
		sb.append("X/Y/Z switch: ").append(xSwitchStatus).append("/").append(ySwitchStatus).append("/").append(zSwitchStatus).append("\n");
		sb.append("Top Z switch: ").append(topZSwitchStatus).append("\n");
		sb.append("Filament 1/2 switch: ").append(filament1SwitchStatus).append("/").append(filament2SwitchStatus).append("\n");
		sb.append("Nozzle switch: ").append(nozzleSwitchStatus).append("\n");
		sb.append("Door open: ").append(doorOpen).append("\n");
		sb.append("Reel button pressed: ").append(reelButtonPressed).append("\n");
		sb.append("E/D index status: ").append(EIndexStatus).append("/").append(DIndexStatus).append("\n");
		sb.append("Extruder E/D present: ").append(extruderEPresent).append("/").append(extruderDPresent).append("\n");
		sb.append("Nozzle 0 heater mode: ").append(nozzle0HeaterMode).append("\n");
		sb.append("Nozzle 0 temperature: ").append(nozzle0Temperature)
				.append(" (target ").append(nozzle0TargetTemperature)
				.append(", first layer ").append(nozzle0FirstLayerTargetTemperature).append(")\n");
		sb.append("Nozzle 1 heater mode: ").append(nozzle1HeaterMode).append("\n");
		sb.append("Nozzle 1 temperature: ").append(nozzle1Temperature)
				.append(" (target ").append(nozzle1TargetTemperature)
				.append(", first layer ").append(nozzle1FirstLayerTargetTemperature).append(")\n");
		sb.append("Nozzle in use: ").append(nozzleInUse).append("\n");
		sb.append("Bed heater mode: ").append(bedHeaterMode).append("\n");
		sb.append("Bed temperature: ").append(bedTemperature)
				.append(" (target ").append(bedTargetTemperature)
				.append(", first layer ").append(bedFirstLayerTargetTemperature).append(")\n");
		sb.append("Ambient fan on: ").append(ambientFanOn).append("\n");
		sb.append("Ambient temperature: ").append(ambientTemperature)
				.append(" (target ").append(ambientTargetTemperature).append(")\n");
		sb.append("Head fan on: ").append(headFanOn).append("\n");
		sb.append("Head power on: ").append(headPowerOn).append("\n");
		sb.append("Why are we waiting: ").append(whyAreWeWaitingState).append("\n");
		sb.append("Head EEPROM state: ").append(headEEPROMState).append("\n");
		sb.append("Reel 0/1 EEPROM state: ").append(reel0EEPROMState).append("/").append(reel1EEPROMState).append("\n");
		sb.append("Dual reel adaptor present: ").append(dualReelAdaptorPresent).append("\n");
		sb.append("SD card present: ").append(sdCardPresent).append("\n");
		sb.append("Head position (X,Y,Z,B): ").append(headXPosition).append(", ").append(headYPosition)
				.append(", ").append(headZPosition).append(", ").append(BPosition).append("\n");
		sb.append("E filament diameter/multiplier: ").append(EFilamentDiameter).append("/").append(EFilamentMultiplier).append("\n");
		sb.append("D filament diameter/multiplier: ").append(DFilamentDiameter).append("/").append(DFilamentMultiplier).append("\n");
		sb.append("Feed rate E/D multiplier: ").append(feedRateEMultiplier).append("/").append(feedRateDMultiplier).append("\n");
		sb.append("Hardware revision: ").append(hardwareRev).append("\n");
		sb.append(">>>>>>>>>>\n");
		return sb.toString();
	}

	// ── getters ──────────────────────────────────────────────────────────────

	public boolean isDataIsValid() { return dataIsValid; }
	public String getRunningPrintJobID() { return runningPrintJobID; }
	public String getPrintJobLineNumberString() { return printJobLineNumberString; }
	public int getPrintJobLineNumber() { return printJobLineNumber; }
	public boolean isxSwitchStatus() { return xSwitchStatus; }
	public boolean isySwitchStatus() { return ySwitchStatus; }
	public boolean iszSwitchStatus() { return zSwitchStatus; }
	public PauseStatus getPauseStatus() { return pauseStatus; }
	public BusyStatus getBusyStatus() { return busyStatus; }
	public boolean isFilament1SwitchStatus() { return filament1SwitchStatus; }
	public boolean isFilament2SwitchStatus() { return filament2SwitchStatus; }
	public boolean isNozzleSwitchStatus() { return nozzleSwitchStatus; }
	public boolean isDoorOpen() { return doorOpen; }
	public boolean isReelButtonPressed() { return reelButtonPressed; }
	public boolean isEIndexStatus() { return EIndexStatus; }
	public boolean isDIndexStatus() { return DIndexStatus; }
	public boolean isTopZSwitchStatus() { return topZSwitchStatus; }
	public boolean isExtruderEPresent() { return extruderEPresent; }
	public boolean isExtruderDPresent() { return extruderDPresent; }
	public HeaterMode getNozzle0HeaterMode() { return nozzle0HeaterMode; }
	public String getNozzle0HeaterModeString() { return nozzle0HeaterModeString; }
	public int getNozzle0Temperature() { return nozzle0Temperature; }
	public int getNozzle0TargetTemperature() { return nozzle0TargetTemperature; }
	public int getNozzle0FirstLayerTargetTemperature() { return nozzle0FirstLayerTargetTemperature; }
	public HeaterMode getNozzle1HeaterMode() { return nozzle1HeaterMode; }
	public int getNozzle1Temperature() { return nozzle1Temperature; }
	public int getNozzle1TargetTemperature() { return nozzle1TargetTemperature; }
	public int getNozzle1FirstLayerTargetTemperature() { return nozzle1FirstLayerTargetTemperature; }
	public HeaterMode getBedHeaterMode() { return bedHeaterMode; }
	public int getBedTemperature() { return bedTemperature; }
	public int getBedTargetTemperature() { return bedTargetTemperature; }
	public int getBedFirstLayerTargetTemperature() { return bedFirstLayerTargetTemperature; }
	public boolean isAmbientFanOn() { return ambientFanOn; }
	public int getAmbientTemperature() { return ambientTemperature; }
	public int getAmbientTargetTemperature() { return ambientTargetTemperature; }
	public boolean isHeadFanOn() { return headFanOn; }
	public WhyAreWeWaitingState getWhyAreWeWaitingState() { return whyAreWeWaitingState; }
	public EEPROMState getHeadEEPROMState() { return headEEPROMState; }
	public EEPROMState getReelEEPROMState(int reelNumber)
	{
		return switch (reelNumber)
		{
			case 0 -> reel0EEPROMState;
			case 1 -> reel1EEPROMState;
			default -> EEPROMState.NOT_PRESENT;
		};
	}
	public boolean isDualReelAdaptorPresent() { return dualReelAdaptorPresent; }
	public boolean issdCardPresent() { return sdCardPresent; }
	public float getHeadXPosition() { return headXPosition; }
	public float getHeadYPosition() { return headYPosition; }
	public float getHeadZPosition() { return headZPosition; }
	public float getBPosition() { return BPosition; }
	public int getNozzleInUse() { return nozzleInUse; }
	public float getEFilamentDiameter() { return EFilamentDiameter; }
	public float getEFilamentMultiplier() { return EFilamentMultiplier; }
	public float getDFilamentDiameter() { return DFilamentDiameter; }
	public float getDFilamentMultiplier() { return DFilamentMultiplier; }
	public float getFeedRateEMultiplier() { return feedRateEMultiplier; }
	public float getFeedRateDMultiplier() { return feedRateDMultiplier; }
	public boolean isHeadPowerOn() { return headPowerOn; }
	public int getHardwareRev() { return hardwareRev; }

	// ── setters ──────────────────────────────────────────────────────────────

	public void setRunningPrintJobID(String v) { this.runningPrintJobID = normalisePrintJobID(v); }
	public void setPrintJobLineNumberString(String v) { this.printJobLineNumberString = v; }
	public void setPrintJobLineNumber(int v) { this.printJobLineNumber = v; }
	public void setxSwitchStatus(boolean v) { this.xSwitchStatus = v; }
	public void setySwitchStatus(boolean v) { this.ySwitchStatus = v; }
	public void setzSwitchStatus(boolean v) { this.zSwitchStatus = v; }
	public void setPauseStatus(PauseStatus v) { this.pauseStatus = v; }
	public void setBusyStatus(BusyStatus v) { this.busyStatus = v; }
	public void setFilament1SwitchStatus(boolean v) { this.filament1SwitchStatus = v; }
	public void setFilament2SwitchStatus(boolean v) { this.filament2SwitchStatus = v; }
	public void setNozzleSwitchStatus(boolean v) { this.nozzleSwitchStatus = v; }
	public void setEIndexStatus(boolean v) { this.EIndexStatus = v; }
	public void setDIndexStatus(boolean v) { this.DIndexStatus = v; }
	public void setTopZSwitchStatus(boolean v) { this.topZSwitchStatus = v; }
	public void setExtruderEPresent(boolean v) { this.extruderEPresent = v; }
	public void setExtruderDPresent(boolean v) { this.extruderDPresent = v; }
	public void setNozzle0HeaterMode(HeaterMode v) { this.nozzle0HeaterMode = v; }
	public void setNozzle0HeaterModeString(String v) { this.nozzle0HeaterModeString = v; }
	public void setNozzle0TemperatureString(String v) { this.nozzle0TemperatureString = v; }
	public void setNozzle0Temperature(int v) { this.nozzle0Temperature = v; }
	public void setNozzle0TargetTemperatureString(String v) { this.nozzle0TargetTemperatureString = v; }
	public void setNozzle0TargetTemperature(int v) { this.nozzle0TargetTemperature = v; }
	public void setNozzle0FirstLayerTargetTemperatureString(String v) { this.nozzle0FirstLayerTargetTemperatureString = v; }
	public void setNozzle0FirstLayerTargetTemperature(int v) { this.nozzle0FirstLayerTargetTemperature = v; }
	public void setNozzle1HeaterMode(HeaterMode v) { this.nozzle1HeaterMode = v; }
	public void setNozzle1Temperature(int v) { this.nozzle1Temperature = v; }
	public void setNozzle1TargetTemperature(int v) { this.nozzle1TargetTemperature = v; }
	public void setNozzle1FirstLayerTargetTemperature(int v) { this.nozzle1FirstLayerTargetTemperature = v; }
	public void setBedHeaterMode(HeaterMode v) { this.bedHeaterMode = v; }
	public void setBedHeaterModeString(String v) { this.bedHeaterModeString = v; }
	public void setBedTemperatureString(String v) { this.bedTemperatureString = v; }
	public void setBedTemperature(int v) { this.bedTemperature = v; }
	public void setBedTargetTemperatureString(String v) { this.bedTargetTemperatureString = v; }
	public void setBedTargetTemperature(int v) { this.bedTargetTemperature = v; }
	public void setBedFirstLayerTargetTemperatureString(String v) { this.bedFirstLayerTargetTemperatureString = v; }
	public void setBedFirstLayerTargetTemperature(int v) { this.bedFirstLayerTargetTemperature = v; }
	public void setAmbientFanOn(boolean v) { this.ambientFanOn = v; }
	public void setAmbientTemperature(int v) { this.ambientTemperature = v; }
	public void setAmbientTemperatureString(String v) { this.ambientTemperatureString = v; }
	public void setAmbientTargetTemperatureString(String v) { this.ambientTargetTemperatureString = v; }
	public void setAmbientTargetTemperature(int v) { this.ambientTargetTemperature = v; }
	public void setHeadFanOn(boolean v) { this.headFanOn = v; }
	public void setHeadEEPROMState(EEPROMState v) { this.headEEPROMState = v; }
	public void setReel0EEPROMState(EEPROMState v) { this.reel0EEPROMState = v; }
	public void setReel1EEPROMState(EEPROMState v) { this.reel1EEPROMState = v; }
	public void setDualReelAdaptorPresent(boolean v) { this.dualReelAdaptorPresent = v; }
	public void setsdCardPresent(boolean v) { this.sdCardPresent = v; }
	public void setHeadXPosition(float v) { this.headXPosition = v; }
	public void setHeadYPosition(float v) { this.headYPosition = v; }
	public void setHeadZPosition(float v) { this.headZPosition = v; }
	public void setBPosition(float v) { this.BPosition = v; }
	public void setNozzleInUse(int v) { this.nozzleInUse = v; }
	public void setEFilamentDiameter(float v) { this.EFilamentDiameter = v; }
	public void setDFilamentDiameter(float v) { this.DFilamentDiameter = v; }
	public void setEFilamentMultiplier(float v) { this.EFilamentMultiplier = v; }
	public void setDFilamentMultiplier(float v) { this.DFilamentMultiplier = v; }
	public void setFeedRateEMultiplier(float v) { this.feedRateEMultiplier = v; }
	public void setFeedRateDMultiplier(float v) { this.feedRateDMultiplier = v; }
	public void setWhyAreWeWaitingState(WhyAreWeWaitingState v) { this.whyAreWeWaitingState = v; }
	public void setHeadPowerOn(boolean v) { this.headPowerOn = v; }
	public void setHardwareRev(int v) { this.hardwareRev = v; }

	@Override
	public int hashCode()
	{
		return new HashCodeBuilder(13, 33)
				.append(runningPrintJobID).append(printJobLineNumberString).append(printJobLineNumber)
				.append(xSwitchStatus).append(ySwitchStatus).append(zSwitchStatus)
				.append(pauseStatus).append(busyStatus)
				.append(filament1SwitchStatus).append(filament2SwitchStatus).append(nozzleSwitchStatus)
				.append(doorOpen).append(reelButtonPressed).append(EIndexStatus).append(DIndexStatus)
				.append(topZSwitchStatus).append(extruderEPresent).append(extruderDPresent)
				.append(nozzle0HeaterMode).append(nozzle0HeaterModeString)
				.append(nozzle0TemperatureString).append(nozzle0Temperature)
				.append(nozzle0TargetTemperatureString).append(nozzle0TargetTemperature)
				.append(nozzle0FirstLayerTargetTemperatureString).append(nozzle0FirstLayerTargetTemperature)
				.append(nozzle1HeaterMode).append(nozzle1HeaterModeString)
				.append(nozzle1TemperatureString).append(nozzle1Temperature)
				.append(nozzle1TargetTemperatureString).append(nozzle1TargetTemperature)
				.append(nozzle1FirstLayerTargetTemperatureString).append(nozzle1FirstLayerTargetTemperature)
				.append(bedHeaterMode).append(bedHeaterModeString)
				.append(bedTemperatureString).append(bedTemperature)
				.append(bedTargetTemperatureString).append(bedTargetTemperature)
				.append(bedFirstLayerTargetTemperatureString).append(bedFirstLayerTargetTemperature)
				.append(ambientFanOn).append(ambientTemperature)
				.append(ambientTemperatureString).append(ambientTargetTemperatureString).append(ambientTargetTemperature)
				.append(headFanOn).append(headEEPROMState).append(reel0EEPROMState).append(reel1EEPROMState)
				.append(dualReelAdaptorPresent).append(sdCardPresent)
				.append(headXPosition).append(headYPosition).append(headZPosition).append(BPosition)
				.append(nozzleInUse)
				.append(EFilamentDiameter).append(EFilamentMultiplier)
				.append(DFilamentDiameter).append(DFilamentMultiplier)
				.append(feedRateEMultiplier).append(feedRateDMultiplier)
				.append(whyAreWeWaitingState).append(headPowerOn).append(hardwareRev)
				.toHashCode();
	}

	@Override
	public boolean equals(Object obj)
	{
		if (!(obj instanceof StatusResponse)) return false;
		if (obj == this) return true;
		StatusResponse rhs = (StatusResponse) obj;
		return new EqualsBuilder()
				.append(runningPrintJobID, rhs.runningPrintJobID)
				.append(printJobLineNumberString, rhs.printJobLineNumberString)
				.append(printJobLineNumber, rhs.printJobLineNumber)
				.append(xSwitchStatus, rhs.xSwitchStatus).append(ySwitchStatus, rhs.ySwitchStatus).append(zSwitchStatus, rhs.zSwitchStatus)
				.append(pauseStatus, rhs.pauseStatus).append(busyStatus, rhs.busyStatus)
				.append(filament1SwitchStatus, rhs.filament1SwitchStatus).append(filament2SwitchStatus, rhs.filament2SwitchStatus)
				.append(nozzleSwitchStatus, rhs.nozzleSwitchStatus).append(doorOpen, rhs.doorOpen)
				.append(reelButtonPressed, rhs.reelButtonPressed)
				.append(EIndexStatus, rhs.EIndexStatus).append(DIndexStatus, rhs.DIndexStatus)
				.append(topZSwitchStatus, rhs.topZSwitchStatus)
				.append(extruderEPresent, rhs.extruderEPresent).append(extruderDPresent, rhs.extruderDPresent)
				.append(nozzle0HeaterMode, rhs.nozzle0HeaterMode).append(nozzle0HeaterModeString, rhs.nozzle0HeaterModeString)
				.append(nozzle0TemperatureString, rhs.nozzle0TemperatureString).append(nozzle0Temperature, rhs.nozzle0Temperature)
				.append(nozzle0TargetTemperatureString, rhs.nozzle0TargetTemperatureString).append(nozzle0TargetTemperature, rhs.nozzle0TargetTemperature)
				.append(nozzle0FirstLayerTargetTemperatureString, rhs.nozzle0FirstLayerTargetTemperatureString).append(nozzle0FirstLayerTargetTemperature, rhs.nozzle0FirstLayerTargetTemperature)
				.append(nozzle1HeaterMode, rhs.nozzle1HeaterMode).append(nozzle1HeaterModeString, rhs.nozzle1HeaterModeString)
				.append(nozzle1TemperatureString, rhs.nozzle1TemperatureString).append(nozzle1Temperature, rhs.nozzle1Temperature)
				.append(nozzle1TargetTemperatureString, rhs.nozzle1TargetTemperatureString).append(nozzle1TargetTemperature, rhs.nozzle1TargetTemperature)
				.append(nozzle1FirstLayerTargetTemperatureString, rhs.nozzle1FirstLayerTargetTemperatureString).append(nozzle1FirstLayerTargetTemperature, rhs.nozzle1FirstLayerTargetTemperature)
				.append(bedHeaterMode, rhs.bedHeaterMode).append(bedHeaterModeString, rhs.bedHeaterModeString)
				.append(bedTemperatureString, rhs.bedTemperatureString).append(bedTemperature, rhs.bedTemperature)
				.append(bedTargetTemperatureString, rhs.bedTargetTemperatureString).append(bedTargetTemperature, rhs.bedTargetTemperature)
				.append(bedFirstLayerTargetTemperatureString, rhs.bedFirstLayerTargetTemperatureString).append(bedFirstLayerTargetTemperature, rhs.bedFirstLayerTargetTemperature)
				.append(ambientFanOn, rhs.ambientFanOn).append(ambientTemperature, rhs.ambientTemperature)
				.append(ambientTemperatureString, rhs.ambientTemperatureString)
				.append(ambientTargetTemperatureString, rhs.ambientTargetTemperatureString).append(ambientTargetTemperature, rhs.ambientTargetTemperature)
				.append(headFanOn, rhs.headFanOn)
				.append(headEEPROMState, rhs.headEEPROMState).append(reel0EEPROMState, rhs.reel0EEPROMState).append(reel1EEPROMState, rhs.reel1EEPROMState)
				.append(dualReelAdaptorPresent, rhs.dualReelAdaptorPresent).append(sdCardPresent, rhs.sdCardPresent)
				.append(headXPosition, rhs.headXPosition).append(headYPosition, rhs.headYPosition)
				.append(headZPosition, rhs.headZPosition).append(BPosition, rhs.BPosition)
				.append(nozzleInUse, rhs.nozzleInUse)
				.append(EFilamentDiameter, rhs.EFilamentDiameter).append(EFilamentMultiplier, rhs.EFilamentMultiplier)
				.append(DFilamentDiameter, rhs.DFilamentDiameter).append(DFilamentMultiplier, rhs.DFilamentMultiplier)
				.append(feedRateEMultiplier, rhs.feedRateEMultiplier).append(feedRateDMultiplier, rhs.feedRateDMultiplier)
				.append(whyAreWeWaitingState, rhs.whyAreWeWaitingState)
				.append(headPowerOn, rhs.headPowerOn).append(hardwareRev, rhs.hardwareRev)
				.isEquals();
	}
}
