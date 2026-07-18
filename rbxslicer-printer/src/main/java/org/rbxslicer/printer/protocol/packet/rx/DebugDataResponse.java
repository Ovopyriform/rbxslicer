package org.rbxslicer.printer.protocol.packet.rx;

import java.util.ArrayList;
import java.util.List;

/**
 * Response to READ_DEBUG_DATA — raw firmware debug bit-set.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.DebugDataResponse}.
 */
public class DebugDataResponse extends RoboxRxPacket
{
	private List<Integer> debugResponse = new ArrayList<>();

	public DebugDataResponse()
	{
		super(RxPacketTypeEnum.DEBUG_DATA, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		int byteOffset = 1;
		int lengthOfData = 256;

		while (byteOffset <= lengthOfData)
		{
			if ((byteData[byteOffset] & 1) > 0)
				debugResponse.add(byteOffset - 1);
			byteOffset++;
		}

		return true;
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 257;
	}

	/**
	 * @return list of bit positions that were set in the debug payload
	 */
	public List<Integer> getDebugData()
	{
		return debugResponse;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append(">>>>>>>>>>\n");
		outputString.append("Packet type:");
		outputString.append(getPacketType().name());
		outputString.append("\n");
		outputString.append("Debug data:" + debugResponse);
		outputString.append("\n");
		outputString.append(">>>>>>>>>>\n");

		return outputString.toString();
	}
}
