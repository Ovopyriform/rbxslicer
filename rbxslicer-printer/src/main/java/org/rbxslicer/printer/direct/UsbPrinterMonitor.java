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
 * Monitors for USB-attached Robox printers, triggered by USB hotplug events rather than a timer.
 *
 * <p>Intended to run for the lifetime of the application — start it once at launch, cancel on
 * exit. No discovery UI is required: any printer plugged in while the app is running is found
 * shortly after the OS reports the attach.
 *
 * <p>A USB attach/detach notification (see {@link UsbDeviceEventSource}) carries no serial port
 * path, so it is used only as a trigger: each notification re-runs a cheap VID/PID port
 * enumeration via JSerialComm. The serial handshake (firmware query + printer ID read) runs
 * <em>only</em> for newly-appeared ports; printers that stay plugged in between scans are
 * returned from an in-memory cache with zero serial I/O. Printers that disappear are evicted from
 * the cache automatically.
 *
 * <p>Because the OS may not have created the port's device node by the moment the attach event
 * fires, one notification schedules a short burst of scans rather than a single immediate one —
 * see {@link #SETTLE_DELAYS_MS}.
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

	/**
	 * Delays (from the triggering event) at which a scan re-runs after one USB attach/detach
	 * notification. A single immediate scan is unreliable — on attach, the OS has not always
	 * created the port's device node by the time the event fires — so a short settle/retry burst
	 * is used instead. Extra scans are cheap: a port already in {@link #cache} costs no serial I/O,
	 * and {@code PrinterManager.onUsbDiscovery} is idempotent against repeated identical snapshots.
	 */
	private static final long[] SETTLE_DELAYS_MS = {250, 750, 1500};

	/**
	 * Cache: port path → confirmed {@link DiscoveredPrinter}.
	 * Written by {@link UsbPrinterScanTask} on successful handshake;
	 * evicted when the port disappears from enumeration.
	 * {@link ConcurrentHashMap} because scans run on a background thread.
	 */
	final Map<String, DiscoveredPrinter> cache = new ConcurrentHashMap<>();

	private final ObjectMapper objectMapper;

	private final UsbDeviceEventSource eventSource;

	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r ->
	{
		Thread t = new Thread(r, "usb-printer-monitor");
		t.setDaemon(true);
		return t;
	});

	private final AtomicBoolean running = new AtomicBoolean();

	/** Guards against one attach/detach notification fanning out into an overlapping second burst. */
	private final AtomicBoolean burstInFlight = new AtomicBoolean();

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
		this(objectMapper, new JavaDoesUsbEventSource());
	}

	/** Test seam — takes a fake {@link UsbDeviceEventSource} instead of the real JavaDoesUSB-backed one. */
	UsbPrinterMonitor(ObjectMapper objectMapper, UsbDeviceEventSource eventSource)
	{
		this.objectMapper = objectMapper;
		this.eventSource = eventSource;
	}

	/**
	 * Sets the callback invoked with the result of each scan.
	 *
	 * @param onResult receives the current list of discovered printers after each scan
	 */
	public void setOnResult(Consumer<List<DiscoveredPrinter>> onResult)
	{
		this.onResult = onResult != null ? onResult : (printers -> {});
	}

	/**
	 * Starts USB hotplug monitoring. No-op if already started.
	 *
	 * <p>Runs one immediate scan before registering for hotplug events, so a printer already
	 * plugged in at launch is found even though no attach event will ever fire for it. If the
	 * hotplug event source fails to start (native access denied, unsupported platform), that
	 * failure is logged and monitoring stops there — no polling fallback — but the initial scan
	 * above has already run, and {@link #rescan()} remains available.
	 */
	public void start()
	{
		if (!running.compareAndSet(false, true))
			return;

		scheduler.submit(this::scan);

		try
		{
			eventSource.start(this::scheduleScanBurst);
		}
		catch (Throwable t)
		{
			LOGGER.error("Could not start USB hotplug detection — printers plugged in from now on "
					+ "will not be detected automatically; call rescan() to check manually", t);
		}
	}

	/** Schedules an immediate scan. The manual entry point for a debug/UI refresh action. */
	public void rescan()
	{
		if (running.get())
			scheduler.submit(this::scan);
	}

	/** Stops USB hotplug monitoring and shuts down the background scheduler. */
	public void cancel()
	{
		eventSource.stop();
		running.set(false);
		scheduler.shutdownNow();
	}

	/**
	 * Schedules the settle/retry burst of scans following one attach/detach notification. If a
	 * burst is already in flight, this notification piggybacks on it rather than starting a
	 * second overlapping one.
	 */
	private void scheduleScanBurst()
	{
		if (!running.get())
			return;
		if (!burstInFlight.compareAndSet(false, true))
			return;

		for (long delayMs : SETTLE_DELAYS_MS)
			scheduler.schedule(this::scan, delayMs, TimeUnit.MILLISECONDS);

		// Clear the in-flight flag once the burst's last scan has run, so a later notification
		// starts a fresh burst instead of being silently dropped.
		scheduler.schedule(() -> burstInFlight.set(false),
				SETTLE_DELAYS_MS[SETTLE_DELAYS_MS.length - 1], TimeUnit.MILLISECONDS);
	}

	private void scan()
	{
		try
		{
			LOGGER.debug("USB scan — cache has {} port(s)", cache.size());
			List<DiscoveredPrinter> result = new UsbPrinterScanTask(cache).call(() -> !running.get());
			onResult.accept(result);
		}
		catch (Throwable t)
		{
			// A scan (or the onResult callback it drives) that throws must not take down later
			// scheduled scans, nor leave burstInFlight stuck true forever — catch and log.
			LOGGER.error("USB scan failed", t);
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
