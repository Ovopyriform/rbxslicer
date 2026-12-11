package org.rbxslicer.printer.network.discovery;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;

/**
 * Performs one heartbeat tick for {@link ServerHeartbeatService}.
 *
 * <p>Created by {@link ServerHeartbeatService}'s scheduled tick; do not instantiate directly. Runs
 * on the service's background scheduler thread.
 *
 * <p>For each root in the snapshot:
 * <ul>
 *   <li>{@link ConnectionStatus#CONNECTED} — calls {@link ServerConnection#isAlive()}; non-response
 *       (including a timeout — see {@link #ISALIVE_TIMEOUT_SECONDS}) adds the identity to
 *       {@link HeartbeatResult#failed()}; a response slower than {@link #SLOW_RESPONSE_MILLIS}
 *       goes to {@link HeartbeatResult#slow()}, any other to {@link HeartbeatResult#healthy()}.</li>
 *   <li>{@link ConnectionStatus#DISCONNECTED} — calls {@link ServerConnection#isAlive()}; a
 *       positive response adds the identity to {@link HeartbeatResult#recovered()} so the manager
 *       can reconnect automatically.</li>
 *   <li>{@link ConnectionStatus#ERROR} — skipped; PIN was rejected, requires user action.</li>
 * </ul>
 */
class ServerHeartbeatTask
{
	private static final Logger LOGGER = LogManager.getLogger();

	/**
	 * Bound on how long a single Root's liveness probe may take before counting as failed, so one
	 * unreachable Root can't stall the whole tick for {@code RootHttpClient}'s full 5s connect + 5s
	 * read timeout multiplied across every tracked Root.
	 */
	private static final long ISALIVE_TIMEOUT_SECONDS = 5;

	/**
	 * A probe that answers but takes longer than this counts as {@code slow} rather than healthy —
	 * the early signal of a struggling Root, ahead of an outright miss.
	 */
	static final long SLOW_RESPONSE_MILLIS = 2000;

	private final List<RegisteredServer> snapshot;
	private final long slowResponseMillis;

	ServerHeartbeatTask(List<RegisteredServer> snapshot)
	{
		this(snapshot, SLOW_RESPONSE_MILLIS);
	}

	/** @param slowResponseMillis overrides {@link #SLOW_RESPONSE_MILLIS} — test seam. */
	ServerHeartbeatTask(List<RegisteredServer> snapshot, long slowResponseMillis)
	{
		this.snapshot = snapshot;
		this.slowResponseMillis = slowResponseMillis;
	}

	/** @param cancelled polled cooperatively between Roots */
	HeartbeatResult call(BooleanSupplier cancelled)
	{
		List<String> failed = new ArrayList<>();
		List<String> recovered = new ArrayList<>();
		List<String> slow = new ArrayList<>();
		List<String> healthy = new ArrayList<>();

		// Dedicated per-tick daemon thread rather than the common ForkJoinPool — isAlive() is a
		// blocking HTTP call, and a stalled probe would otherwise tie up a shared pool thread for
		// up to ISALIVE_TIMEOUT_SECONDS. One thread suffices: Roots are already probed sequentially.
		ExecutorService probeExecutor = Executors.newSingleThreadExecutor(r ->
		{
			Thread t = new Thread(r, "root-heartbeat-probe");
			t.setDaemon(true);
			return t;
		});
		try
		{
			for (RegisteredServer root : snapshot)
			{
				if (cancelled.getAsBoolean())
					break;

				ConnectionStatus status = root.getStatus();

				if (status == ConnectionStatus.CONNECTED)
				{
					long startNanos = System.nanoTime();
					if (!isAliveWithinTimeout(root, probeExecutor))
					{
						LOGGER.warn("Root heartbeat: no response from {}", root.getIdentity());
						failed.add(root.getIdentity());
					}
					else if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos) > slowResponseMillis)
					{
						LOGGER.debug("Root heartbeat: {} alive but slow", root.getIdentity());
						slow.add(root.getIdentity());
					}
					else
					{
						LOGGER.debug("Root heartbeat: {} alive", root.getIdentity());
						healthy.add(root.getIdentity());
					}
				}
				else if (status == ConnectionStatus.DISCONNECTED)
				{
					if (isAliveWithinTimeout(root, probeExecutor))
					{
						LOGGER.info("Root heartbeat: {} is reachable again - queuing reconnect",
								root.getIdentity());
						recovered.add(root.getIdentity());
					}
				}
				// ERROR → skip; wrong PIN requires user action
			}
		}
		finally
		{
			probeExecutor.shutdownNow();
		}

		return new HeartbeatResult(failed, recovered, slow, healthy);
	}

	/**
	 * Not cancelled/interrupted on timeout — a stalled {@code isAlive()} call keeps running on
	 * {@code probeExecutor} until it returns (or the executor is shut down at the end of
	 * {@link #call}). This bounds how long one unreachable Root can delay the tick's verdict for
	 * it, not the underlying call itself.
	 */
	private static boolean isAliveWithinTimeout(RegisteredServer root, ExecutorService probeExecutor)
	{
		try
		{
			return probeExecutor.submit(() -> root.getConnection().isAlive())
					.get(ISALIVE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		}
		catch (TimeoutException ex)
		{
			LOGGER.warn("Root heartbeat: isAlive check timed out for {}", root.getIdentity());
			return false;
		}
		catch (Exception ex)
		{
			LOGGER.warn("Root heartbeat: isAlive check failed for {}: {}", root.getIdentity(), ex.getMessage());
			return false;
		}
	}
}
