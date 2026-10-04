package org.rbxslicer.printer.protocol.packet.rx;

import static org.rbxslicer.printer.protocol.packet.tx.WriteReel0EEPROM.FRIENDLY_NAME_LENGTH;
import static org.rbxslicer.printer.protocol.packet.tx.WriteReel0EEPROM.MATERIAL_TYPE_LENGTH;
import static org.rbxslicer.printer.protocol.packet.tx.WriteReel0EEPROM.REEL_EEPROM_PADDING_LENGTH;

import java.io.UnsupportedEncodingException;
import java.text.ParseException;

import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printer.ColourHex;
import org.rbxslicer.printer.protocol.util.EnumStringConverter;
import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;
import org.rbxslicer.printer.protocol.util.StringToBase64Encoder;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Abstract base for reel EEPROM response packets (reel 0 and reel 1). 193 bytes.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.ReelEEPROMDataResponse}.
 */
public abstract class ReelEEPROMDataResponse extends RoboxRxPacket
{
	@JsonIgnore
	private final String charsetToUse = "US-ASCII";
	@JsonIgnore
	private final int decimalFloatFormatBytes = 8;
	@JsonIgnore
	private final int materialTypeCodeBytes = 16;
	@JsonIgnore
	private final int uniqueIDBytes = 24;
	@JsonIgnore
	private final int colourBytes = 6;

	private String filamentID;
	private int firstLayerNozzleTemperature;
	private int nozzleTemperature;
	private int firstLayerBedTemperature;
	private int bedTemperature;
	private int ambientTemperature;
	private float filamentDiameter;
	private float filamentMultiplier;
	private float feedRateMultiplier;
	private float remainingFilament;
	private MaterialType reelMaterialType;
	private String displayColourHex;
	private String friendlyName;

	private int reelNumber = 0;

