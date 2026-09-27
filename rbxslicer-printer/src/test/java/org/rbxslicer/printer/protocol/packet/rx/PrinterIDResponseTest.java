package org.rbxslicer.printer.protocol.packet.rx;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.domain.PrinterIDDataStructure;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;

class PrinterIDResponseTest
{
	/**
	 * Build a 257-byte PRINTER_ID_RESPONSE buffer.
	 * Layout: 0xE5 + 256 payload bytes matching PrinterIDDataStructure offsets.
	 */
	private static byte[] buildPrinterIDBuffer(
			String model,        // 5 bytes
			String edition,      // 2 bytes
			String week,         // 2 bytes
			String year,         // 2 bytes
			String po,           // 7 bytes
			String serial,       // 4 bytes
			String checkByte,    // 1 byte
			String electronics,  // 1 byte
			String friendlyName, // 100 bytes (base64-encoded or plain)
			String colourHex)    // 6 bytes
	{
		byte[] buf = new byte[257];
		buf[0] = (byte) 0xE5;

		int offset = 1;
		offset = writeField(buf, offset, model, PrinterIDDataStructure.modelBytes);
		offset = writeField(buf, offset, edition, PrinterIDDataStructure.editionBytes);
		offset = writeField(buf, offset, week, PrinterIDDataStructure.weekOfManufactureBytes);
		offset = writeField(buf, offset, year, PrinterIDDataStructure.yearOfManufactureBytes);
		offset = writeField(buf, offset, po, PrinterIDDataStructure.poNumberBytes);
		offset = writeField(buf, offset, serial, PrinterIDDataStructure.serialNumberBytes);
		offset = writeField(buf, offset, checkByte, PrinterIDDataStructure.checkByteBytes);
		offset = writeField(buf, offset, electronics, PrinterIDDataStructure.electronicsVersionBytes);
		offset += PrinterIDDataStructure.firstPadBytes; // skip pad
		offset = writeField(buf, offset, friendlyName, PrinterIDDataStructure.printerFriendlyNameBytes);
		offset += PrinterIDDataStructure.secondPadBytes; // skip pad
		writeField(buf, offset, colourHex, PrinterIDDataStructure.colourBytes);

		return buf;
	}

	private static int writeField(byte[] buf, int offset, String value, int fieldLen)
	{
		byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
		int len = Math.min(bytes.length, fieldLen);
		System.arraycopy(bytes, 0, buf, offset, len);
		return offset + fieldLen;
	}

	@Test
	void parsesAllFields() throws Exception
	{
		String friendlyEncoded = Base64.getMimeEncoder()
				.encodeToString("My Robox".getBytes(StandardCharsets.UTF_8));

		byte[] buf = buildPrinterIDBuffer(
				"RBX01", "sm", "14", "26", "RBX    ", "0001", "C", "1",
				friendlyEncoded, "FF8800");

		PrinterIDResponse id = (PrinterIDResponse) RoboxRxPacketFactory.createPacket(buf, -1f);

		assertThat(id.getModel()).isEqualTo("RBX01");
		assertThat(id.getEdition()).isEqualTo("sm");
		assertThat(id.getWeekOfManufacture()).isEqualTo("14");
		assertThat(id.getYearOfManufacture()).isEqualTo("26");
		assertThat(id.getPoNumber()).isEqualTo("RBX");
		assertThat(id.getSerialNumber()).isEqualTo("0001");
		assertThat(id.getCheckByte()).isEqualTo("C");
		assertThat(id.getPrinterFriendlyName()).isEqualTo("My Robox");
		assertThat(id.getColourHex()).isEqualTo("FF8800");
	}

	@Test
	void isValidChecksumCorrect() throws Exception
	{
		// Compute the expected check digit for this ID
		String model = "RBX01", edition = "sm", week = "14", year = "26", po = "RBX    ", serial = "0001";
		String toChecksum = (model + edition + week + year + po + serial).replace("-", "").replace(" ", "");
		char checkDigit = PrinterIDResponse.upsModulo10Checksum(toChecksum);

		byte[] buf = buildPrinterIDBuffer(
				model, edition, week, year, po, serial,
				String.valueOf(checkDigit), "1", "test", "000000");

		PrinterIDResponse id = (PrinterIDResponse) RoboxRxPacketFactory.createPacket(buf, -1f);

		assertThat(id.isValid()).isTrue();
	}

