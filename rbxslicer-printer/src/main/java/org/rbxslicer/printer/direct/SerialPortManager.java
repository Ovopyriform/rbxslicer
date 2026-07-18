package org.rbxslicer.printer.direct;

import java.io.UnsupportedEncodingException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.protocol.exceptions.LowLevelInterfaceException;

import com.fazecast.jSerialComm.SerialPort;

/**
 * Thin wrapper over JSerialComm {@link SerialPort} for Robox serial I/O.
 *
 * Adapted from {@code celtech.roboxbase.comms.SerialPortManager}.
 * Opens a named port at 115200 baud, 8N1, no flow control,
 * 5000 ms semi-blocking read timeout.
 */
public class SerialPortManager
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Read timeout in ms — covers slow firmware versions per ROB-453. */
	private static final int READ_TIMEOUT_MS = 5000;

	private final String portPath;
	SerialPort serialPort; // package-visible for RoboxSerialExchange

	/**
	 * @param portPath system port path, e.g. {@code /dev/ttyACM0} or {@code COM3}
	 */
	public SerialPortManager(String portPath)
	{
		this.portPath = portPath;
	}

	/**
	 * Open the port at the specified baud rate with Robox-standard parameters
	 * (8 data bits, 1 stop bit, no parity, no flow control).
	 *
	 * @param baudrate baud rate — use 115200 for Robox
	 * @return true if the port opened and was configured successfully; false on any failure
	 *         to open or configure it (logged, not thrown)
	 */
	public boolean connect(int baudrate)
	{
		LOGGER.debug("Opening serial port: {}", portPath);
		serialPort = SerialPort.getCommPort(portPath);

		try
		{
			serialPort.openPort();
			serialPort.setComPortParameters(baudrate, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
			serialPort.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
			serialPort.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, READ_TIMEOUT_MS, 0);
			LOGGER.debug("Opened serial port: {}", portPath);
			return true;
		}
		catch (Exception ex)
		{
			LOGGER.error("Error opening serial port {}: {}", portPath, ex.getMessage());
			return false;
		}
	}

	/**
	 * Close the port. Safe to call even if already closed.
	 *
	 * @throws LowLevelInterfaceException if the port is not open
	 */
	public void disconnect() throws LowLevelInterfaceException
	{
		LOGGER.debug("Disconnecting port: {}", portPath);
		checkPortOpen();
		if (serialPort != null)
		{
			try
			{
				serialPort.closePort();
				LOGGER.debug("Disconnected port: {}", portPath);
			}
			catch (Exception ex)
			{
				LOGGER.error("Error closing serial port: {}", portPath);
			}
			serialPort = null;
		}
	}

	/**
	 * Write bytes to the port and verify all bytes were sent.
	 * The subsequent {@link #readSerialPort(int)} call blocks until data arrives
	 * (covered by the semi-blocking read timeout).
	 *
	 * @param data bytes to write
	 * @throws LowLevelInterfaceException if not all bytes were written
	 */
	public void writeAndWaitForData(byte[] data) throws LowLevelInterfaceException
	{
		checkPortOpen();
		int nWritten = serialPort.writeBytes(data, data.length);
		if (nWritten != data.length)
		{
			String portName = serialPort != null ? serialPort.getSystemPortName() : portPath;
			throw new LowLevelInterfaceException(portName + " write failure: sent " + nWritten + " of " + data.length + " bytes");
		}
	}

	/**
	 * Block until exactly {@code numBytes} bytes have been read.
	 *
	 * @param numBytes number of bytes to read
	 * @return the read bytes
	 * @throws LowLevelInterfaceException on read error or timeout
	 */
	public byte[] readSerialPort(int numBytes) throws LowLevelInterfaceException
	{
		checkPortOpen();
		byte[] buffer = new byte[numBytes];
		int totalRead = 0;
		while (totalRead < numBytes)
		{
			int n;
			try
			{
				n = serialPort.readBytes(buffer, numBytes - totalRead, totalRead);
			}
			catch (Exception ex)
			{
				throw new LowLevelInterfaceException(serialPort.getSystemPortName()
						+ " did not respond in time (timeout " + READ_TIMEOUT_MS + " ms)");
			}
			if (n <= 0)
			{
				throw new LowLevelInterfaceException(serialPort.getSystemPortName()
						+ " did not respond in time (read " + totalRead + " of " + numBytes
						+ " bytes, timeout " + READ_TIMEOUT_MS + " ms)");
			}
			totalRead += n;
		}
		return buffer;
	}

	/**
	 * Drain any bytes waiting in the RX buffer and return them.
	 * Used after reading a fixed-length response to discard any trailing bytes.
	 *
	 * @return leftover bytes (may be empty)
	 * @throws LowLevelInterfaceException on read error
	 */
	public byte[] readAllDataOnBuffer() throws LowLevelInterfaceException
	{
		checkPortOpen();
		int available = serialPort.bytesAvailable();
		if (available <= 0)
			return new byte[0];
		byte[] buffer = new byte[available];
		try
		{
			serialPort.readBytes(buffer, buffer.length);
		}
		catch (Exception ex)
		{
			throw new LowLevelInterfaceException("Error draining RX buffer: " + ex.getMessage());
		}
		return buffer;
	}

	/**
	 * Write an ASCII string to the port.
	 *
	 * @param string ASCII text to write
	 * @return true if all bytes were sent
	 * @throws LowLevelInterfaceException on encoding or write error
	 */
	public boolean writeASCIIString(String string) throws LowLevelInterfaceException
	{
		checkPortOpen();
		try
		{
			byte[] buffer = string.getBytes("US-ASCII");
			int nWritten = serialPort.writeBytes(buffer, buffer.length);
			return nWritten == buffer.length;
		}
		catch (UnsupportedEncodingException ex)
		{
			throw new LowLevelInterfaceException(portPath + " encoding error writing ASCII string");
		}
		catch (Exception ex)
		{
			throw new LowLevelInterfaceException(ex.getMessage());
		}
	}

	private void checkPortOpen() throws LowLevelInterfaceException
	{
		if (serialPort == null)
			throw new LowLevelInterfaceException(portPath + " serial port not open");
	}
}
