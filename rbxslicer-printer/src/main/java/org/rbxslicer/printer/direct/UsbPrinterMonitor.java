package org.rbxslicer.printer.direct;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Continuously monitors for USB-attached Robox printers on a background {@link ScheduledExecutorService}.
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
 * monitor.setOnResult(printers -> updateUiWith(monitor.toJson(printers)));
 * monitor.start();
 * // on application exit:
 * monitor.cancel();
 * }</pre>
 */
public class UsbPrinterMonitor
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Robox USB Vendor ID (CEL Ltd — assigned to Liberty Systems). */
	public static final int ROBOX_VID = 0x16D0;

	/** Robox USB Product ID. */
	public static final int ROBOX_PID = 0x081B;

	private static final int PERIOD_SECONDS = 2;

	/**
	 * Cache: port path → confirmed {@link DiscoveredPrinter}.
	 * Written by {@link UsbPrinterScanTask} on successful handshake;
	 * evicted when the port disappears from enumeration.
	 * {@link ConcurrentHashMap} because the task runs on a background thread.
	 */
	final Map<String, DiscoveredPrinter> cache = new ConcurrentHashMap<>();

	private final ObjectMapper objectMapper;

	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r ->
	{
		Thread t = new Thread(r, "usb-printer-monitor");
		t.setDaemon(true);
		return t;
	});

	private final AtomicBoolean running = new AtomicBoolean();

	private volatile Consumer<List<DiscoveredPrinter>> onResult = printers -> {};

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
	}

	/**
	 * Sets the callback invoked with the result of each successful scan tick.
	 *
	 * @param onResult receives the current list of discovered printers after each tick
	 */
	public void setOnResult(Consumer<List<DiscoveredPrinter>> onResult)
	{
		this.onResult = onResult != null ? onResult : (printers -> {});
	}

	/** Starts periodic scanning. No-op if already started. */
	public void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler.scheduleWithFixedDelay(this::tick, 0, PERIOD_SECONDS, TimeUnit.SECONDS);
	}

	/** Stops periodic scanning and shuts down the background scheduler. */
	public void cancel()
	{
		running.set(false);
		scheduler.shutdownNow();
	}

	private void tick()
	{
		try
		{
			LOGGER.debug("USB scan tick — cache has {} port(s)", cache.size());
			List<DiscoveredPrinter> result = new UsbPrinterScanTask(cache).call(() -> !running.get());
			onResult.accept(result);
		}
		catch (Throwable t)
		{
			// A scheduleWithFixedDelay task that escapes an exception is silently cancelled
			// forever — catch and log rather than letting one bad tick kill discovery.
			LOGGER.error("USB scan tick failed", t);
		}
	}

	/**
	 * Serialises a list of discovered printers to a JSON array string.
	 *
	 * <p>Intended for the CEF Java-to-JS bridge inside a {@link #setOnResult} handler:
	 * <pre>{@code
	 * monitor.setOnResult(printers -> callback.success(monitor.toJson(printers)));
	 * }</pre>
	 *
	 * @param printers the list passed to the {@link #setOnResult} callback
	 * @return JSON array string, e.g. {@code [{"connectionType":"USB","portPath":"/dev/ttyACM0",...}]};
	 *         {@code "[]"} if serialisation fails (logged, not thrown)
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
