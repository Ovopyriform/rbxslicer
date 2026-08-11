package org.rbxslicer.printer.network.discovery;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Periodically probes connected Root servers for liveness, on a background
 * {@link ScheduledExecutorService}.
 *
 * <p>Each tick calls {@link ServerConnection#isAlive()} (unauthenticated {@code whoareyou}) for
 * every {@link org.rbxslicer.printer.ConnectionStatus#CONNECTED} Root and returns the
 * identities of those that did not respond. The owning {@link ServerManager} wires
 * {@link #setOnResult} to handle the result.
 *
 * <p>Mirrors {@link org.rbxslicer.printer.manager.PrinterHeartbeatService}.
 */
class ServerHeartbeatService
{
	private static final Logger LOGGER = LogManager.getLogger();

	static final int PERIOD_SECONDS = 5;

	private final Supplier<List<RegisteredServer>> rootSnapshot;

	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r ->
	{
		Thread t = new Thread(r, "root-heartbeat");
		t.setDaemon(true);
		return t;
	});

	private final AtomicBoolean running = new AtomicBoolean();

	private volatile Consumer<HeartbeatResult> onResult = result -> {};

	ServerHeartbeatService(Supplier<List<RegisteredServer>> rootSnapshot)
	{
		this.rootSnapshot = rootSnapshot;
	}

	/**
	 * Sets the callback invoked with the result of each tick.
	 *
	 * @param onResult receives the failed/recovered identities after each tick
	 */
	void setOnResult(Consumer<HeartbeatResult> onResult)
	{
		this.onResult = onResult != null ? onResult : (result -> {});
	}

	/** Starts periodic heartbeats. No-op if already started. */
	void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler.scheduleWithFixedDelay(this::tick, PERIOD_SECONDS, PERIOD_SECONDS, TimeUnit.SECONDS);
	}

	/** Stops periodic heartbeats and shuts down the background scheduler. */
	void cancel()
	{
		running.set(false);
		scheduler.shutdownNow();
	}

	private void tick()
	{
		try
		{
			List<RegisteredServer> snapshot = rootSnapshot.get();
			LOGGER.debug("Root heartbeat tick — {} Root(s) in snapshot", snapshot.size());
			HeartbeatResult result = new ServerHeartbeatTask(snapshot).call(() -> !running.get());
			onResult.accept(result);
		}
		catch (Throwable t)
		{
			LOGGER.error("Root heartbeat tick failed", t);
		}
	}
}
