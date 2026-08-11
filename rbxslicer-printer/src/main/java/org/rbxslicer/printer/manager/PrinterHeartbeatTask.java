package org.rbxslicer.printer.manager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.rbxslicer.printer.ConnectionStatus;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Performs one heartbeat tick for {@link PrinterHeartbeatService}.
 *
 * <p>Created by {@link PrinterHeartbeatService}'s scheduled tick; do not instantiate directly.
 * Runs on the service's background scheduler thread.
 *
 * <p>Calls {@link PrinterCommsChannel#isAlive()} for each {@link ConnectionStatus#CONNECTED}
 * printer in the snapshot and returns the identities of those that did not respond. Routed through
 * the channel (rather than the raw connection) so the probe serializes with any concurrent status
 * poll or user command instead of racing them on the port.
 */
class PrinterHeartbeatTask
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Bound on how long a single printer's liveness probe may take before counting as failed. */
	private static final long ISALIVE_TIMEOUT_SECONDS = 5;

	private final List<RegisteredPrinter> snapshot;

	PrinterHeartbeatTask(List<RegisteredPrinter> snapshot)
	{
		this.snapshot = snapshot;
	}

	/** @param cancelled polled cooperatively between printers */
	List<String> call(BooleanSupplier cancelled)
	{
		List<String> failed = new ArrayList<>();

		for (RegisteredPrinter p : snapshot)
		{
			if (cancelled.getAsBoolean())
				break;

			if (p.getStatus() != ConnectionStatus.CONNECTED)
				continue;

			boolean alive;
			try
			{
				// Not cancelled/interrupted on timeout — the underlying connection.isAlive() call
				// keeps running on the channel's single thread. This is bounded rather than an
				// indefinite wedge: SerialPortManager.readSerialPort's own read timeout means a USB
				// isAlive() call returns (successfully or via LowLevelInterfaceException) within
				// SerialPortManager.READ_TIMEOUT_MS, well inside ISALIVE_TIMEOUT_SECONDS.
				alive = p.getChannel().isAlive().get(ISALIVE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
			}
			catch (Exception ex)
			{
				LOGGER.warn("Heartbeat: isAlive check failed for {}: {}", p.getIdentity(), ex.getMessage());
				alive = false;
			}

			if (!alive)
			{
				LOGGER.warn("Heartbeat: no response from {}", p.getIdentity());
				failed.add(p.getIdentity());
			}
			else
			{
				LOGGER.debug("Heartbeat: {} alive", p.getIdentity());
			}
		}

		return failed;
	}
}