	protected ReelEEPROMDataResponse(RxPacketTypeEnum packetType, boolean includeSequenceNumber, boolean includeCharsOfDataInOutput)
	{
		super(packetType, includeSequenceNumber, includeCharsOfDataInOutput);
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

			filamentID = (new String(byteData, byteOffset, materialTypeCodeBytes, charsetToUse)).trim();
			byteOffset += materialTypeCodeBytes;

			String rawColour = new String(byteData, byteOffset, colourBytes, charsetToUse);
			this.displayColourHex = ColourHex.normalise(rawColour);
			byteOffset += uniqueIDBytes;

			String firstLayerNozzleTempString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { firstLayerNozzleTemperature = decimalFloatFormatter.parse(firstLayerNozzleTempString.trim()).intValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse first layer nozzle temperature - " + firstLayerNozzleTempString); }

			String printNozzleTempString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { nozzleTemperature = decimalFloatFormatter.parse(printNozzleTempString.trim()).intValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse nozzle temperature - " + printNozzleTempString); }

			String firstLayerBedTempString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { firstLayerBedTemperature = decimalFloatFormatter.parse(firstLayerBedTempString.trim()).intValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse first layer bed temperature - " + firstLayerBedTempString); }

			String bedTempString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { bedTemperature = decimalFloatFormatter.parse(bedTempString.trim()).intValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse bed temperature - " + bedTempString); }

			String ambientTempString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { ambientTemperature = decimalFloatFormatter.parse(ambientTempString.trim()).intValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse ambient temperature - " + ambientTempString); }

			String filamentDiameterString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { filamentDiameter = decimalFloatFormatter.parse(filamentDiameterString.trim()).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse filament diameter - " + filamentDiameterString); }

			String filamentMultiplierString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { filamentMultiplier = decimalFloatFormatter.parse(filamentMultiplierString.trim()).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse max extrusion rate - " + filamentMultiplierString); }

			String feedRateMultiplierString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { feedRateMultiplier = decimalFloatFormatter.parse(feedRateMultiplierString.trim()).floatValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse extrusion multiplier - " + feedRateMultiplierString); }

			String encodedFriendlyName = new String(byteData, byteOffset, FRIENDLY_NAME_LENGTH, charsetToUse);
			try { friendlyName = StringToBase64Encoder.decode(encodedFriendlyName); }
			catch (IllegalArgumentException ex)
			{
				LOGGER.error("Failed to decode material name.");
				friendlyName = "";
			}
			byteOffset += FRIENDLY_NAME_LENGTH;

			if (friendlyName.length() == 0)
				friendlyName = filamentID;

			String intMaterialTypeString = new String(byteData, byteOffset, MATERIAL_TYPE_LENGTH, charsetToUse);
			int intMaterialType = EnumStringConverter.stringToInt(intMaterialTypeString);
			try { reelMaterialType = MaterialType.values()[intMaterialType]; }
			catch (ArrayIndexOutOfBoundsException ex)
			{
				LOGGER.error("Couldn't parse material type from reel");
				reelMaterialType = MaterialType.values()[0];
			}
			byteOffset += MATERIAL_TYPE_LENGTH;

			byteOffset += REEL_EEPROM_PADDING_LENGTH;

			String remainingLengthString = new String(byteData, byteOffset, decimalFloatFormatBytes, charsetToUse);
			byteOffset += decimalFloatFormatBytes;
			try { remainingFilament = decimalFloatFormatter.parse(remainingLengthString.trim()).intValue(); }
			catch (ParseException ex) { LOGGER.error("Couldn't parse remaining length - " + remainingLengthString); }

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to convert byte array to Printer ID Response");
		}

		return success;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion) { return 193; }

	@Override
	public String toString()
	{
		return ">>>>>>>>>>\n"
				+ "Packet type: " + getPacketType().name() + "\n"
				+ "Reel number: " + reelNumber + "\n"
				+ "Filament ID: " + filamentID + "\n"
				+ "Friendly name: " + friendlyName + "\n"
				+ "Material type: " + reelMaterialType + "\n"
				+ "Display colour: " + displayColourHex + "\n"
				+ "First layer nozzle temperature: " + firstLayerNozzleTemperature + "\n"
				+ "Nozzle temperature: " + nozzleTemperature + "\n"
				+ "First layer bed temperature: " + firstLayerBedTemperature + "\n"
				+ "Bed temperature: " + bedTemperature + "\n"
				+ "Ambient temperature: " + ambientTemperature + "\n"
				+ "Filament diameter: " + filamentDiameter + "\n"
				+ "Filament multiplier: " + filamentMultiplier + "\n"
				+ "Feed rate multiplier: " + feedRateMultiplier + "\n"
				+ "Remaining filament: " + remainingFilament + "\n"
				+ ">>>>>>>>>>\n";
	}

	// ── getters ────────────────────────────────────────────────────────────────

	public String getFilamentID() { return filamentID; }
	public String getFriendlyName() { return friendlyName; }
	public int getFirstLayerNozzleTemperature() { return firstLayerNozzleTemperature; }
	public int getNozzleTemperature() { return nozzleTemperature; }
	public int getFirstLayerBedTemperature() { return firstLayerBedTemperature; }
	public int getBedTemperature() { return bedTemperature; }
	public int getAmbientTemperature() { return ambientTemperature; }
	public float getFilamentDiameter() { return filamentDiameter; }
	public float getFilamentMultiplier() { return filamentMultiplier; }
	public float getFeedRateMultiplier() { return feedRateMultiplier; }
	public float getRemainingFilament() { return remainingFilament; }
	public MaterialType getMaterialType() { return reelMaterialType; }
	/** Bare uppercase {@code RRGGBB}, no {@code #}; empty if the EEPROM colour isn't a hex colour. */
	@JsonProperty("displayColourString")
	public String getDisplayColourHex() { return displayColourHex; }
	public int getReelNumber() { return reelNumber; }

	// ── setters ────────────────────────────────────────────────────────────────

	public void setFilamentID(String v) { this.filamentID = v; }
	public void setFirstLayerNozzleTemperature(int v) { this.firstLayerNozzleTemperature = v; }
	public void setNozzleTemperature(int v) { this.nozzleTemperature = v; }
	public void setFirstLayerBedTemperature(int v) { this.firstLayerBedTemperature = v; }
	public void setBedTemperature(int v) { this.bedTemperature = v; }
	public void setAmbientTemperature(int v) { this.ambientTemperature = v; }
	public void setFilamentDiameter(float v) { this.filamentDiameter = v; }
	public void setFilamentMultiplier(float v) { this.filamentMultiplier = v; }
	public void setFeedRateMultiplier(float v) { this.feedRateMultiplier = v; }
	public void setRemainingFilament(float v) { this.remainingFilament = v; }
	public void setMaterialType(MaterialType v) { this.reelMaterialType = v; }
	/**
	 * Network (Root server) JSON still names this property {@code displayColourString} and carries
	 * a CSS {@code "#RRGGBB"} value; normalised to bare hex on the way in.
	 */
	@JsonProperty("displayColourString")
	public void setDisplayColourHex(String v) { this.displayColourHex = ColourHex.normalise(v); }
	public void setFriendlyName(String v) { this.friendlyName = v; }
	public void setReelNumber(int v) { this.reelNumber = v; }

	public void updateContents(
			String reelFilamentIDIn,
			int reelFirstLayerNozzleTemperatureIn,
			int reelNozzleTemperatureIn,
			int reelFirstLayerBedTemperatureIn,
			int reelBedTemperatureIn,
			int reelAmbientTemperatureIn,
			float reelFilamentDiameterIn,
			float reelFilamentMultiplierIn,
			float reelFeedRateMultiplierIn,
			float reelRemainingFilamentIn,
			MaterialType reelMaterialTypeIn,
			String reelDisplayColourIn,
			String reelFriendlyNameIn)
	{
		filamentID = reelFilamentIDIn;
		firstLayerNozzleTemperature = reelFirstLayerNozzleTemperatureIn;
		nozzleTemperature = reelNozzleTemperatureIn;
		firstLayerBedTemperature = reelFirstLayerBedTemperatureIn;
		bedTemperature = reelBedTemperatureIn;
		ambientTemperature = reelAmbientTemperatureIn;
		filamentDiameter = reelFilamentDiameterIn;
		filamentMultiplier = reelFilamentMultiplierIn;
		feedRateMultiplier = reelFeedRateMultiplierIn;
		remainingFilament = reelRemainingFilamentIn;
		reelMaterialType = reelMaterialTypeIn;
		displayColourHex = ColourHex.normalise(reelDisplayColourIn);
		friendlyName = reelFriendlyNameIn;
	}

	@Override
	public int hashCode()
	{
		return new HashCodeBuilder(19, 31)
				.append(filamentID).append(firstLayerNozzleTemperature).append(nozzleTemperature)
				.append(firstLayerBedTemperature).append(bedTemperature).append(ambientTemperature)
				.append(filamentDiameter).append(filamentMultiplier).append(feedRateMultiplier)
				.append(remainingFilament).append(reelMaterialType).append(displayColourHex)
				.append(friendlyName).append(reelNumber)
				.toHashCode();
	}

	@Override
	public boolean equals(Object obj)
	{
		if (!(obj instanceof ReelEEPROMDataResponse)) return false;
		if (obj == this) return true;
		ReelEEPROMDataResponse rhs = (ReelEEPROMDataResponse) obj;
		return new EqualsBuilder()
				.append(filamentID, rhs.filamentID)
				.append(firstLayerNozzleTemperature, rhs.firstLayerNozzleTemperature)
				.append(nozzleTemperature, rhs.nozzleTemperature)
				.append(firstLayerBedTemperature, rhs.firstLayerBedTemperature)
				.append(bedTemperature, rhs.bedTemperature)
				.append(ambientTemperature, rhs.ambientTemperature)
				.append(filamentDiameter, rhs.filamentDiameter)
				.append(filamentMultiplier, rhs.filamentMultiplier)
				.append(feedRateMultiplier, rhs.feedRateMultiplier)
				.append(remainingFilament, rhs.remainingFilament)
				.append(reelMaterialType, rhs.reelMaterialType)
				.append(displayColourHex, rhs.displayColourHex)
				.append(friendlyName, rhs.friendlyName)
				.append(reelNumber, rhs.reelNumber)
				.isEquals();
	}
}
