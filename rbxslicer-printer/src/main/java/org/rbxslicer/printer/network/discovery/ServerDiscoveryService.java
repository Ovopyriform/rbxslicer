package org.rbxslicer.printer.network.discovery;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Continuously scans the local network for Robox Root print servers via UDP broadcast, on a
 * background {@link ScheduledExecutorService}.
 *
 * <p>Each tick sends a UDP multicast probe and follows up with an unauthenticated
 * {@code /api/discovery/whoareyou} HTTP GET against each responding IP — no PIN required.
 * The result is a {@link DiscoveredServer} for each responding server.
 *
 * <p>Intended to run for the lifetime of the discovery UI. Start when the UI opens, cancel
 * when it closes (or run for app lifetime if the Roots panel is always visible). {@link #start()}
 * and {@link #cancel()} form a genuine cycle — a service cancelled once may be started again, each
 * time on a freshly created background scheduler.
 *
 * <p>Typical usage:
 * <pre>{@code
 * ServerDiscoveryService service = new ServerDiscoveryService();
 * service.setOnResult(this::updatePanel);
 * service.start();
 * // on close:
 * service.cancel();
 * // on reopen — safe, starts a fresh scheduler:
 * service.start();
 * }</pre>
 */
public class ServerDiscoveryService
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int PERIOD_SECONDS = 5;

	private final ObjectMapper objectMapper;

	/** Non-null only while running — recreated by every {@link #start()}, shut down by {@link #cancel()}. */
	private ScheduledExecutorService scheduler;

	private final AtomicBoolean running = new AtomicBoolean();

	private volatile Consumer<List<DiscoveredServer>> onResult = servers -> {};

	public ServerDiscoveryService()
	{
		this(new ObjectMapper());
	}

	/**
	 * @param objectMapper shared mapper — inject the application's single instance in production;
	 *                     tests may pass a dedicated one
	 */
	public ServerDiscoveryService(ObjectMapper objectMapper)
	{
		this.objectMapper = objectMapper;
	}

	/**
	 * Sets the callback invoked with the result of each successful scan tick.
	 *
	 * @param onResult receives the current list of discovered Root servers after each tick
	 */
	public void setOnResult(Consumer<List<DiscoveredServer>> onResult)
	{
		this.onResult = onResult != null ? onResult : (servers -> {});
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
			Thread t = new Thread(r, "root-discovery");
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
	 * Synchronously probes a single address for a Root server via the unauthenticated
	 * {@code whoareyou} endpoint — the manual "add by IP or hostname" path, independent of the
	 * periodic scan started by {@link #start()}. Blocks for up to 5s to connect plus 5s to read
	 * (see {@link RootHttpClient}'s timeouts) — never call this from an event/UI thread.
	 *
	 * @param address IP address or hostname to probe
	 * @return the discovered server, or {@code null} if it returned no body
	 * @throws IOException on a transport failure (connect/read timeout, refused connection, ...)
	 */
	public DiscoveredServer probe(String address) throws IOException
	{
		return RootProbe.probe(address, objectMapper);
	}

	private void tick()
	{
		try
		{
			LOGGER.debug("Root discovery tick");
			List<DiscoveredServer> result = new ServerDiscoveryTask(objectMapper).call(() -> !running.get());
			onResult.accept(result);
		}
		catch (Throwable t)
		{
			LOGGER.error("Root discovery tick failed", t);
		}
	}
}
