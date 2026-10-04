package org.rbxslicer.printer.protocol.packet.tx;

import java.io.UnsupportedEncodingException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printer.ColourHex;
import org.rbxslicer.printer.protocol.util.EnumStringConverter;
import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;
import org.rbxslicer.printer.protocol.util.StringToBase64Encoder;

/**
 * TX command to write reel 1 EEPROM data.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.WriteReel1EEPROM}.
 */
public class WriteReel1EEPROM extends RoboxTxPacket
{
	private static final Logger LOGGER = LogManager.getLogger();

	public static final int FRIENDLY_NAME_LENGTH = 40;
	public static final int MATERIAL_TYPE_LENGTH = 1;
	public static final int DISPLAY_COLOUR_LENGTH = 6;
	public static final int REEL_EEPROM_PADDING_LENGTH = 80 - FRIENDLY_NAME_LENGTH - MATERIAL_TYPE_LENGTH;

	public WriteReel1EEPROM()
	{
		super(TxPacketTypeEnum.WRITE_REEL_1_EEPROM, false, false);
	}

	private String formatString(String rawString, int length)
	{
		return String.format("%-" + length + "s", rawString);
	}

	public String filamentID;
	public float reelFirstLayerNozzleTemperature;
	public float reelNozzleTemperature;
	public float reelFirstLayerBedTemperature;
	public float reelBedTemperature;
	public float reelAmbientTemperature;
	public float reelFilamentDiameter;
	public float reelFilamentMultiplier;
	public float reelFeedRateMultiplier;
	public float reelRemainingFilament;
	public String friendlyName;
	public MaterialType materialType;
	public String displayColourString;

	public void populateEEPROM(String filamentID, float reelFirstLayerNozzleTemperature,
			float reelNozzleTemperature,
			float reelFirstLayerBedTemperature, float reelBedTemperature, float reelAmbientTemperature,
			float reelFilamentDiameter,
			float reelFilamentMultiplier, float reelFeedRateMultiplier, float reelRemainingFilament,
			String friendlyName, MaterialType materialType, String displayColourString)
	{
		StringBuilder payload = new StringBuilder();
		FixedDecimalFloatFormat decimalFloatFormatter = new FixedDecimalFloatFormat();

		this.filamentID = filamentID;
		this.reelFirstLayerNozzleTemperature = reelFirstLayerNozzleTemperature;
		this.reelNozzleTemperature = reelNozzleTemperature;
		this.reelFirstLayerBedTemperature = reelFirstLayerBedTemperature;
		this.reelBedTemperature = reelBedTemperature;
		this.reelAmbientTemperature = reelAmbientTemperature;
		this.reelFilamentDiameter = reelFilamentDiameter;
		this.reelFilamentMultiplier = reelFilamentMultiplier;
		this.reelFeedRateMultiplier = reelFeedRateMultiplier;
		this.reelRemainingFilament = reelRemainingFilament;
		this.friendlyName = friendlyName;
		this.materialType = materialType;
		this.displayColourString = ColourHex.requireBare(displayColourString);

		payload.append(formatString(filamentID, 16));
		payload.append(formatString(displayColourString, DISPLAY_COLOUR_LENGTH));
		payload.append(formatString(" ", 24 - DISPLAY_COLOUR_LENGTH));
		payload.append(decimalFloatFormatter.format(reelFirstLayerNozzleTemperature));
		payload.append(decimalFloatFormatter.format(reelNozzleTemperature));
		payload.append(decimalFloatFormatter.format(reelFirstLayerBedTemperature));
		payload.append(decimalFloatFormatter.format(reelBedTemperature));
		payload.append(decimalFloatFormatter.format(reelAmbientTemperature));
		payload.append(decimalFloatFormatter.format(reelFilamentDiameter));
		payload.append(decimalFloatFormatter.format(reelFilamentMultiplier));
		payload.append(decimalFloatFormatter.format(reelFeedRateMultiplier));

		String friendlyNameEncoded;
		try
		{
			friendlyNameEncoded = StringToBase64Encoder.encode(friendlyName, FRIENDLY_NAME_LENGTH);
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Unable to encode string: " + friendlyName);
			friendlyNameEncoded = "";
		}
		payload.append(formatString(friendlyNameEncoded, FRIENDLY_NAME_LENGTH));

		String materialTypeInt = EnumStringConverter.intToString(0);
		if (materialType != null)
			materialTypeInt = EnumStringConverter.intToString(materialType.ordinal());
		payload.append(materialTypeInt);

		payload.append(formatString(" ", REEL_EEPROM_PADDING_LENGTH));

		String remainingFilamentValue = decimalFloatFormatter.format(reelRemainingFilament);
		if (remainingFilamentValue.length() > 8)
		{
			String oldValue = remainingFilamentValue;
			remainingFilamentValue = remainingFilamentValue.substring(0, 8);
			LOGGER.warn("Truncated remaining filament value from " + oldValue + " to " + remainingFilamentValue);
		}
		payload.append(remainingFilamentValue);

		this.setMessagePayload(payload.toString());
	}

