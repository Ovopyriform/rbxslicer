package org.rbxslicer.printer.protocol.packet.rx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.exceptions.InvalidCommandByteException;
import org.rbxslicer.printer.protocol.exceptions.UnableToGenerateRoboxPacketException;
import org.rbxslicer.printer.protocol.exceptions.UnknownPacketTypeException;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;

class FirmwareResponseTest
{
	/**
	 * Build a canned FIRMWARE_RESPONSE (0xE4) byte buffer matching the wire format:
	 * 1 command byte (0xE4) + 8 ASCII revision bytes, e.g. "D768    " (space-padded).
	 */
	private static byte[] buildFirmwareBuffer(String revision)
	{
		// Pad/truncate to exactly 8 bytes
		String padded = String.format("%-8s", revision);
		byte[] buf = new byte[9];
		buf[0] = (byte) 0xE4;
		byte[] revBytes = padded.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		System.arraycopy(revBytes, 0, buf, 1, 8);
		return buf;
	}

	@Test
	void parsesRevisionStringAndFloat() throws Exception
	{
		byte[] buf = buildFirmwareBuffer("D768    ");

		RoboxRxPacket packet = RoboxRxPacketFactory.createPacket(buf, -1f);

		assertThat(packet).isInstanceOf(FirmwareResponse.class);
		FirmwareResponse fw = (FirmwareResponse) packet;

		assertThat(fw.getFirmwareRevisionString()).isEqualTo("D768");
		assertThat(fw.getFirmwareRevisionFloat()).isEqualTo(768.0f);
	}

	@Test
	void parsesAnotherRevision() throws Exception
	{
		byte[] buf = buildFirmwareBuffer("D699    ");

		FirmwareResponse fw = (FirmwareResponse) RoboxRxPacketFactory.createPacket(buf, -1f);

		assertThat(fw.getFirmwareRevisionString()).isEqualTo("D699");
		assertThat(fw.getFirmwareRevisionFloat()).isEqualTo(699.0f);
	}

	@Test
	void rejectsResponseByteWithMSBClear()
	{
		// Build a buffer where byte 0 has MSB clear (invalid for RX)
		byte[] buf = new byte[9];
		buf[0] = 0x64; // MSB clear

		assertThatThrownBy(() -> RoboxRxPacketFactory.createPacket(buf, -1f))
				.isInstanceOf(InvalidCommandByteException.class);
	}

	@Test
	void rejectsUnknownCommandByte()
	{
		// 0xFF has MSB set but is not a known RX type
		byte[] buf = new byte[9];
		buf[0] = (byte) 0xFF;

		assertThatThrownBy(() -> RoboxRxPacketFactory.createPacket(buf, -1f))
				.isInstanceOf(UnknownPacketTypeException.class);
	}
}
