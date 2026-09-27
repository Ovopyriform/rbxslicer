package org.rbxslicer.printer.protocol.packet.rx;

import java.io.UnsupportedEncodingException;
import java.util.Base64;

import org.rbxslicer.printer.protocol.domain.PrinterIDDataStructure;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * RX packet 0xE5 — printer identity block response.
 * Fixed length: 257 bytes (1 cmd + 256 payload).
 *
 * Adapted from {@code celtech.roboxbase.comms.rx.PrinterIDResponse}.
 */
public class PrinterIDResponse extends RoboxRxPacket
{
	private static final String CHARSET = "US-ASCII";

	@JsonProperty private String model;
	@JsonProperty private String edition;
	@JsonProperty private String weekOfManufacture;
	@JsonProperty private String yearOfManufacture;
	@JsonProperty private String poNumber;
	@JsonProperty private String serialNumber;
	@JsonProperty private String checkByte;
	@JsonProperty private String electronicsVersion;
	@JsonProperty private String printerFriendlyName;
	/** RRGGBB hex string, e.g. {@code "FF8800"}. Set by {@link #populatePacket}. */
	@JsonProperty private String colourHex = "";
	/**
	 * The raw, unconverted form of the colour value as received — debug aid only, for
	 * {@link #toString()}. On the USB path ({@link #populatePacket}) this is a byte-level hex dump
	 * of the colour field (whitespace inside a legible ASCII payload dump can be collapsed by
	 * copy/paste, which makes {@link #getColourHex()} look wrong when it isn't; this lets the
	 * actual on-wire bytes at that offset be checked directly instead). On the network path
	 * ({@link #setPrinterColour}) this is the verbatim {@code printerColour} string the Root server
	 * sent, before conversion to {@link #colourHex}.
	 */
	@JsonProperty private String colourRawHex = "";

	public PrinterIDResponse()
	{
		super(RxPacketTypeEnum.PRINTER_ID_RESPONSE, false, false);
	}

	/**
	 * Jackson entry point for the network path. The Root server's own {@code PrinterIDResponse}
	 * (see {@code celtech.roboxbase.comms.rx.PrinterIDResponse}) never serialises a
	 * {@code colourHex} property — it builds the colour as
	 * {@code Color.web("#" + colourDigits).toString()} and serialises the result under the
	 * property name {@code printerColour}, in JavaFX {@code Color#toString()} format:
	 * {@code "0x" + RRGGBBAA} lowercase hex, alpha included (e.g. {@code "0x0000ffff"}). Confirmed
	 * against a real Root server's raw JSON response. Silently ignored (via
	 * {@code @JsonIgnoreProperties(ignoreUnknown = true)} on {@link RoboxRxPacket}) before this
	 * setter existed, leaving {@link #colourHex} at its blank default on every network-connected
	 * printer. {@link #populatePacket} (the USB path) never calls this — it sets
	 * {@link #colourHex} directly from the wire bytes instead.
	 */
	@JsonProperty("printerColour")
	private void setPrinterColour(String javaFxColourString)
	{
		if (javaFxColourString == null)
			return;
		String hex = javaFxColourString.trim();
		if (hex.startsWith("0x") || hex.startsWith("0X"))
			hex = hex.substring(2);
		if (hex.length() < 6)
			return;
		colourHex = hex.substring(0, 6).toUpperCase();
		colourRawHex = javaFxColourString;
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);

