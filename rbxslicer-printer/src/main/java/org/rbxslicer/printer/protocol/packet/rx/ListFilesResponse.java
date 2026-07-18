package org.rbxslicer.printer.protocol.packet.rx;

import java.util.ArrayList;

/**
 * Abstract base for LIST_FILES_RESPONSE packets.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.ListFilesResponse}.
 */
public abstract class ListFilesResponse extends RoboxRxPacket
{
	public ListFilesResponse()
	{
		super(RxPacketTypeEnum.LIST_FILES_RESPONSE, false, false);
	}

	@Override
	public abstract boolean populatePacket(byte[] byteData, float requiredFirmwareVersion);

	/**
	 * @return list of print job IDs stored on the printer
	 */
	public abstract ArrayList<String> getPrintJobIDs();
}
