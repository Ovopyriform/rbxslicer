package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;

/**
 * Response to READ_HOURS_COUNTER — printer cumulative running-hours value.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.HoursCounterResponse}.
 */
public class HoursCounterResponse extends RoboxRxPacket
{
	private final String charsetToUse = "US-ASCII";
	private final int bytesUsed = 8;
	private float hoursCounterFloat = 0;

	public HoursCounterResponse()
	{
		super(RxPacketTypeEnum.HOURS_COUNTER, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		boolean success = false;

		try
		{
			int byteOffset = 1;

			String hoursCounterString = new String(byteData, byteOffset, bytesUsed, charsetToUse).trim();
			byteOffset += bytesUsed;

			this.hoursCounterFloat = Float.valueOf(hoursCounterString);

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to convert byte array to Hours Counter Response");
		}

		return success;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 9;
	}

	/**
	 * @return cumulative printer running-hours
	 */
	public float getHoursCounter()
	{
		return hoursCounterFloat;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append(">>>>>>>>>>\n");
		outputString.append("Packet type:");
		outputString.append(getPacketType().name());
		outputString.append("\n");
		outputString.append("Hours Counter: " + getHoursCounter());
		outputString.append("\n");
		outputString.append(">>>>>>>>>>\n");

		return outputString.toString();
	}
}
