package org.rbxslicer.printer.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.protocol.exceptions.LowLevelInterfaceException;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareResponse;
import org.rbxslicer.printer.protocol.packet.rx.GCodeDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ListFilesResponseImpl;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;

/**
 * Verifies {@link RoboxSerialExchange} against a mocked {@link SerialPortManager} — proves the
 * exchange reassembles length-prefixed RX frames the way {@link GCodeDataResponse} and
 * {@link ListFilesResponseImpl} expect (length field kept in the buffer, and for
 * {@code LIST_FILES_RESPONSE} the decoded length is a count of 16-byte IDs, not a byte count).
 */
@ExtendWith(MockitoExtension.class)
class RoboxSerialExchangeTest
{
	@Mock private SerialPortManager portManager;

	private RoboxSerialExchange exchange()
	{
		return new RoboxSerialExchange(portManager);
	}

	@Test
	void exchange_gcodeResponse_decodesFullText() throws Exception
	{
		// Length deliberately != the 4-byte length-field size, so the mock's readSerialPort(4)
		// stub (for the length field) can't collide with readSerialPort(gcode.length()).
		String gcode = "Hello, Robox!\r\n";
		String lengthHex = String.format("%04X", gcode.length());

		when(portManager.readSerialPort(1)).thenReturn(new byte[] { (byte) 0xE7 });
		when(portManager.readSerialPort(4)).thenReturn(lengthHex.getBytes(StandardCharsets.US_ASCII));
		when(portManager.readSerialPort(gcode.length())).thenReturn(gcode.getBytes(StandardCharsets.US_ASCII));
		when(portManager.readAllDataOnBuffer()).thenReturn(new byte[0]);

		RoboxTxPacket tx = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.EXECUTE_GCODE);
		RoboxRxPacket rx = exchange().exchange(tx, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);

		assertThat(rx).isInstanceOf(GCodeDataResponse.class);
		assertThat(((GCodeDataResponse) rx).getGCodeResponse()).isEqualTo(gcode);
	}

	@Test
	void exchange_listFilesResponse_readsCountAsNumberOfIdsNotBytes() throws Exception
	{
		String id1 = "AAAAAAAAAAAAAAAA"; // 16 chars
		String id2 = "BBBBBBBBBBBBBBBB";
		String countHex = String.format("%02X", 2);

		when(portManager.readSerialPort(1)).thenReturn(new byte[] { (byte) 0xE0 });
		when(portManager.readSerialPort(2)).thenReturn(countHex.getBytes(StandardCharsets.US_ASCII));
		// 2 IDs * 16 bytes/ID = 32 bytes — proves the exchange multiplies by lengthUnitBytes
		// rather than reading the raw decoded count (which would under-read the port).
		when(portManager.readSerialPort(32)).thenReturn((id1 + id2).getBytes(StandardCharsets.US_ASCII));
		when(portManager.readAllDataOnBuffer()).thenReturn(new byte[0]);

		RoboxTxPacket tx = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.LIST_FILES);
		RoboxRxPacket rx = exchange().exchange(tx, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);

		assertThat(rx).isInstanceOf(ListFilesResponseImpl.class);
		assertThat(((ListFilesResponseImpl) rx).getPrintJobIDs()).containsExactly(id1, id2);
	}

	@Test
	void exchange_fixedLengthResponse_stillDecodes() throws Exception
	{
		// Regression guard: the fixed-length branch (no length field) must be unaffected by the
		// length-prefixed reassembly fix.
		when(portManager.readSerialPort(1)).thenReturn(new byte[] { (byte) 0xE4 });
		when(portManager.readSerialPort(8)).thenReturn("D768    ".getBytes(StandardCharsets.US_ASCII));
		when(portManager.readAllDataOnBuffer()).thenReturn(new byte[0]);

		RoboxTxPacket tx = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.QUERY_FIRMWARE_VERSION);
		RoboxRxPacket rx = exchange().exchange(tx, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);

		assertThat(rx).isInstanceOf(FirmwareResponse.class);
		assertThat(((FirmwareResponse) rx).getFirmwareRevisionString()).isEqualTo("D768");
	}

	@Test
	void exchange_readTimeout_propagatesAsLowLevelInterfaceException() throws Exception
	{
		when(portManager.readSerialPort(1))
				.thenThrow(new LowLevelInterfaceException("did not respond in time"));

		RoboxTxPacket tx = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.QUERY_FIRMWARE_VERSION);

		assertThatThrownBy(() -> exchange().exchange(tx, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION))
				.isInstanceOf(LowLevelInterfaceException.class);
	}
}
