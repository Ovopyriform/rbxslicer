package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;

/**
 * Response to MEMORY_RW — raw memory read back from the target address.
 *
 * <p><strong>Debug-only backdoor.</strong> Firmware {@code REPORT_MEMORY_RW} (0xF0); not present
 * in the legacy {@code celtech.roboxbase.comms} library this module was adapted from.
 *
 * <p>Wire payload: 256 ASCII hex characters = 128 bytes read back starting at the address given
 * in the corresponding {@link org.rbxslicer.printer.protocol.packet.tx.MemoryReadWrite} request.
 */
public class MemoryRWResponse extends RoboxRxPacket
{
	private static final int HEX_CHARS = 256;

	private String dataHex = "";

	public MemoryRWResponse()
	{
		super(RxPacketTypeEnum.MEMORY_RW, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		try
		{
			this.dataHex = new String(byteData, 1, HEX_CHARS, "US-ASCII");
			return true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to decode Memory RW response");
			return false;
		}
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 1 + HEX_CHARS;
	}

	/**
	 * @return the 256-hex-character (128-byte) payload as read back from the target address
	 */
	public String getDataHex()
	{
		return dataHex;
	}

	@Override
	public String toString()
	{
		return ">>>---<<<\nPacket type: " + getPacketType().name()
				+ "\nData: " + dataHex + "\n>>>---<<<";
	}
}
