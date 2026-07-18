package org.rbxslicer.printer.network.discovery;

import java.util.List;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * JavaFX {@link ScheduledService} that periodically probes connected Root servers for liveness.
 *
 * <p>Each tick calls {@link ServerConnection#isAlive()} (unauthenticated {@code whoareyou}) for
 * every {@link org.rbxslicer.printer.ConnectionStatus#CONNECTED} Root and returns the
 * identities of those that did not respond. The owning {@link ServerManager} wires
 * {@code setOnSucceeded} to handle the result.
 *
 * <p>Mirrors {@link org.rbxslicer.printer.manager.PrinterHeartbeatService}.
 */
class ServerHeartbeatService extends ScheduledService<HeartbeatResult>
{
	private static final Logger LOGGER = LogManager.getLogger();

	static final int PERIOD_SECONDS = 5;

	private final Supplier<List<RegisteredServer>> rootSnapshot;

	ServerHeartbeatService(Supplier<List<RegisteredServer>> rootSnapshot)
	{
		this.rootSnapshot = rootSnapshot;
		setPeriod(Duration.seconds(PERIOD_SECONDS));
		setDelay(Duration.seconds(PERIOD_SECONDS));
	}

	@Override
	protected Task<HeartbeatResult> createTask()
	{
		List<RegisteredServer> snapshot = rootSnapshot.get();
		LOGGER.debug("Root heartbeat tick — {} Root(s) in snapshot", snapshot.size());
		return new ServerHeartbeatTask(snapshot);
	}
}
