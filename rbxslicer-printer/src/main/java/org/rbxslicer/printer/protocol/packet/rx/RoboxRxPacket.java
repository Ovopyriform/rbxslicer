package org.rbxslicer.printer.protocol.packet.rx;

import java.nio.charset.StandardCharsets;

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
		String ascii = new String(messagePayload, 1, messagePayload.length - 1, StandardCharsets.US_ASCII);
		this.messagePayload = sanitiseForDisplay(ascii);
	}

	/**
	 * Replaces every non-printable US-ASCII character — NUL padding, other control/whitespace
	 * chars, and anything above 0x7E (a decode artefact: {@code US_ASCII} maps out-of-range bytes
	 * to {@code '?'}, but the printer only ever sends US-ASCII) — with {@code '.'} so a raw packet
	 * dump renders as one legible line instead of the printing-terminal's tofu/box glyphs. Same
	 * "firmware pads with control bytes, callers should not have to see them raw" rationale as
	 * {@link StatusResponse}'s {@code normalisePrintJobID}, just applied per-character across the
	 * whole payload rather than truncating at the first NUL.
	 */
	private static String sanitiseForDisplay(String ascii)
	{
		StringBuilder sb = new StringBuilder(ascii.length());
		for (int i = 0; i < ascii.length(); i++)
		{
			char c = ascii.charAt(i);
			sb.append(c >= 0x20 && c < 0x7F ? c : '.');
		}
		return sb.toString();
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