	@Override
	public byte[] toByteArray()
	{
		int bufferSize = 1 + 4;
		if (messagePayload != null)
			bufferSize += messagePayload.length();

		byte[] outputArray = new byte[bufferSize];
		outputArray[0] = TxPacketTypeEnum.WRITE_REEL_1_EEPROM.getCommandByte();

		StringBuilder finalPayload = new StringBuilder();
		finalPayload.append("00");
		finalPayload.append(String.format("%02X", 192));
		if (getMessagePayload() != null)
			finalPayload.append(messagePayload);

		if (bufferSize > 1)
		{
			try
			{
				byte[] payloadBytes = finalPayload.toString().getBytes("US-ASCII");
				for (int i = 1; i <= payloadBytes.length; i++)
					outputArray[i] = payloadBytes[i - 1];
			}
			catch (UnsupportedEncodingException ex)
			{
				LOGGER.error("Couldn't encode message for output");
			}
		}
		return outputArray;
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	public String getFilamentID() { return filamentID; }
	public float getReelFirstLayerNozzleTemperature() { return reelFirstLayerNozzleTemperature; }
	public float getReelNozzleTemperature() { return reelNozzleTemperature; }
	public float getReelFirstLayerBedTemperature() { return reelFirstLayerBedTemperature; }
	public float getReelBedTemperature() { return reelBedTemperature; }
	public float getReelAmbientTemperature() { return reelAmbientTemperature; }
	public float getReelFilamentDiameter() { return reelFilamentDiameter; }
	public float getReelFilamentMultiplier() { return reelFilamentMultiplier; }
	public float getReelFeedRateMultiplier() { return reelFeedRateMultiplier; }
	public float getReelRemainingFilament() { return reelRemainingFilament; }
	public String getFriendlyName() { return friendlyName; }
	public MaterialType getMaterialType() { return materialType; }
	public String getDisplayColourString() { return displayColourString; }

	@Override
	public String toString()
	{
		StringBuilder sb = new StringBuilder();
		sb.append("Reel 1 write\n");
		sb.append("Friendly Name: ").append(getFriendlyName()).append('\n');
		sb.append("Filament ID: ").append(getFilamentID()).append('\n');
		sb.append("Material Type: ").append(getMaterialType()).append('\n');
		sb.append("Ambient Temperature: ").append(getReelAmbientTemperature()).append('\n');
		sb.append("Bed Temperature: ").append(getReelBedTemperature()).append('\n');
		sb.append("Feed rate multiplier: ").append(getReelFeedRateMultiplier()).append('\n');
		sb.append("Filament diameter: ").append(getReelFilamentDiameter()).append('\n');
		sb.append("Remaining length: ").append(getReelRemainingFilament()).append('\n');
		return sb.toString();
	}
}
