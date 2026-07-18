package org.rbxslicer.printer.direct;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.IPrinterConnection;
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.QueryFirmwareVersion;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

/**
 * Live serial connection to a USB-attached Robox printer.
 *
 * <p>Opens the serial port at 115200 baud and keeps it open for the session lifetime.
 * A firmware query is used to confirm the device speaks Robox on {@link #open()} and
 * as the liveness probe in {@link #isAlive()}.
 *
 * <p><b>Port contention note:</b> {@link UsbPrinterMonitor} skips VID/PID ports already in its
 * cache, so a port held open by this connection will not be re-probed by the monitor.
 * On unplug the monitor evicts the port and {@link org.rbxslicer.printer.manager.PrinterManager}
 * closes the (dead) port before the monitor can attempt re-discovery.
 *
 * <p><b>Threading:</b> {@code open()} and {@code isAlive()} perform blocking serial I/O —
 * run them on a worker thread, never the JavaFX Application Thread.
 *
 * <p><b>Concurrency:</b> {@code open()}, {@code isAlive()}, and {@code send()} each perform a
 * request/response exchange over the same serial port. They are mutually exclusive (guarded by
 * {@link #ioLock}) so a heartbeat {@code isAlive()} tick can never interleave its bytes with a
 * concurrent {@code send()} on the same connection.
 */
public class UsbPrinterConnection implements IPrinterConnection
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final int BAUD_RATE = 115200;

	private final SerialPortManager portManager;
	private final String portPath;

	/** Serializes serial exchanges on this connection — see class-level Concurrency note. */
	private final Object ioLock = new Object();

	/** Firmware version learned on {@link #open()}; used for subsequent exchanges. */
	private volatile float firmwareVersion = RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION;

	/** {@code true} between a successful {@link #open()} and the next {@link #close()}. */
	private volatile boolean open = false;

	/**
	 * @param portManager serial port wrapper — injected for testability; must not be connected yet
	 * @param portPath    system port path, e.g. {@code /dev/ttyACM0} or {@code COM3}
	 */
	public UsbPrinterConnection(SerialPortManager portManager, String portPath)
	{
		this.portManager = portManager;
		this.portPath = portPath;
	}

	/**
	 * Opens the serial port and runs a firmware query to confirm Robox presence.
	 * Leaves the port open on success. Closes it on any failure.
	 *
	 * @throws PrinterConnectionException if the port cannot be opened or the device does not
	 *                                    respond as a Robox printer
	 */
	@Override
	public void open() throws PrinterConnectionException
	{
		if (open)
			return;

		LOGGER.info("Opening USB connection on {}", portPath);
		synchronized (ioLock)
		{
			try
			{
				if (!portManager.connect(BAUD_RATE))
					throw new PrinterConnectionException("Could not open serial port " + portPath);

				RoboxSerialExchange exchange = new RoboxSerialExchange(portManager);
				FirmwareResponse fw = (FirmwareResponse) exchange.exchange(
						new QueryFirmwareVersion(), RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);

				this.firmwareVersion = fw.getFirmwareRevisionFloat();
				this.open = true;
				LOGGER.info("USB connection established on {} (firmware {})", portPath, fw.getFirmwareRevisionString());
			}
			catch (PrinterConnectionException ex)
			{
				safeDisconnect();
				throw ex;
			}
			catch (Exception ex)
			{
				safeDisconnect();
				throw new PrinterConnectionException(
						"Robox handshake failed on " + portPath + ": " + ex.getMessage(), ex);
			}
		}
	}

	/**
	 * Closes the serial port. Safe to call if already closed or never opened.
	 */
	@Override
	public void close()
	{
		open = false;
		synchronized (ioLock)
		{
			safeDisconnect();
		}
		LOGGER.info("USB connection closed on {}", portPath);
	}

	/**
	 * Sends a firmware query on the open port to confirm the printer is still responsive.
	 *
	 * @return {@code true} if the printer replied; {@code false} on any failure
	 */
	@Override
	public boolean isAlive()
	{
		if (!open)
			return false;

		synchronized (ioLock)
		{
			try
			{
				RoboxSerialExchange exchange = new RoboxSerialExchange(portManager);
				exchange.exchange(new QueryFirmwareVersion(), firmwareVersion);
				return true;
			}
			catch (Exception ex)
			{
				LOGGER.debug("isAlive check failed on {}: {}", portPath, ex.getMessage());
				return false;
			}
		}
	}

	/**
	 * Sends a command to the printer over the open serial port and returns the parsed response.
	 *
	 * @param command the TX packet to send
	 * @return the printer's parsed RX response packet
	 * @throws PrinterConnectionException if the port is not open, I/O fails, or the response
	 *                                    is invalid
	 */
	@Override
	public RoboxRxPacket send(RoboxTxPacket command) throws PrinterConnectionException
	{
		if (!open)
			throw new PrinterConnectionException(
					"Cannot send command on " + portPath + " — connection not open");

		synchronized (ioLock)
		{
			try
			{
				RoboxSerialExchange exchange = new RoboxSerialExchange(portManager);
				return exchange.exchange(command, firmwareVersion);
			}
			catch (Exception ex)
			{
				throw new PrinterConnectionException(
						"Command " + command.getPacketType() + " failed on " + portPath
								+ ": " + ex.getMessage(), ex);
			}
		}
	}

	@Override
	public ConnectionType getType()
	{
		return ConnectionType.USB;
	}

	private void safeDisconnect()
	{
		try
		{
			portManager.disconnect();
		}
		catch (Exception ex)
		{
			LOGGER.debug("Ignored exception on disconnect for {}: {}", portPath, ex.getMessage());
		}
	}
}
