package org.rbxslicer.printer.protocol.packet.rx;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Abstract base for all Robox RX (printer → host) packets.
 *
 * Adapted from {@code celtech.roboxbase.comms.rx.RoboxRxPacket}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class RoboxRxPacket
{
	@SuppressWarnings("unused")
	private static final int SEQUENCE_NUMBER_LENGTH = 8;
	@SuppressWarnings("unused")
	private static final int CHARS_OF_DATA_LENGTH = 4;

	protected static final Logger LOGGER = LogManager.getLogger();

	private RxPacketTypeEnum packetType = null;
	private String messagePayload = null;
	private int sequenceNumber = -1;
	private boolean includeSequenceNumber = false;
	private boolean includeCharsOfDataInOutput = false;

	/**
	 * @param packetType              the response type
	 * @param includeSequenceNumber   unused for discovery packets
	 * @param includeCharsOfDataInOutput unused for discovery packets
	 */
	public RoboxRxPacket(RxPacketTypeEnum packetType, boolean includeSequenceNumber, boolean includeCharsOfDataInOutput)
	{
		this.packetType = packetType;
		this.includeSequenceNumber = includeSequenceNumber;
		this.includeCharsOfDataInOutput = includeCharsOfDataInOutput;
	}

	public RxPacketTypeEnum getPacketType()
	{
		return packetType;
	}

	public void setPacketType(RxPacketTypeEnum packetType)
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

	public boolean isIncludeCharsOfDataInOutput()
	{
		return includeCharsOfDataInOutput;
	}

	/**
	 * Populate this packet from the raw on-wire byte array.
	 *
	 * @param byteData              full buffer (byte 0 = command byte)
	 * @param requiredFirmwareVersion pass {@code RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION}
	 *                                when firmware version is not yet known
	 * @return true on success
	 */
	public abstract boolean populatePacket(byte[] byteData, float requiredFirmwareVersion);

	/**
	 * Total on-wire length of this packet type in bytes (including the command byte).
	 *
	 * @param requiredFirmwareVersion firmware float (some packets vary by version)
	 * @return total byte count
	 */
	public abstract int packetLength(float requiredFirmwareVersion);

	@Override
	public String toString()
	{
		return ">>>---<<<\nCommand: 0x" + String.format("%02X", packetType.getCommandByte())
				+ "\nPayload: " + messagePayload + "\n>>>---<<<";
	}
}
