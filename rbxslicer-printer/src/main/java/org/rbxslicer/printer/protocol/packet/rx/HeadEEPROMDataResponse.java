package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;
import java.text.ParseException;

import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.rbxslicer.printer.protocol.domain.HeadEEPROMData;
import org.rbxslicer.printer.protocol.packet.tx.WriteHeadEEPROM;
import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * RX HEAD_EEPROM_DATA response. 193 bytes.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.HeadEEPROMDataResponse}.
 */
public class HeadEEPROMDataResponse extends RoboxRxPacket
{
	@JsonIgnore
	private final String charsetToUse = "US-ASCII";
	@JsonIgnore
	private final int decimalFloatFormatBytes = 8;
	@JsonIgnore
	private final int headTypeCodeBytes = 16;
	@JsonIgnore
	private final int uniqueIDBytes = 24;

	private HeadEEPROMData headEEPROMData = new HeadEEPROMData();

	public HeadEEPROMDataResponse()
	{
		super(RxPacketTypeEnum.HEAD_EEPROM_DATA, false, false);
	}

	public HeadEEPROMData getHeadEEPROMData() { return headEEPROMData; }
	public void setHeadEEPROMData(HeadEEPROMData headEEPROMData) { this.headEEPROMData = headEEPROMData; }

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		boolean success = false;
		FixedDecimalFloatFormat decimalFloatFormatter = new FixedDecimalFloatFormat();

