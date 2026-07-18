package org.rbxslicer.printer.direct;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * JavaFX {@link ScheduledService} that continuously monitors for USB-attached Robox printers.
 *
 * <p>Intended to run for the lifetime of the application — start it once at launch, cancel on
 * exit. No discovery UI is required: any printer plugged in while the app is running will appear
 * in the next scheduled tick.
 *
 * <p>Each tick performs a cheap VID/PID enumeration via JSerialComm. The serial handshake
 * (firmware query + printer ID read) runs <em>only</em> for newly-appeared ports; printers that
 * stay plugged in between ticks are returned from an in-memory cache with zero serial I/O.
 * Printers that disappear are evicted from the cache automatically.
 *
 * <p>Typical usage:
 * <pre>{@code
 * UsbPrinterMonitor monitor = new UsbPrinterMonitor();
 * monitor.setOnSucceeded(e -> updateUiWith(monitor.toJson(monitor.getValue())));
 * monitor.start();  // must be on JavaFX Application Thread
 * // on application exit:
 * monitor.cancel();
 * }</pre>
 */
public class UsbPrinterMonitor extends ScheduledService<List<DiscoveredPrinter>>
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Robox USB Vendor ID (CEL Ltd — assigned to Liberty Systems). */
	public static final int ROBOX_VID = 0x16D0;

	/** Robox USB Product ID. */
	public static final int ROBOX_PID = 0x081B;

	/**
	 * Cache: port path → confirmed {@link DiscoveredPrinter}.
	 * Written by {@link UsbPrinterScanTask} on successful handshake;
	 * evicted when the port disappears from enumeration.
	 * {@link ConcurrentHashMap} because the task runs on a background thread.
	 */
	final Map<String, DiscoveredPrinter> cache = new ConcurrentHashMap<>();

	private final ObjectMapper objectMapper;

	public UsbPrinterMonitor()
	{
		this(new ObjectMapper());
	}

	/**
	 * @param objectMapper shared mapper — inject the application's single instance in production
	 *                     (see {@link org.rbxslicer.printer.debug.PrinterManagerTestApp}); tests
	 *                     may pass a dedicated one
	 */
	public UsbPrinterMonitor(ObjectMapper objectMapper)
	{
		this.objectMapper = objectMapper;
		setPeriod(Duration.seconds(2));
		setDelay(Duration.ZERO);
	}

	/**
	 * Called by the JavaFX Service machinery to create a new task for each scheduled tick.
	 *
	 * @return a new {@link UsbPrinterScanTask} with a reference to this monitor's cache
	 */
	@Override
	protected Task<List<DiscoveredPrinter>> createTask()
	{
		LOGGER.debug("USB scan tick — cache has {} port(s)", cache.size());
		return new UsbPrinterScanTask(cache);
	}

	/**
	 * Serialises a list of discovered printers to a JSON array string.
	 *
	 * <p>Intended for the CEF Java-to-JS bridge inside a {@code setOnSucceeded} handler:
	 * <pre>{@code
	 * monitor.setOnSucceeded(e -> callback.success(monitor.toJson(monitor.getValue())));
	 * }</pre>
	 *
	 * @param printers the list returned by {@link #getValue()} after a successful tick
	 * @return JSON array string, e.g. {@code [{"connectionType":"USB","portPath":"/dev/ttyACM0",...}]};
	 *         {@code "[]"} if serialisation fails (logged, not thrown — the documented call site is
	 *         a {@code setOnSucceeded} handler on the JavaFX Application Thread, where an uncaught
	 *         exception would not be routed anywhere)
	 */
	public String toJson(List<DiscoveredPrinter> printers)
	{
		try
		{
			return objectMapper.writeValueAsString(printers);
		}
		catch (JsonProcessingException ex)
		{
			LOGGER.error("Failed to serialise USB discovery results to JSON", ex);
			return "[]";
		}
	}
}
