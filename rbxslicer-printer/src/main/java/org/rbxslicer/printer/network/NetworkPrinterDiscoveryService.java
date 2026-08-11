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
 * }</pre>
 */
public class NetworkPrinterDiscoveryService
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int PERIOD_SECONDS = 5;

	private final Supplier<List<ServerTarget>> targetsSupplier;
	private final ObjectMapper objectMapper;

	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r ->
	{
		Thread t = new Thread(r, "network-printer-discovery");
		t.setDaemon(true);
		return t;
	});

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
