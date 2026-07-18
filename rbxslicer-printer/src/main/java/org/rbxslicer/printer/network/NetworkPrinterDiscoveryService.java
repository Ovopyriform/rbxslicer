package org.rbxslicer.printer.network;

import java.util.List;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.network.discovery.ServerTarget;

import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.concurrent.ScheduledService;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * JavaFX {@link ScheduledService} that periodically queries connected Robox Root print servers
 * for the printers they host.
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
 * service.setOnSucceeded(e -> updatePrinterList(service.getValue()));
 * service.start(); // must be on JavaFX Application Thread
 * service.cancel(); // on stop
 * }</pre>
 */
public class NetworkPrinterDiscoveryService extends ScheduledService<List<DiscoveredPrinter>>
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final Supplier<List<ServerTarget>> targetsSupplier;
	private final ObjectMapper objectMapper;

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
		setPeriod(Duration.seconds(5));
		setDelay(Duration.ZERO);
	}

	@Override
	protected Task<List<DiscoveredPrinter>> createTask()
	{
		List<ServerTarget> targets = targetsSupplier.get();
		LOGGER.debug("Network printer scan tick — {} connected Root(s)", targets.size());
		return new NetworkPrinterScanTask(objectMapper, targets);
	}
}
