package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;

/**
 * File-transfer progress report — returned in response to READ_SEND_FILE_REPORT.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.SendFile}.
 */
public class SendFile extends RoboxRxPacket
{
	private final String charsetToUse = "US-ASCII";
	private String fileID = null;
	private final int fileIDBytes = 16;
	private int expectedSequenceNumber = -1;
	private final int expectedSequenceNumberBytes = 8;

	public SendFile()
	{
		super(RxPacketTypeEnum.SEND_FILE, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		boolean success = false;

		try
		{
			int byteOffset = 1;
			this.fileID = new String(byteData, byteOffset, fileIDBytes, charsetToUse).trim();
			byteOffset += fileIDBytes;

			String expectedSequenceNumberString = new String(byteData, byteOffset,
					expectedSequenceNumberBytes, charsetToUse).trim();
			byteOffset += expectedSequenceNumberBytes;

			if (!expectedSequenceNumberString.isEmpty())
				this.expectedSequenceNumber = Integer.valueOf(expectedSequenceNumberString, 16);
			else
				this.expectedSequenceNumber = -1;

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to convert byte array to Send File");
		}

		return success;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 25;
	}

	/**
	 * @return the file ID being transferred, or {@code null} if not yet populated
	 */
	public String getFileID()
	{
		return fileID;
	}

	/**
	 * @return expected next sequence number, or {@code -1} if none
	 */
	public int getExpectedSequenceNumber()
	{
		return expectedSequenceNumber;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append(">>>>>>>>>>\n");
		outputString.append("Packet type:");
		outputString.append(getPacketType().name());
		outputString.append("\n");
		outputString.append("File ID: " + getFileID());
		outputString.append("\n");
		outputString.append("Expected sequence number: " + getExpectedSequenceNumber());
		outputString.append("\n");
		outputString.append(">>>>>>>>>>\n");

		return outputString.toString();
	}
}
