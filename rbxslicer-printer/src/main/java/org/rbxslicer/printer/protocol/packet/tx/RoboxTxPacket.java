package org.rbxslicer.printer.protocol.packet.tx;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Abstract base for all Robox TX (host → printer) packets.
 *
 * Adapted from {@code celtech.roboxbase.comms.tx.RoboxTxPacket}.
 */
public abstract class RoboxTxPacket
{
	protected static final Logger LOGGER = LogManager.getLogger();

	private TxPacketTypeEnum packetType = null;
	protected String messagePayload = null;
	private int sequenceNumber = -1;
	private boolean includeSequenceNumber = false;
	private boolean includeCharsOfDataInOutput = false;

	public RoboxTxPacket() {}

	/**
	 * @param packetType              the command type
	 * @param includeSequenceNumber   true for DATA_FILE_CHUNK / END_OF_DATA_FILE
	 * @param includeCharsOfDataInOutput true for EXECUTE_GCODE / END_OF_DATA_FILE
	 */
	public RoboxTxPacket(TxPacketTypeEnum packetType, boolean includeSequenceNumber, boolean includeCharsOfDataInOutput)
	{
		this.packetType = packetType;
		this.includeSequenceNumber = includeSequenceNumber;
		this.includeCharsOfDataInOutput = includeCharsOfDataInOutput;
	}

	public TxPacketTypeEnum getPacketType()
	{
		return packetType;
	}

	public void setPacketType(TxPacketTypeEnum packetType)
	{
		this.packetType = packetType;
	}

	public String getMessagePayload()
	{
		return messagePayload;
	}

	public void setMessagePayload(String messagePayload)
	{
		this.messagePayload = messagePayload;
	}

	public void setMessagePayloadBytes(byte[] messagePayload)
	{
		this.messagePayload = new String(messagePayload, 1, messagePayload.length - 1);
	}

	public int getSequenceNumber()
	{
		return sequenceNumber;
	}

	public void setSequenceNumber(int sequenceNumber)
	{
		this.sequenceNumber = sequenceNumber;
	}

	public boolean isIncludeSequenceNumber()
	{
		return includeSequenceNumber;
	}

	public void setIncludeSequenceNumber(boolean includeSequenceNumber)
	{
		this.includeSequenceNumber = includeSequenceNumber;
	}

	public boolean isIncludeCharsOfDataInOutput()
	{
		return includeCharsOfDataInOutput;
	}

	public void setIncludeCharsOfDataInOutput(boolean includeCharsOfDataInOutput)
	{
		this.includeCharsOfDataInOutput = includeCharsOfDataInOutput;
	}

	/**
	 * Serialise this packet to the wire byte array.
	 * Layout: {@code [1-byte cmd] [8-hex seq# if enabled] [4-hex len if enabled] [ASCII payload]}
	 *
	 * @return the on-wire byte array
	 */
	public byte[] toByteArray()
	{
		byte[] payloadBytes = constructPayloadString().getBytes(StandardCharsets.US_ASCII);

		byte[] outputArray = new byte[1 + payloadBytes.length];
		outputArray[0] = packetType.getCommandByte();
		System.arraycopy(payloadBytes, 0, outputArray, 1, payloadBytes.length);

		return outputArray;
	}

	public String constructPayloadString()
	{
		StringBuilder sb = new StringBuilder();
		if (includeSequenceNumber)
			sb.append(String.format("%08X", sequenceNumber));
		if (includeCharsOfDataInOutput && messagePayload != null)
			sb.append(String.format("%04X", messagePayload.length()));
		if (messagePayload != null)
			sb.append(messagePayload);
		return sb.toString();
	}

	/**
	 * Populate this packet from raw RX bytes (used for TX-as-template patterns).
	 *
	 * @param byteData raw bytes from the wire
	 * @return true on success
	 */
	public abstract boolean populatePacket(byte[] byteData);

	@Override
	public String toString()
	{
		return ">>>---<<<\nCommand: 0x" + String.format("%02X", packetType.getCommandByte())
				+ "\nPayload: " + messagePayload + "\n>>>---<<<";
	}

	@Override
	public int hashCode()
	{
		return Objects.hash(packetType, messagePayload, sequenceNumber, includeSequenceNumber, includeCharsOfDataInOutput);
	}

	@Override
	public boolean equals(Object obj)
	{
		if (this == obj) return true;
		if (!(obj instanceof RoboxTxPacket other)) return false;
		return Objects.equals(packetType, other.packetType)
				&& Objects.equals(messagePayload, other.messagePayload)
				&& sequenceNumber == other.sequenceNumber
				&& includeSequenceNumber == other.includeSequenceNumber
				&& includeCharsOfDataInOutput == other.includeCharsOfDataInOutput;
	}
}
