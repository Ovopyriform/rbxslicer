package org.rbxslicer.printer.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.exceptions.LowLevelInterfaceException;

import com.fazecast.jSerialComm.SerialPort;

/**
 * Verifies {@link SerialPortManager#readSerialPort(int)} correctly accumulates partial reads and
 * surfaces a timeout/short-read as {@link LowLevelInterfaceException} instead of silently
 * returning a zero-padded buffer — jSerialComm's {@code readBytes} returns the count actually
 * read (which may be less than requested, or {@code 0}/{@code -1}) rather than throwing.
 */
class SerialPortManagerTest
{
	private static final String PORT = "/dev/ttyACM0";

	private SerialPortManager manager;
	private SerialPort mockPort;

	@BeforeEach
	void setUp()
	{
		manager = new SerialPortManager(PORT);
		mockPort = mock(SerialPort.class);
		manager.serialPort = mockPort; // package-visible, set directly to bypass real hardware
	}

	@Test
	void readSerialPort_singleFullRead_returnsBuffer() throws Exception
	{
		when(mockPort.readBytes(any(byte[].class), eq(4), eq(0))).thenAnswer(inv ->
		{
			byte[] buf = inv.getArgument(0);
			System.arraycopy(new byte[] { 1, 2, 3, 4 }, 0, buf, 0, 4);
			return 4;
		});

		byte[] result = manager.readSerialPort(4);

		assertThat(result).containsExactly(1, 2, 3, 4);
	}

	@Test
	void readSerialPort_partialReads_accumulateAcrossCalls() throws Exception
	{
		// First call returns 2 of 4 bytes; second call returns the remaining 2 at the offset.
		when(mockPort.readBytes(any(byte[].class), eq(4), eq(0))).thenAnswer(inv ->
		{
			byte[] buf = inv.getArgument(0);
			buf[0] = 1;
			buf[1] = 2;
			return 2;
		});
		when(mockPort.readBytes(any(byte[].class), eq(2), eq(2))).thenAnswer(inv ->
		{
			byte[] buf = inv.getArgument(0);
			buf[2] = 3;
			buf[3] = 4;
			return 2;
		});

		byte[] result = manager.readSerialPort(4);

		assertThat(result).containsExactly(1, 2, 3, 4);
	}

	@Test
	void readSerialPort_zeroByteRead_throwsLowLevelInterfaceException()
	{
		when(mockPort.readBytes(any(byte[].class), eq(4), eq(0))).thenReturn(0);

		assertThatThrownBy(() -> manager.readSerialPort(4))
				.isInstanceOf(LowLevelInterfaceException.class);
	}

	@Test
	void readSerialPort_errorReturn_throwsLowLevelInterfaceException()
	{
		when(mockPort.readBytes(any(byte[].class), eq(4), eq(0))).thenReturn(-1);

		assertThatThrownBy(() -> manager.readSerialPort(4))
				.isInstanceOf(LowLevelInterfaceException.class);
	}
}
