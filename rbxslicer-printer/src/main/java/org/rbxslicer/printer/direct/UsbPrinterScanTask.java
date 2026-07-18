package org.rbxslicer.printer.direct;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareResponse;
import org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.QueryFirmwareVersion;
import org.rbxslicer.printer.protocol.packet.tx.ReadPrinterID;

import com.fazecast.jSerialComm.SerialPort;

import javafx.concurrent.Task;

/**
 * JavaFX {@link Task} that performs one USB printer scan tick for {@link UsbPrinterMonitor}.
 *
 * <p>Created by {@link UsbPrinterMonitor#createTask()}; do not instantiate directly.
 * Runs on a background thread managed by the service.
 *
 * <p>Scan algorithm:
 * <ol>
 *   <li>Enumerate serial ports via JSerialComm, filtering by Robox VID/PID — <em>no port I/O</em>.</li>
 *   <li>Diff the current port set against the supplied cache:
 *     <ul>
 *       <li>Ports already in cache → return cached result, no serial handshake.</li>
 *       <li>Ports gone from enumeration → evict from cache.</li>
 *       <li>New ports → open at 115200 baud, run firmware + ID handshake, add to cache.</li>
 *     </ul>
 *   </li>
 *   <li>Any failure on a new port (timeout, wrong response, open error) skips that port.</li>
 *   <li>Always close each newly-probed port in a {@code finally} block.</li>
 * </ol>
 */
class UsbPrinterScanTask extends Task<List<DiscoveredPrinter>>
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final int BAUD_RATE = 115200;

	/** Shared cache from {@link UsbPrinterMonitor}. Mutated on this background thread; safe via ConcurrentHashMap. */
	private final Map<String, DiscoveredPrinter> cache;

	UsbPrinterScanTask(Map<String, DiscoveredPrinter> cache)
	{
		this.cache = cache;
	}

	@Override
	protected List<DiscoveredPrinter> call()
	{
		SerialPort[] candidates = findRoboxPorts();
		LOGGER.debug("USB scan: {} Robox candidate port(s)", candidates.length);

		// Build the set of currently-present port paths for eviction detection.
		Set<String> presentPaths = new HashSet<>();
		for (SerialPort port : candidates)
			presentPaths.add(port.getSystemPortPath());

		// Evict ports that have disappeared.
		cache.keySet().retainAll(presentPaths);

		// Handshake any new ports not already in the cache.
		int i = 0;
		for (SerialPort port : candidates)
		{
			if (isCancelled())
				break;

			String portPath = port.getSystemPortPath();
			i++;

			if (cache.containsKey(portPath))
				continue; // already known, skip serial I/O

			updateProgress(i, candidates.length);
			updateMessage("Probing " + portPath);
			LOGGER.debug("New port — probing: {}", portPath);

			probeAndCache(portPath);
		}

		updateProgress(candidates.length, candidates.length);

		List<DiscoveredPrinter> results = new ArrayList<>(cache.values());
		updateMessage("USB scan complete: " + results.size() + " printer(s)");
		LOGGER.debug("USB scan complete: {} printer(s)", results.size());
		return results;
	}

	/**
	 * Opens {@code portPath}, runs the Robox firmware + ID handshake, and if valid puts the
	 * result into {@link #cache}. Any error is logged and silently skipped.
	 */
	private void probeAndCache(String portPath)
	{
		SerialPortManager manager = new SerialPortManager(portPath);
		try
		{
			if (!manager.connect(BAUD_RATE))
			{
				LOGGER.warn("Could not open port {}", portPath);
				return;
			}

			RoboxSerialExchange exchange = new RoboxSerialExchange(manager);

			FirmwareResponse fwResponse = (FirmwareResponse) exchange.exchange(
					new QueryFirmwareVersion(),
					RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);

			float fwVersion = fwResponse.getFirmwareRevisionFloat();

			PrinterIDResponse idResponse = (PrinterIDResponse) exchange.exchange(
					new ReadPrinterID(), fwVersion);

			if (!idResponse.isValid())
			{
				LOGGER.warn("Port {} responded but printer ID failed validation: {}",
						portPath, idResponse.getAsFormattedString());
				return;
			}

			DiscoveredPrinter printer = new DiscoveredPrinter(
					"USB",
					portPath,
					"",
					idResponse.getModel(),
					idResponse.getEdition(),
					idResponse.getSerialNumber(),
					fwResponse.getFirmwareRevisionString(),
					idResponse.getPrinterFriendlyName(),
					idResponse.getColourHex());

			LOGGER.info("USB printer confirmed on {}: {}", portPath, printer);
			cache.put(portPath, printer);
		}
		catch (Exception ex)
		{
			LOGGER.debug("Port {} is not a Robox or handshake failed: {}", portPath, ex.getMessage());
		}
		finally
		{
			try { manager.disconnect(); }
			catch (Exception ignored) {}
		}
	}

	private static SerialPort[] findRoboxPorts()
	{
		SerialPort[] all = SerialPort.getCommPorts();
		List<SerialPort> robox = new ArrayList<>();
		for (SerialPort port : all)
		{
			if (port.getVendorID() == UsbPrinterMonitor.ROBOX_VID
					&& port.getProductID() == UsbPrinterMonitor.ROBOX_PID)
				robox.add(port);
		}
		return robox.toArray(new SerialPort[0]);
	}
}
