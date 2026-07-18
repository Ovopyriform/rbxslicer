package org.rbxslicer.printer.protocol.packet.rx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.exceptions.InvalidCommandByteException;
import org.rbxslicer.printer.protocol.exceptions.UnknownPacketTypeException;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.DebugDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareError;
import org.rbxslicer.printer.protocol.packet.rx.GCodeDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.HoursCounterResponse;
import org.rbxslicer.printer.protocol.packet.rx.ListFilesResponseImpl;
import org.rbxslicer.printer.protocol.packet.rx.NullPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.rx.RxPacketTypeEnum;
import org.rbxslicer.printer.protocol.packet.rx.SendFile;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;

/**
 * Verifies that {@link RoboxRxPacketFactory} parses common response types correctly.
 */
class RoboxRxPacketFactoryTest
{
	// ── template (empty) creation ────────────────────────────────────────────

	@Test
	void createTemplate_ackWithErrors()
	{
		RoboxRxPacket packet = RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.ACK_WITH_ERRORS);
		assertThat(packet).isInstanceOf(AckResponse.class);
	}

	@Test
	void createTemplate_gcodeResponse()
	{
		RoboxRxPacket packet = RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.GCODE_RESPONSE);
		assertThat(packet).isInstanceOf(GCodeDataResponse.class);
	}

	@Test
	void createTemplate_listFilesResponse()
	{
		RoboxRxPacket packet = RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.LIST_FILES_RESPONSE);
		assertThat(packet).isInstanceOf(ListFilesResponseImpl.class);
	}

	@Test
	void createTemplate_sendFile()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.SEND_FILE)).isInstanceOf(SendFile.class);
	}

	@Test
	void createTemplate_hoursCounter()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.HOURS_COUNTER)).isInstanceOf(HoursCounterResponse.class);
	}

	@Test
	void createTemplate_debugData()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.DEBUG_DATA)).isInstanceOf(DebugDataResponse.class);
	}

	@Test
	void createTemplate_nullPacket()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.NULL_PACKET)).isInstanceOf(NullPacket.class);
	}

	// ── AckResponse parse ────────────────────────────────────────────────────

	/**
	 * Build a minimal 33-byte AckResponse payload (firmware < 741): command byte 0xE3,
	 * followed by 32 error bytes, all clear.
	 */
	@Test
	void parseAckResponse_noErrors() throws Exception
	{
		byte[] data = new byte[33];
		data[0] = (byte) 0xE3; // ACK_WITH_ERRORS command byte

		RoboxRxPacket packet = RoboxRxPacketFactory.createPacket(data, 700f);
		assertThat(packet).isInstanceOf(AckResponse.class);

		AckResponse ack = (AckResponse) packet;
		assertThat(ack.isError()).isFalse();
		assertThat(ack.getFirmwareErrors()).isEmpty();
	}

	/**
	 * Set bit 0 of byte[1] → bytePosition 0 → SD_CARD error.
	 */
	@Test
	void parseAckResponse_sdCardError() throws Exception
	{
		byte[] data = new byte[33];
		data[0] = (byte) 0xE3;
		data[1] = 0x01; // bit 0 set → SD_CARD (bytePosition 0)

		AckResponse ack = (AckResponse) RoboxRxPacketFactory.createPacket(data, 700f);
		assertThat(ack.isError()).isTrue();
		assertThat(ack.getFirmwareErrors()).contains(FirmwareError.SD_CARD);
	}

	// ── GCodeDataResponse parse ───────────────────────────────────────────────

	/**
	 * GCode response: [0xE7][4-char hex length]["OK\r\n"]
	 */
	@Test
	void parseGCodeDataResponse_simple() throws Exception
	{
		String gcode = "OK\r\n";
		String lengthHex = String.format("%04X", gcode.length());
		byte[] payload = (lengthHex + gcode).getBytes(StandardCharsets.US_ASCII);

		byte[] data = new byte[1 + payload.length];
		data[0] = (byte) 0xE7;
		System.arraycopy(payload, 0, data, 1, payload.length);

		GCodeDataResponse response = (GCodeDataResponse) RoboxRxPacketFactory.createPacket(data, -1f);
		assertThat(response.getGCodeResponse()).isEqualTo(gcode);
	}

	// ── ListFilesResponse parse ───────────────────────────────────────────────

	/**
	 * LIST_FILES_RESPONSE with 2 jobs: [0xE0][2-byte hex count]["AAAAAAAAAAAAAAAA"]["BBBBBBBBBBBBBBBB"]
	 */
	@Test
	void parseListFilesResponse_twoJobs() throws Exception
	{
		String id1 = "AAAAAAAAAAAAAAAA"; // 16 chars
		String id2 = "BBBBBBBBBBBBBBBB";
		byte[] data = (String.format("%02X", 2) + id1 + id2).getBytes(StandardCharsets.US_ASCII);

		byte[] buf = new byte[1 + data.length];
		buf[0] = (byte) 0xE0;
		System.arraycopy(data, 0, buf, 1, data.length);

		ListFilesResponseImpl response = (ListFilesResponseImpl) RoboxRxPacketFactory.createPacket(buf, -1f);
		assertThat(response.getPrintJobIDs()).containsExactly(id1, id2);
	}

	@Test
	void parseListFilesResponse_empty() throws Exception
	{
		byte[] buf = new byte[3];
		buf[0] = (byte) 0xE0;
		buf[1] = '0';
		buf[2] = '0';

		ListFilesResponseImpl response = (ListFilesResponseImpl) RoboxRxPacketFactory.createPacket(buf, -1f);
		assertThat(response.getPrintJobIDs()).isEmpty();
	}

	// ── error conditions ─────────────────────────────────────────────────────

	@Test
	void invalidCommandByte_throwsInvalidCommandByteException()
	{
		byte[] data = { 0x01 }; // MSB clear
		assertThatThrownBy(() -> RoboxRxPacketFactory.createPacket(data))
				.isInstanceOf(InvalidCommandByteException.class);
	}

	@Test
	void unknownCommandByte_throwsUnknownPacketTypeException()
	{
		byte[] data = { (byte) 0xFF }; // MSB set but not in enum
		assertThatThrownBy(() -> RoboxRxPacketFactory.createPacket(data))
				.isInstanceOf(UnknownPacketTypeException.class);
	}

	@Test
	void statusResponse_factoryReturnsStatusResponse() throws Exception
	{
		// STATUS_RESPONSE = 0xE1; minimal buffer (300 bytes, mostly zeros) — should parse without exception
		byte[] data = new byte[300];
		data[0] = (byte) 0xE1;
		// Fill required ASCII fields with '0' so integer parses succeed
		for (int i = 1; i < data.length; i++)
			data[i] = '0';
		RoboxRxPacket packet = RoboxRxPacketFactory.createPacket(data, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);
		assertThat(packet).isInstanceOf(StatusResponse.class);
	}

	/**
	 * Same all-{@code '0'} fixture as {@link #statusResponse_factoryReturnsStatusResponse}, but
	 * verifies actual field decoding rather than just the concrete type — the prior test would
	 * pass even if every field parse silently fell back to its default via the caught
	 * {@code ParseException}.
	 */
	@Test
	void statusResponse_zeroFilledBuffer_decodesExpectedFields() throws Exception
	{
		byte[] data = new byte[300];
		data[0] = (byte) 0xE1;
		for (int i = 1; i < data.length; i++)
			data[i] = '0';

		StatusResponse status = (StatusResponse) RoboxRxPacketFactory.createPacket(
				data, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);

		assertThat(status.isDataIsValid()).isTrue();
		assertThat(status.getRunningPrintJobID()).isEqualTo("0000000000000000");
		assertThat(status.getPrintJobLineNumber()).isZero();
		assertThat(status.getPauseStatus()).isEqualTo(PauseStatus.NOT_PAUSED);
		assertThat(status.getBusyStatus()).isEqualTo(BusyStatus.NOT_BUSY);
		assertThat(status.isxSwitchStatus()).isFalse();
		// reelButtonPressed is active-low on the wire — a clear bit means the button IS pressed.
		assertThat(status.isReelButtonPressed()).isTrue();
		assertThat(status.getNozzle0HeaterMode()).isEqualTo(HeaterMode.OFF);
		assertThat(status.getNozzle0Temperature()).isZero();
		assertThat(status.getBedTemperature()).isZero();
		assertThat(status.getHeadEEPROMState()).isEqualTo(EEPROMState.NOT_PRESENT);
		assertThat(status.isDualReelAdaptorPresent()).isFalse();
		assertThat(status.issdCardPresent()).isFalse();
		assertThat(status.getHeadXPosition()).isZero();
	}

	// ── createNullPacket ──────────────────────────────────────────────────────

	@Test
	void createNullPacket_returnsNullPacket()
	{
		assertThat(RoboxRxPacketFactory.createNullPacket()).isInstanceOf(NullPacket.class);
	}

	// ── reports added to reach parity with Robox-Firmware/src/command.h ─────────

	@Test
	void createTemplate_sdCardState()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.SD_CARD_STATE)).isInstanceOf(SDCardStateResponse.class);
	}

	@Test
	void createTemplate_memoryRW()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.MEMORY_RW)).isInstanceOf(MemoryRWResponse.class);
	}

	@Test
	void createTemplate_bensInfo()
	{
		assertThat(RoboxRxPacketFactory.createPacket(RxPacketTypeEnum.BENS_INFO)).isInstanceOf(BensInfoResponse.class);
	}

	@Test
	void parseSDCardStateResponse_cardPresent() throws Exception
	{
		byte[] data = { (byte) 0xEB, '0' }; // '0' = present

		SDCardStateResponse response = (SDCardStateResponse) RoboxRxPacketFactory.createPacket(data, -1f);
		assertThat(response.isCardPresent()).isTrue();
	}

	@Test
	void parseSDCardStateResponse_cardAbsent() throws Exception
	{
		byte[] data = { (byte) 0xEB, '1' }; // '1' = absent

		SDCardStateResponse response = (SDCardStateResponse) RoboxRxPacketFactory.createPacket(data, -1f);
		assertThat(response.isCardPresent()).isFalse();
	}

	@Test
	void parseMemoryRWResponse_decodes128Bytes() throws Exception
	{
		String hex = "AB".repeat(128); // 256 hex chars = 128 bytes
		byte[] payload = hex.getBytes(StandardCharsets.US_ASCII);
		byte[] data = new byte[1 + payload.length];
		data[0] = (byte) 0xF0;
		System.arraycopy(payload, 0, data, 1, payload.length);

		MemoryRWResponse response = (MemoryRWResponse) RoboxRxPacketFactory.createPacket(data, -1f);
		assertThat(response.getDataHex()).isEqualTo(hex);
		assertThat(response.getDataHex()).hasSize(256);
	}
}
