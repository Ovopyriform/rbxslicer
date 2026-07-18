package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Variable-length response to an EXECUTE_GCODE command.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.GCodeDataResponse}.
 */
public class GCodeDataResponse extends RoboxRxPacket
{
	@JsonIgnore
	private final String charsetToUse = "US-ASCII";
	@JsonIgnore
	private final int lengthFieldBytes = 4;

	private String GCodeResponse = "";

	public GCodeDataResponse()
	{
		super(RxPacketTypeEnum.GCODE_RESPONSE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		boolean success = false;

		try
		{
			int byteOffset = 1;

			String lengthString = new String(byteData, byteOffset, lengthFieldBytes, charsetToUse);
			byteOffset += lengthFieldBytes;

			int lengthOfData = Integer.valueOf(lengthString, 16);

			GCodeResponse = new String(byteData, byteOffset, lengthOfData, charsetToUse);

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to convert byte array to GCode Response");
		}

		return success;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 5;
	}

	/**
	 * @return the GCode output text returned by the printer
	 */
	public String getGCodeResponse()
	{
		return GCodeResponse;
	}

	public void setGCodeResponse(String GCodeResponse)
	{
		this.GCodeResponse = GCodeResponse;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append(">>>>>>>>>>\n");
		outputString.append("Packet type:");
		outputString.append(getPacketType().name());
		outputString.append("\n");
		outputString.append("GCode response: ").append(GCodeResponse);
		outputString.append("\n");
		outputString.append(">>>>>>>>>>\n");

		return outputString.toString();
	}
}