		try
		{
			int offset = 1; // skip command byte

			model = new String(byteData, offset, PrinterIDDataStructure.modelBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.modelBytes;

			edition = new String(byteData, offset, PrinterIDDataStructure.editionBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.editionBytes;

			weekOfManufacture = new String(byteData, offset, PrinterIDDataStructure.weekOfManufactureBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.weekOfManufactureBytes;

			yearOfManufacture = new String(byteData, offset, PrinterIDDataStructure.yearOfManufactureBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.yearOfManufactureBytes;

			poNumber = new String(byteData, offset, PrinterIDDataStructure.poNumberBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.poNumberBytes;

			serialNumber = new String(byteData, offset, PrinterIDDataStructure.serialNumberBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.serialNumberBytes;

			checkByte = new String(byteData, offset, PrinterIDDataStructure.checkByteBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.checkByteBytes;

			electronicsVersion = new String(byteData, offset, PrinterIDDataStructure.electronicsVersionBytes, CHARSET).trim();
			offset += PrinterIDDataStructure.electronicsVersionBytes;

			offset += PrinterIDDataStructure.firstPadBytes;

			String rawFriendlyName = new String(byteData, offset, PrinterIDDataStructure.printerFriendlyNameBytes, CHARSET).trim();
			printerFriendlyName = decodeBase64IfEncoded(rawFriendlyName);
			offset += PrinterIDDataStructure.printerFriendlyNameBytes;

			offset += PrinterIDDataStructure.secondPadBytes;

			colourHex = new String(byteData, offset, PrinterIDDataStructure.colourBytes, CHARSET).trim();
			colourRawHex = toHex(byteData, offset, PrinterIDDataStructure.colourBytes);
			offset += PrinterIDDataStructure.colourBytes;

			return true;
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Failed to decode printer ID response");
			return false;
		}
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		return 257; // 1 cmd + 256 payload
	}

	// -------------------------------------------------------------------------
	// Accessors
	// -------------------------------------------------------------------------

	public String getModel() { return model; }
	public String getEdition() { return edition; }
	public String getWeekOfManufacture() { return weekOfManufacture; }
	public String getYearOfManufacture() { return yearOfManufacture; }
	public String getPoNumber() { return poNumber; }
	public String getSerialNumber() { return serialNumber; }
	public String getCheckByte() { return checkByte; }
	public String getElectronicsVersion() { return electronicsVersion; }
	public String getPrinterFriendlyName() { return printerFriendlyName; }

	/** Returns the printer display colour as an RRGGBB hex string, e.g. {@code "FF8800"}. */
	public String getColourHex() { return colourHex; }

	/**
	 * The printer's globally-unique identity, e.g. {@code "RBX01-sm-1426-RBX-0001-C"} — the
	 * composite of model, edition, manufacture week/year, PO number, serial number and check byte.
	 * Unlike {@link #getSerialNumber()} alone (a short per-batch counter that two printers from
	 * different manufacturing runs/POs can share), this is what identifies one physical printer
	 * without collision — the value {@code PrinterManager#identityFor} and {@code #reidentify} key
	 * a registered printer by, once known.
	 */
	public String getUniqueId()
	{
		return model + "-" + edition + "-" + weekOfManufacture + yearOfManufacture
				+ "-" + poNumber + "-" + serialNumber + "-" + checkByte;
	}

	/**
	 * Validates the printer ID using a UPS Modulo-10 checksum over the concatenated
	 * identity fields (dashes stripped).
	 *
	 * @return true if the checkByte is correct and model starts with "RBX"
	 */
	public boolean isValid()
	{
		if (model == null || !model.startsWith("RBX") || checkByte == null || checkByte.length() != 1)
		{
			// Legacy DUMMY printers (yearOfManufacture == "1901DUMMY$", checkByte.length == 2)
			if ("1901DUMMY$".equals(yearOfManufacture) && checkByte != null && checkByte.length() == 2)
				return true;
			return false;
		}

		String toChecksum = (model + edition + weekOfManufacture + yearOfManufacture + poNumber + serialNumber)
				.replace("-", "");

		char computed = upsModulo10Checksum(toChecksum);
		return computed == checkByte.charAt(0);
	}

	@Override
	public String toString()
	{
		return ">>>>>>>>>>\n"
				+ "Packet: " + getPacketType().name() + "\n"
				+ "Model: " + model + "\n"
				+ "Edition: " + edition + "\n"
				+ "Week of manufacture: " + weekOfManufacture + "\n"
				+ "Year of manufacture: " + yearOfManufacture + "\n"
				+ "PO number: " + poNumber + "\n"
				+ "Serial number: " + serialNumber + "\n"
				+ "Check byte: " + checkByte + "\n"
				+ "ID: " + getUniqueId() + "\n"
				+ "Friendly name: " + printerFriendlyName + "\n"
				+ "Electronics version: " + electronicsVersion + "\n"
				+ "Colour: " + getColourHex() + " (raw bytes: " + colourRawHex + ")\n"
				+ "Payload: " + getMessagePayload() + "\n"
				+ ">>>>>>>>>>";
	}

	// -------------------------------------------------------------------------
	// Helpers inlined from openautomaker-base (no external deps)
	// -------------------------------------------------------------------------

	/** Formats {@code length} bytes starting at {@code offset} as space-separated uppercase hex. */
	private static String toHex(byte[] data, int offset, int length)
	{
		StringBuilder sb = new StringBuilder(length * 3);
		for (int i = 0; i < length; i++)
		{
			if (i > 0)
				sb.append(' ');
			sb.append(String.format("%02X", data[offset + i]));
		}
		return sb.toString();
	}

	/**
	 * Decodes a MIME Base64-encoded printer friendly name.
	 * Falls back to returning the raw string when it is not valid Base64
	 * (pre-1.000.08 printers used plain text names).
	 */
	private static String decodeBase64IfEncoded(String raw)
	{
		try
		{
			byte[] decoded = Base64.getMimeDecoder().decode(raw);
			String plaintext = new String(decoded, "UTF-8");
			// Re-encode to verify it round-trips (same test as original StringToBase64Encoder.isEncodedData)
			String reEncoded = Base64.getMimeEncoder().encodeToString(plaintext.getBytes("UTF-8"));
			if (reEncoded.equals(raw))
				return plaintext;
		}
		catch (Exception ex)
		{
			// not valid Base64 — fall through
		}
		return raw;
	}

	/**
	 * UPS Modulo-10 checksum over an alphanumeric string.
	 * Ported from {@code org.openautomaker.base.utils.SystemUtils.generateUPSModulo10Checksum}.
	 * Characters not in [0-9A-Za-z] contribute 0.
	 *
	 * @param input alphanumeric string (dashes already stripped)
	 * @return the single check digit character
	 */
	public static char upsModulo10Checksum(String input)
	{
		// Mapping: A=2, B=3, …, H=9, I=0, J=1, K=2, …, R=9, S=0, T=1, …, Z=7
		int sum = 0;
		for (int i = 0; i < input.length(); i++)
		{
			int a = charValue(input.charAt(i));
			sum += (i % 2 == 0) ? a : a * 2;
		}
		int checkDigit = (10 - (sum % 10)) % 10;
		return Character.forDigit(checkDigit, 10);
	}

	private static int charValue(char c)
	{
		if (c >= '0' && c <= '9') return c - '0';
		c = Character.toUpperCase(c);
		if (c >= 'A' && c <= 'Z') return ((c - 'A') + 2) % 10;
		return 0;
	}
}