		try
		{
			int byteOffset = 1;

			headEEPROMData.setHeadTypeCode((new String(byteData, byteOffset, headTypeCodeBytes, charsetToUse)).trim());
			byteOffset += headTypeCodeBytes;

			headEEPROMData.setUniqueID((new String(byteData, byteOffset, uniqueIDBytes, charsetToUse)).trim());
			byteOffset += uniqueIDBytes;

			String maxTempString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setMaximumTemperature(decimalFloatFormatter.parse(maxTempString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse maximum temperature - " + maxTempString); }

			String thermistorBetaString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setThermistorBeta(decimalFloatFormatter.parse(thermistorBetaString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse thermistor beta - " + thermistorBetaString); }

			String thermistorTCalString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setThermistorTCal(decimalFloatFormatter.parse(thermistorTCalString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse thermistor tcal - " + thermistorTCalString); }

			String nozzle1XOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle1XOffset(decimalFloatFormatter.parse(nozzle1XOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse right nozzle X offset - " + nozzle1XOffsetString); }

			String nozzle1YOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle1YOffset(decimalFloatFormatter.parse(nozzle1YOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse right nozzle Y offset - " + nozzle1YOffsetString); }

			String nozzle1ZOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle1ZOffset(decimalFloatFormatter.parse(nozzle1ZOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse right nozzle Z offset - " + nozzle1ZOffsetString); }

			String nozzle1BOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle1BOffset(decimalFloatFormatter.parse(nozzle1BOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse right nozzle B offset - " + nozzle1BOffsetString); }

			// Skip filament-ID section (16 bytes)
			byteOffset += 16;

			String nozzle2XOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle2XOffset(decimalFloatFormatter.parse(nozzle2XOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse left nozzle X offset - " + nozzle2XOffsetString); }

			String nozzle2YOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle2YOffset(decimalFloatFormatter.parse(nozzle2YOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse left nozzle Y offset - " + nozzle2YOffsetString); }

			String nozzle2ZOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle2ZOffset(decimalFloatFormatter.parse(nozzle2ZOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse left nozzle Z offset - " + nozzle2ZOffsetString); }

			String nozzle2BOffsetString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setNozzle2BOffset(decimalFloatFormatter.parse(nozzle2BOffsetString.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse left nozzle B offset - " + nozzle2BOffsetString); }

			// Skip spare section (24 bytes)
			byteOffset += 24;

			String lastFilamentTemperatureString1 = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setLastFilamentTemperature1(decimalFloatFormatter.parse(lastFilamentTemperatureString1.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse last filament temperature 1 - " + lastFilamentTemperatureString1); }

			String lastFilamentTemperatureString0 = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setLastFilamentTemperature0(decimalFloatFormatter.parse(lastFilamentTemperatureString0.trim()).floatValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse last filament temperature 0 - " + lastFilamentTemperatureString0); }

			String hoursUsedString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { headEEPROMData.setHeadHours(decimalFloatFormatter.parse(hoursUsedString.trim()).intValue()); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse hours used - " + hoursUsedString); }

			if (headEEPROMData.getUniqueID().length() == 24)
			{
				String id = headEEPROMData.getUniqueID();
				headEEPROMData.setWeekNumber(id.substring(8, 10));
				headEEPROMData.setYearNumber(id.substring(10, 12));
				headEEPROMData.setPONumber(id.substring(12, 19));
				headEEPROMData.setSerialNumber(id.substring(19, 23));
				headEEPROMData.setChecksum(id.substring(23, 24));
			}

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to convert byte array to Head EEPROM Response");
		}

		return success;
	}

	/** Populate from a write command — for test purposes. */
	@JsonIgnore
	public void updateFromWrite(WriteHeadEEPROM headWriteCommand)
	{
		headEEPROMData.setHeadTypeCode(headWriteCommand.getHeadTypeCode());
		headEEPROMData.setUniqueID(headWriteCommand.getHeadUniqueID());
		headEEPROMData.setMaximumTemperature(headWriteCommand.getMaximumTemperature());
		headEEPROMData.setThermistorBeta(headWriteCommand.getThermistorBeta());
		headEEPROMData.setThermistorTCal(headWriteCommand.getThermistorTCal());
		headEEPROMData.setLastFilamentTemperature0(headWriteCommand.getLastFilamentTemperature0());
		headEEPROMData.setLastFilamentTemperature1(headWriteCommand.getLastFilamentTemperature1());
		headEEPROMData.setNozzle1XOffset(headWriteCommand.getNozzle1XOffset());
		headEEPROMData.setNozzle1YOffset(headWriteCommand.getNozzle1YOffset());
		headEEPROMData.setNozzle1ZOffset(headWriteCommand.getNozzle1ZOffset());
		headEEPROMData.setNozzle1BOffset(headWriteCommand.getNozzle1BOffset());
		headEEPROMData.setFilament0ID(headWriteCommand.getFilament0ID());
		headEEPROMData.setFilament1ID(headWriteCommand.getFilament1ID());
		headEEPROMData.setNozzle2XOffset(headWriteCommand.getNozzle2XOffset());
		headEEPROMData.setNozzle2YOffset(headWriteCommand.getNozzle2YOffset());
		headEEPROMData.setNozzle2ZOffset(headWriteCommand.getNozzle2ZOffset());
		headEEPROMData.setNozzle2BOffset(headWriteCommand.getNozzle2BOffset());
	}

	@Override
	public String toString()
	{
		return ">>>>>>>>>>\nPacket type:" + getPacketType().name() + "\n" + headEEPROMData.toString() + "\n>>>>>>>>>>\n";
	}

	@Override
	public int packetLength(float requiredFirmwareVersion) { return 193; }

	// ── passthrough getters/setters to headEEPROMData ─────────────────────────

	@JsonIgnore public float getMaximumTemperature() { return headEEPROMData.getMaximumTemperature(); }
	@JsonIgnore public void setMaximumTemperature(float v) { headEEPROMData.setMaximumTemperature(v); }
	@JsonIgnore public float getNozzle1XOffset() { return headEEPROMData.getNozzle1XOffset(); }
	@JsonIgnore public void setNozzle1XOffset(float v) { headEEPROMData.setNozzle1XOffset(v); }
	@JsonIgnore public float getNozzle1YOffset() { return headEEPROMData.getNozzle1YOffset(); }
	@JsonIgnore public void setNozzle1YOffset(float v) { headEEPROMData.setNozzle1YOffset(v); }
	@JsonIgnore public float getNozzle1ZOffset() { return headEEPROMData.getNozzle1ZOffset(); }
	@JsonIgnore public void setNozzle1ZOffset(float v) { headEEPROMData.setNozzle1ZOffset(v); }
	@JsonIgnore public float getNozzle1BOffset() { return headEEPROMData.getNozzle1BOffset(); }
	@JsonIgnore public void setNozzle1BOffset(float v) { headEEPROMData.setNozzle1BOffset(v); }
	@JsonIgnore public float getNozzle2XOffset() { return headEEPROMData.getNozzle2XOffset(); }
	@JsonIgnore public void setNozzle2XOffset(float v) { headEEPROMData.setNozzle2XOffset(v); }
	@JsonIgnore public float getNozzle2YOffset() { return headEEPROMData.getNozzle2YOffset(); }
	@JsonIgnore public void setNozzle2YOffset(float v) { headEEPROMData.setNozzle2YOffset(v); }
	@JsonIgnore public float getNozzle2ZOffset() { return headEEPROMData.getNozzle2ZOffset(); }
	@JsonIgnore public void setNozzle2ZOffset(float v) { headEEPROMData.setNozzle2ZOffset(v); }
	@JsonIgnore public float getNozzle2BOffset() { return headEEPROMData.getNozzle2BOffset(); }
	@JsonIgnore public void setNozzle2BOffset(float v) { headEEPROMData.setNozzle2BOffset(v); }
	@JsonIgnore public float getHeadHours() { return headEEPROMData.getHeadHours(); }
	@JsonIgnore public void setHeadHours(float v) { headEEPROMData.setHeadHours(v); }
	@JsonIgnore public String getHeadTypeCode() { return headEEPROMData.getHeadTypeCode(); }
	@JsonIgnore public void setHeadTypeCode(String v) { headEEPROMData.setHeadTypeCode(v); }
	@JsonIgnore public String getUniqueID() { return headEEPROMData.getUniqueID(); }
	@JsonIgnore public void setUniqueID(String v) { headEEPROMData.setUniqueID(v); }
	@JsonIgnore public float getThermistorBeta() { return headEEPROMData.getThermistorBeta(); }
	@JsonIgnore public void setThermistorBeta(float v) { headEEPROMData.setThermistorBeta(v); }
	@JsonIgnore public float getThermistorTCal() { return headEEPROMData.getThermistorTCal(); }
	@JsonIgnore public void setThermistorTCal(float v) { headEEPROMData.setThermistorTCal(v); }
	@JsonIgnore public float getLastFilamentTemperature(int n) { return headEEPROMData.getLastFilamentTemperature(n); }
	@JsonIgnore public void setLastFilamentTemperature0(float v) { headEEPROMData.setLastFilamentTemperature0(v); }
	@JsonIgnore public void setLastFilamentTemperature1(float v) { headEEPROMData.setLastFilamentTemperature1(v); }
	@JsonIgnore public String getFilament0ID() { return headEEPROMData.getFilament0ID(); }
	@JsonIgnore public void setFilament0ID(String v) { headEEPROMData.setFilament0ID(v); }
	@JsonIgnore public String getFilament1ID() { return headEEPROMData.getFilament1ID(); }
	@JsonIgnore public void setFilament1ID(String v) { headEEPROMData.setFilament1ID(v); }
	@JsonIgnore public String getFilamentID(int n) { return headEEPROMData.getFilamentID(n); }
	@JsonIgnore public String getWeekNumber() { return headEEPROMData.getWeekNumber(); }
	@JsonIgnore public void setWeekNumber(String v) { headEEPROMData.setWeekNumber(v); }
	@JsonIgnore public String getYearNumber() { return headEEPROMData.getYearNumber(); }
	@JsonIgnore public void setYearNumber(String v) { headEEPROMData.setYearNumber(v); }
	@JsonIgnore public String getPONumber() { return headEEPROMData.getPONumber(); }
	@JsonIgnore public void setPONumber(String v) { headEEPROMData.setPONumber(v); }
	@JsonIgnore public String getSerialNumber() { return headEEPROMData.getSerialNumber(); }
	@JsonIgnore public void setSerialNumber(String v) { headEEPROMData.setSerialNumber(v); }
	@JsonIgnore public String getChecksum() { return headEEPROMData.getChecksum(); }
	@JsonIgnore public void setChecksum(String v) { headEEPROMData.setChecksum(v); }

	@JsonIgnore
	public void updateContents(String headTypeCodeIn, String uniqueIdIn,
			int numberOfHeaters, float maxTempIn, float betaIn, float tCalIn,
			float lastFilamentTemp0In, String filamentID0In,
			float lastFilamentTemp1In, String filamentID1In,
			float hoursUsedIn, int numberOfNozzles,
			float nozzle1XOffsetIn, float nozzle1YOffsetIn, float nozzle1ZOffsetIn, float nozzle1BOffsetIn,
			float nozzle2XOffsetIn, float nozzle2YOffsetIn, float nozzle2ZOffsetIn, float nozzle2BOffsetIn)
	{
		headEEPROMData.setHeadTypeCode(headTypeCodeIn);
		headEEPROMData.setUniqueID(uniqueIdIn);
		if (numberOfHeaters > 0)
		{
			headEEPROMData.setMaximumTemperature(maxTempIn);
			headEEPROMData.setThermistorBeta(betaIn);
			headEEPROMData.setThermistorTCal(tCalIn);
			headEEPROMData.setLastFilamentTemperature0(lastFilamentTemp0In);
			headEEPROMData.setFilament0ID(filamentID0In);
			if (numberOfHeaters > 1)
			{
				headEEPROMData.setLastFilamentTemperature1(lastFilamentTemp1In);
				headEEPROMData.setFilament1ID(filamentID1In);
			}
		}
		headEEPROMData.setHeadHours(hoursUsedIn);
		if (numberOfNozzles > 0)
		{
			headEEPROMData.setNozzle1XOffset(nozzle1XOffsetIn);
			headEEPROMData.setNozzle1YOffset(nozzle1YOffsetIn);
			headEEPROMData.setNozzle1ZOffset(nozzle1ZOffsetIn);
			headEEPROMData.setNozzle1BOffset(nozzle1BOffsetIn);
		}
		if (numberOfNozzles > 1)
		{
			headEEPROMData.setNozzle2XOffset(nozzle2XOffsetIn);
			headEEPROMData.setNozzle2YOffset(nozzle2YOffsetIn);
			headEEPROMData.setNozzle2ZOffset(nozzle2ZOffsetIn);
			headEEPROMData.setNozzle2BOffset(nozzle2BOffsetIn);
		}
	}

	@Override
	public int hashCode()
	{
		return new HashCodeBuilder(15, 39).append(headEEPROMData).toHashCode();
	}

	@Override
	public boolean equals(Object obj)
	{
		if (!(obj instanceof HeadEEPROMDataResponse)) return false;
		if (obj == this) return true;
		HeadEEPROMDataResponse rhs = (HeadEEPROMDataResponse) obj;
		return new EqualsBuilder().append(headEEPROMData, rhs.headEEPROMData).isEquals();
	}
}
