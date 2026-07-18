package org.rbxslicer.printer.network.discovery;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;

import javafx.concurrent.Task;

/**
 * JavaFX {@link Task} that performs one heartbeat tick for {@link ServerHeartbeatService}.
 *
 * <p>Created by {@link ServerHeartbeatService#createTask()}; do not instantiate directly. Runs on
 * a background thread managed by the service.
 *
 * <p>For each root in the snapshot:
 * <ul>
 *   <li>{@link ConnectionStatus#CONNECTED} — calls {@link ServerConnection#isAlive()}; non-response
 *       adds the identity to {@link HeartbeatResult#failed()}.</li>
 *   <li>{@link ConnectionStatus#DISCONNECTED} — calls {@link ServerConnection#isAlive()}; a
 *       positive response adds the identity to {@link HeartbeatResult#recovered()} so the manager
 *       can reconnect automatically.</li>
 *   <li>{@link ConnectionStatus#ERROR} — skipped; PIN was rejected, requires user action.</li>
 * </ul>
 */
class ServerHeartbeatTask extends Task<HeartbeatResult>
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final List<RegisteredServer> snapshot;

	ServerHeartbeatTask(List<RegisteredServer> snapshot)
	{
		this.snapshot = snapshot;
	}

	@Override
	protected HeartbeatResult call()
	{
		List<String> failed = new ArrayList<>();
		List<String> recovered = new ArrayList<>();

		for (RegisteredServer root : snapshot)
		{
			if (isCancelled())
				break;

			ConnectionStatus status = root.getStatus();

			if (status == ConnectionStatus.CONNECTED)
			{
				if (!root.getConnection().isAlive())
				{
					LOGGER.warn("Root heartbeat: no response from {}", root.getIdentity());
					failed.add(root.getIdentity());
				}
				else
				{
					LOGGER.debug("Root heartbeat: {} alive", root.getIdentity());
				}
			}
			else if (status == ConnectionStatus.DISCONNECTED)
			{
				if (root.getConnection().isAlive())
				{
					LOGGER.info("Root heartbeat: {} is reachable again — queuing reconnect",
							root.getIdentity());
					recovered.add(root.getIdentity());
				}
			}
			// ERROR → skip; wrong PIN requires user action
		}

		return new HeartbeatResult(failed, recovered);
	}
}
