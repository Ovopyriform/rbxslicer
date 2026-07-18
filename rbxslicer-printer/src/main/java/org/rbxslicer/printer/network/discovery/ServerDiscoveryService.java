package org.rbxslicer.printer.network.discovery;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * JavaFX {@link ScheduledService} that continuously scans the local network for Robox Root print
 * servers via UDP broadcast.
 *
 * <p>Each tick sends a UDP multicast probe and follows up with an unauthenticated
 * {@code /api/discovery/whoareyou} HTTP GET against each responding IP — no PIN required.
 * The result is a {@link DiscoveredServer} for each responding server.
 *
 * <p>Intended to run for the lifetime of the discovery UI. Start when the UI opens, cancel
 * when it closes (or run for app lifetime if the Roots panel is always visible).
 *
 * <p>Typical usage:
 * <pre>{@code
 * RootDiscoveryService service = new RootDiscoveryService();
 * service.setOnSucceeded(e -> updatePanel(service.getValue()));
 * service.start(); // must be on JavaFX Application Thread
 * // on close:
 * service.cancel();
 * }</pre>
 */
public class ServerDiscoveryService extends ScheduledService<List<DiscoveredServer>>
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final ObjectMapper objectMapper;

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
		setPeriod(Duration.seconds(5));
		setDelay(Duration.ZERO);
	}

	@Override
	protected Task<List<DiscoveredServer>> createTask()
	{
		LOGGER.debug("Root discovery tick");
		return new ServerDiscoveryTask(objectMapper);
	}
}
