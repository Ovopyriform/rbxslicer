package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * RX packet 0xE4 — firmware version response.
 * Fixed length: 9 bytes (1 cmd + 8 ASCII revision string).
 *
 * Adapted from {@code celtech.roboxbase.comms.rx.FirmwareResponse}.
 */
public class FirmwareResponse extends RoboxRxPacket
{
	private static final String CHARSET = "US-ASCII";
	private static final int FIRMWARE_REVISION_BYTES = 8;

	/** Raw 8-char revision string from the wire, e.g. {@code "D768    "}. */
	@JsonProperty
	private String firmwareRevision = null;

	/** Numeric portion of the revision string as a float, e.g. {@code 768.0f}. */
	@JsonProperty
	private float firmwareRevisionFloat = 0f;

	/** Trimmed revision string, e.g. {@code "D768"}. */
	@JsonProperty
	private String firmwareRevisionString = "";

	public FirmwareResponse()
	{
		super(RxPacketTypeEnum.FIRMWARE_RESPONSE, false, false);
	}

	public String getFirmwareRevision()
	{
		return firmwareRevision;
	}

	public float getFirmwareRevisionFloat()
	{
		return firmwareRevisionFloat;
	}

	public String getFirmwareRevisionString()
	{
		return firmwareRevisionString;
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		try
		{
			this.firmwareRevision = new String(byteData, 1, FIRMWARE_REVISION_BYTES, CHARSET);
			this.firmwareRevisionString = firmwareRevision.trim();
			try
			{
				// Strip leading letter (e.g. 'D') and parse the numeric part
				this.firmwareRevisionFloat = Float.valueOf(firmwareRevisionString.substring(1));
			}
			catch (NumberFormatException ex)
			{
				LOGGER.warn("Could not parse firmware version float from: {}", firmwareRevisionString);
			}
			return true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.warn("Failed to decode firmware response");
			return false;
		}
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 9; // 1 cmd + 8 revision bytes
	}

	@Override
	public String toString()
	{
		return ">>>>>>>>>>\nPacket: " + getPacketType().name()
				+ "\nFirmware: " + firmwareRevision + "\n>>>>>>>>>>";
	}
}
