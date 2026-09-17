package org.rbxslicer.printer.network;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.network.discovery.ServerTarget;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Periodically queries connected Robox Root print servers for the printers they host, on a
 * background {@link ScheduledExecutorService}.
 *
 * <p>Requires authenticated Root targets ({@link ServerTarget} = address + PIN). Each tick calls
 * the authenticated {@code /api/discovery/listPrinters} endpoint against every CONNECTED Root.
 * Root-server discovery (UDP broadcast + unauthenticated {@code whoareyou}) is handled
 * separately by {@link org.rbxslicer.printer.network.discovery.ServerDiscoveryService}.
 *
 * <p>Typical usage:
 * <pre>{@code
 * NetworkPrinterDiscoveryService service =
 *     new NetworkPrinterDiscoveryService(rootServerManager::connectedTargets);
 * service.setOnResult(this::updatePrinterList);
 * service.start();
 * service.cancel(); // on stop
 * service.start(); // safe to restart — a fresh scheduler is created each time
 * }</pre>
 */
public class NetworkPrinterDiscoveryService
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int PERIOD_SECONDS = 5;

	private final Supplier<List<ServerTarget>> targetsSupplier;
	private final ObjectMapper objectMapper;

	/** Non-null only while running — recreated by every {@link #start()}, shut down by {@link #cancel()}. */
	private ScheduledExecutorService scheduler;

	private final AtomicBoolean running = new AtomicBoolean();

	private volatile Consumer<List<DiscoveredPrinter>> onResult = printers -> {};

	/**
	 * @param targetsSupplier supplies the current list of authenticated Root targets each tick;
	 *                        called on the service's background thread — must be thread-safe
	 */
	public NetworkPrinterDiscoveryService(Supplier<List<ServerTarget>> targetsSupplier)
	{
		this(targetsSupplier, new ObjectMapper());
	}

	/**
	 * @param objectMapper shared mapper — inject the application's single instance in production;
	 *                     tests may pass a dedicated one
	 */
	public NetworkPrinterDiscoveryService(Supplier<List<ServerTarget>> targetsSupplier,
			ObjectMapper objectMapper)
	{
		this.targetsSupplier = targetsSupplier;
		this.objectMapper = objectMapper;
	}

	/**
	 * Sets the callback invoked with the result of each successful scan tick.
	 *
	 * @param onResult receives the current list of discovered network printers after each tick
	 */
	public void setOnResult(Consumer<List<DiscoveredPrinter>> onResult)
	{
		this.onResult = onResult != null ? onResult : (printers -> {});
	}

	/**
	 * Starts periodic scanning on a freshly created background scheduler. No-op if already
	 * started. Safe to call again after {@link #cancel()} — each start gets its own scheduler,
	 * since a scheduler once shut down by cancel cannot be reused.
	 */
	public synchronized void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler = Executors.newSingleThreadScheduledExecutor(r ->
		{
			Thread t = new Thread(r, "network-printer-discovery");
			t.setDaemon(true);
			return t;
		});
		scheduler.scheduleWithFixedDelay(this::tick, 0, PERIOD_SECONDS, TimeUnit.SECONDS);
	}

	/** Stops periodic scanning and shuts down the background scheduler. No-op if not started. */
	public synchronized void cancel()
	{
		if (!running.compareAndSet(true, false))
			return;
		scheduler.shutdownNow();
		scheduler = null;
	}

	/**
	 * One-shot authenticated printer enumeration for a single Root, independent of the periodic
	 * scan — blocking, and usable whether or not this service is currently started. Mirrors
	 * {@link org.rbxslicer.printer.network.discovery.ServerDiscoveryService#probe(String)}.
	 *
	 * <p>Threading: performs blocking HTTP I/O — call on a worker thread, never the JavaFX
	 * Application Thread / event dispatcher.
	 *
	 * @param target the Root to query (address + PIN)
	 * @return the Root's currently reported printers; empty on any failure (already logged)
	 */
	public List<DiscoveredPrinter> scanOnce(ServerTarget target)
	{
		return new NetworkPrinterScanTask(objectMapper, List.of(target)).call(() -> false);
	}

	private void tick()
	{
		try
		{
			List<ServerTarget> targets = targetsSupplier.get();
			LOGGER.debug("Network printer scan tick — {} connected Root(s)", targets.size());
			List<DiscoveredPrinter> result =
					new NetworkPrinterScanTask(objectMapper, targets).call(() -> !running.get());
			onResult.accept(result);
		}
		catch (Throwable t)
		{
			LOGGER.error("Network printer scan tick failed", t);
		}
	}
}
