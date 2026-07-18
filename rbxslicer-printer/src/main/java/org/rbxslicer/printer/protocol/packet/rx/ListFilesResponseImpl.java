package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;

/**
 * Parses the list of print job IDs stored on the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.ListFilesResponseImpl}.
 */
public class ListFilesResponseImpl extends ListFilesResponse
{
	private final String charsetToUse = "US-ASCII";
	private final int lengthFieldBytes = 2;

	private ArrayList<String> printJobIDs = new ArrayList<>();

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

			int numberOfIDs = Integer.valueOf(lengthString, 16);

			for (int counter = 0; counter < numberOfIDs; counter++)
			{
				String jobID = new String(byteData, byteOffset, 16, charsetToUse);
				byteOffset += 16;
				printJobIDs.add(jobID);
			}

			success = true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to extract print job IDs");
		}

		return success;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 3;
	}

	@Override
	public ArrayList<String> getPrintJobIDs()
	{
		return printJobIDs;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append(">>>>>>>>>>\n");
		outputString.append("Packet type:");
		outputString.append(getPacketType().name());
		outputString.append("\n");
		outputString.append("Print job IDs: ").append(printJobIDs);
		outputString.append("\n");
		outputString.append(">>>>>>>>>>\n");

		return outputString.toString();
	}
}
