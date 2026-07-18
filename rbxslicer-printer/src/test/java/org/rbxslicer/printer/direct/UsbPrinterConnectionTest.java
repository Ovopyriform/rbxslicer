package org.rbxslicer.printer.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.protocol.exceptions.LowLevelInterfaceException;

/**
 * Unit tests for {@link UsbPrinterConnection}.
 *
 * <p>Uses a mock {@link SerialPortManager} to avoid real serial I/O.
 * The {@link RoboxSerialExchange} is also mocked indirectly through the port manager's
 * write/read interactions — but since the exchange is constructed internally, we stub the
 * port manager's byte-level methods to produce valid FIRMWARE_RESPONSE wire bytes.
 */
@ExtendWith(MockitoExtension.class)
class UsbPrinterConnectionTest
{
	private static final String PORT = "/dev/ttyACM0";

	@Mock private SerialPortManager portManager;

	private UsbPrinterConnection connection;

	@BeforeEach
	void setUp()
	{
		connection = new UsbPrinterConnection(portManager, PORT);
	}

	@Test
	void getType_returnsUsb()
	{
		assertThat(connection.getType()).isEqualTo(ConnectionType.USB);
	}

	@Test
	void open_connectFails_throwsPrinterConnectionException() throws Exception
	{
		when(portManager.connect(anyInt())).thenReturn(false);

		assertThatThrownBy(() -> connection.open())
				.isInstanceOf(PrinterConnectionException.class)
				.hasMessageContaining(PORT);

		verify(portManager, never()).writeAndWaitForData(any());
	}

	@Test
	void open_exchangeThrows_throwsPrinterConnectionException() throws Exception
	{
		when(portManager.connect(anyInt())).thenReturn(true);
		doThrow(new LowLevelInterfaceException("timeout"))
				.when(portManager).writeAndWaitForData(any());

		assertThatThrownBy(() -> connection.open())
				.isInstanceOf(PrinterConnectionException.class);
	}

	@Test
	void open_success_portStaysOpen() throws Exception
	{
		stubSuccessfulFirmwareExchange();

		connection.open();

		// Port should remain open — disconnect NOT called
		verify(portManager, never()).disconnect();
	}

	@Test
	void open_calledTwice_openCalledOnlyOnce() throws Exception
	{
		stubSuccessfulFirmwareExchange();
		connection.open();
		connection.open(); // second call — should be a no-op

		// connect() only called once
		verify(portManager, org.mockito.Mockito.times(1)).connect(anyInt());
	}

	@Test
	void close_disconnectsPort() throws Exception
	{
		connection.close();
		verify(portManager).disconnect();
	}

	@Test
	void close_disconnectThrows_swallows() throws Exception
	{
		doThrow(new LowLevelInterfaceException("already closed")).when(portManager).disconnect();
		// Should not throw
		connection.close();
	}

	@Test
	void isAlive_beforeOpen_returnsFalse()
	{
		assertThat(connection.isAlive()).isFalse();
	}

	@Test
	void isAlive_afterOpen_exchangeSucceeds_returnsTrue() throws Exception
	{
		stubSuccessfulFirmwareExchange();
		connection.open();

		// Stub a second firmware exchange for isAlive()
		stubFirmwareResponse();

		assertThat(connection.isAlive()).isTrue();
	}

	@Test
	void isAlive_exchangeThrows_returnsFalse() throws Exception
	{
		stubSuccessfulFirmwareExchange();
		connection.open();

		// Next exchange fails
		doThrow(new LowLevelInterfaceException("timeout"))
				.when(portManager).writeAndWaitForData(any());

		assertThat(connection.isAlive()).isFalse();
	}

	// -------------------------------------------------------------------------
	// Wire-byte helpers — build valid FIRMWARE_RESPONSE (0xE4 + 8 ASCII bytes)
	// -------------------------------------------------------------------------

	/**
	 * Stubs the port manager to simulate one successful QueryFirmwareVersion exchange.
	 * This is used for {@link UsbPrinterConnection#open()}.
	 */
	private void stubSuccessfulFirmwareExchange() throws Exception
	{
		when(portManager.connect(anyInt())).thenReturn(true);
		stubFirmwareResponse();
	}

	/**
	 * Stubs port manager read() calls to return valid FIRMWARE_RESPONSE wire bytes.
	 * The exchange reads:
	 *   1 byte: command byte (0xE4)
	 *   8 bytes: revision string "D768    "
	 *   then drains leftover (returns empty)
	 */
	private void stubFirmwareResponse() throws Exception
	{
		// Command byte
		when(portManager.readSerialPort(1)).thenReturn(new byte[]{(byte) 0xE4});
		// Payload: 8-byte ASCII revision (FirmwareResponse is fixed-length, packetLength=9, so payload=8)
		when(portManager.readSerialPort(8)).thenReturn("D768    ".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
		when(portManager.readAllDataOnBuffer()).thenReturn(new byte[0]);
	}
}
