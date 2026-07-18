package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Raw memory peek/poke — reads back {@code len} bytes at {@code addr} after optionally writing
 * {@code data} there first.
 *
 * <p><strong>Debug-only backdoor.</strong> Firmware {@code COMMAND_MEMORY_RW} (0xF0) allows
 * unrestricted read/write of any 32-bit address in the printer's processor address space,
 * guarded by nothing at the protocol level. Not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 *
 * <p>Wire payload: {@code addr[8 hex]} + {@code len[4 hex]} (in hex <em>characters</em>, i.e.
 * {@code len/2} bytes) + {@code data[len]} hex characters to write (may be empty for a
 * read-only peek).
 */
public class MemoryReadWrite extends RoboxTxPacket
{
	public MemoryReadWrite()
	{
		super(TxPacketTypeEnum.MEMORY_RW, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/**
	 * @param address       32-bit target address
	 * @param hexDataToWrite hex-character data to write at {@code address}; pass an empty string
	 *                       for a read-only peek
	 */
	public void setAddressAndData(int address, String hexDataToWrite)
	{
		StringBuilder payload = new StringBuilder();
		payload.append(String.format("%08X", address));
		payload.append(String.format("%04X", hexDataToWrite.length()));
		payload.append(hexDataToWrite);
		this.setMessagePayload(payload.toString());
	}
}