	@Test
	void isValidFailsForWrongCheckByte() throws Exception
	{
		byte[] buf = buildPrinterIDBuffer(
				"RBX01", "sm", "14", "26", "RBX    ", "0001",
				"X", // deliberately wrong check byte
				"1", "test", "000000");

		PrinterIDResponse id = (PrinterIDResponse) RoboxRxPacketFactory.createPacket(buf, -1f);

		assertThat(id.isValid()).isFalse();
	}

	@Test
	void decodesPlainTextFriendlyName() throws Exception
	{
		// Pre-1.000.08 printers used unencoded plain text names
		byte[] buf = buildPrinterIDBuffer(
				"RBX01", "sm", "14", "26", "RBX    ", "0001", "C", "1",
				"PlainName", "FF8800");

		PrinterIDResponse id = (PrinterIDResponse) RoboxRxPacketFactory.createPacket(buf, -1f);

		assertThat(id.getPrinterFriendlyName()).isEqualTo("PlainName");
	}

	@Test
	void networkPathDecodesPrinterColourField() throws Exception
	{
		// Root's own PrinterIDResponse serialises colour as "printerColour" in JavaFX
		// Color#toString() format ("0x" + RRGGBBAA lowercase, alpha included) — confirmed against
		// a real Root server's raw JSON response (see git history / PR discussion for the capture).
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"model\":\"RBX01\",\"edition\":\"sm\","
				+ "\"weekOfManufacture\":\"14\",\"yearOfManufacture\":\"26\","
				+ "\"poNumber\":\"RBX\",\"serialNumber\":\"0001\",\"checkByte\":\"C\","
				+ "\"electronicsVersion\":\"1\",\"printerFriendlyName\":\"My Robox\","
				+ "\"printerColour\":\"0xff8800ff\"}";

		CeltechCommandCodec codec = new CeltechCommandCodec();
		PrinterIDResponse id = (PrinterIDResponse) codec.decode(json);

		assertThat(id.getModel()).isEqualTo("RBX01");
		assertThat(id.getColourHex()).isEqualTo("FF8800");
	}

	@Test
	void networkPathMissingPrinterColourDefaultsToBlank() throws Exception
	{
		// Defensive: older/different Root firmware may not send printerColour at all.
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"model\":\"RBX01\",\"edition\":\"sm\","
				+ "\"weekOfManufacture\":\"14\",\"yearOfManufacture\":\"26\","
				+ "\"poNumber\":\"RBX\",\"serialNumber\":\"0001\",\"checkByte\":\"C\","
				+ "\"electronicsVersion\":\"1\",\"printerFriendlyName\":\"My Robox\"}";

		CeltechCommandCodec codec = new CeltechCommandCodec();
		PrinterIDResponse id = (PrinterIDResponse) codec.decode(json);

		assertThat(id.getModel()).isEqualTo("RBX01");
		assertThat(id.getColourHex()).isEmpty();
	}

	@Test
	void networkPathDecodesRealRootCapture() throws Exception
	{
		// Byte-for-byte capture from a real Root server (RoboxPro, serverVersion 4.02.00)
		// responding to READ_PRINTER_ID — pins the actual on-the-wire JSON shape, including the
		// right-justified friendly-name padding (NUL before ID fields, spaces around the base64
		// name) that the offset investigation turned up.
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"packetType\":\"PRINTER_ID_RESPONSE\","
				+ "\"messagePayload\":\"RBX10SK44291103131000322"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "                                                                                        "
				+ "Um9ib3hQcm8="
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "\\u0000\\u0000\\u0000\\u0000\\u0000\\u0000"
				+ "0000FF\","
				+ "\"sequenceNumber\":-1,\"includeSequenceNumber\":false,\"includeCharsOfDataInOutput\":false,"
				+ "\"model\":\"RBX10\",\"edition\":\"SK\",\"weekOfManufacture\":\"44\",\"yearOfManufacture\":\"29\","
				+ "\"poNumber\":\"1103131\",\"serialNumber\":\"0003\",\"checkByte\":\"2\",\"electronicsVersion\":\"2\","
				+ "\"printerFriendlyName\":\"RoboxPro\",\"printerColour\":\"0x0000ffff\"}";

		CeltechCommandCodec codec = new CeltechCommandCodec();
		PrinterIDResponse id = (PrinterIDResponse) codec.decode(json);

		assertThat(id.getModel()).isEqualTo("RBX10");
		assertThat(id.getPrinterFriendlyName()).isEqualTo("RoboxPro");
		assertThat(id.getColourHex()).isEqualTo("0000FF");
	}
}
